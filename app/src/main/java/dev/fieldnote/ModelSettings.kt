package dev.fieldnote

import android.system.Os
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ModelSettings(inform: (String) -> Unit) {
    val c = LocalContext.current
    val p = c.prefs()
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(c.provider()) }
    var model by remember { mutableStateOf(p.getString("model", "").orEmpty()) }
    var endpoint by remember { mutableStateOf(p.getString("endpoint", "http://127.0.0.1:11434").orEmpty()) }
    var secret by remember { mutableStateOf("") }
    var active by remember {mutableStateOf(c.provider())}
    var choices by remember(provider,endpoint){mutableStateOf(emptyList<String>())}
    var discovering by remember(provider,endpoint){mutableStateOf(false)}
    var discoveryError by remember(provider,endpoint){mutableStateOf("")}
    var catalogueEntry by remember{mutableStateOf(ModelDownload.catalogue.first())}
    var installed by remember{mutableStateOf(p.getString("installedModelName","Imported model").orEmpty())}
    var percent by remember { mutableIntStateOf(0) }
    var probeStatus by remember(provider,model,endpoint){mutableStateOf("")}
    var testing by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var fileReady by remember { mutableStateOf(localModelFile(c).isFile) }
    var transferState by remember {mutableStateOf("")}
    var transferSha by remember {mutableStateOf("")}
    fun readTransfer(){
        transferSha=p.getString("transferModel","").orEmpty()
        transferState=p.getString("transferState","").orEmpty()
        percent=p.getInt("transferPercent",0)
        installed=p.getString("installedModelName","Imported model").orEmpty()
        fileReady=localModelFile(c).isFile
    }
    DisposableEffect(p){
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
            if(key?.startsWith("transfer")==true || key=="installedModelName")readTransfer()
        }
        p.registerOnSharedPreferenceChangeListener(listener);readTransfer()
        onDispose{p.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val downloading=transferState=="Downloading"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                withContext(Dispatchers.IO) {
                    val temp = File.createTempFile("model-", ".partial", c.noBackupFilesDir)
                    try {
                        val input = requireNotNull(c.contentResolver.openInputStream(uri))
                        input.use { stream -> temp.outputStream().use { stream.copyTo(it) } }
                        require(temp.length() > 0) { "The selected file was empty." }
                        Os.rename(temp.path, localModelFile(c).path)
                    } finally { temp.delete() }
                }
                fileReady = true
                installed="Imported model";p.edit().putString("installedModelName",installed).apply();inform("Model file saved on this phone")
            } catch (e:kotlinx.coroutines.CancellationException){throw e}
            catch (e: Exception) { inform(e.localizedMessage ?: "Could not import this model") }
            finally { importing = false }
        }
    }
    Caption("In use · "+active.label)
    Heading("Answer engine")
    FieldChoice("Answer using",provider.label,Provider.entries.map{it.label},{label->
        val option=Provider.entries.first{it.label==label}
        if(provider!=option){provider=option;secret="";model="";endpoint=if(option==Provider.OPENAI)"https://api.openai.com/v1" else "http://127.0.0.1:11434"}
    })
    when (provider) {
        Provider.SUMMARY -> Caption("Answer from the timeline saved on this phone.")
        Provider.DEVICE -> {
            FieldChoice("Model catalogue",catalogueEntry.name,ModelDownload.catalogue.map{it.name},{name->catalogueEntry=ModelDownload.catalogue.first{it.name==name}})
            Caption(catalogueEntry.description+" Runs offline. One model is installed at a time.")
            if(fileReady)Caption("Installed · "+installed)
            FormAction(enabled = !importing && !downloading && !testing, onClick = { picker.launch(arrayOf("*/*")) }) {
                Text(if (importing) "Importing…" else if (fileReady) "Replace model file" else "Choose model file")
            }
            if(transferState.isNotBlank() && transferSha==catalogueEntry.sha)Caption("$transferState · $percent%")
            FormAction(enabled=!importing && !testing && (!downloading || transferSha==catalogueEntry.sha),onClick={
                ModelTransferService.command(c,catalogueEntry.sha,downloading)
            }){Text(when{
                downloading && transferSha==catalogueEntry.sha->"Pause download"
                transferSha==catalogueEntry.sha && transferState!="Ready" && transferState.isNotBlank()->"Continue download"
                else->"Download "+catalogueEntry.name+" · "+(catalogueEntry.size/1000000)+" MB"
            })}
            if (fileReady && !importing && !downloading && !testing) FieldTextAction(onClick = {
                releaseDeviceEngine()
                if (localModelFile(c).delete()) {
                    fileReady=false
                    if(active==Provider.DEVICE){active=Provider.SUMMARY;p.edit().putString("provider",active.name).apply()}
                }
            }) { Text("Remove model file") }
        }
        else -> {
            Caption("When you ask a question, this provider receives recent chat context and the matching timeline evidence.")
            if (provider == Provider.OLLAMA || provider == Provider.OPENAI)
                FormField(endpoint, { endpoint = it }, label = { Text("Server address") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            if(choices.isNotEmpty())FieldChoice("Available models",model.ifBlank{"Select a model"},choices,{model=it})
            FormField(model, { model = it }, label = { Text("Model ID") }, singleLine = true)
            if(provider!=Provider.OLLAMA)FormField(secret, { secret = it }, label = { Text("API key") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
            val requestKey=Triple(provider,endpoint,secret)
            suspend fun discover(){
                discovering=true;discoveryError=""
                try{
                    val credential=secret.ifBlank{if(c.provider()==provider && endpoint==p.getString("endpoint",endpoint))decryptCredential(p.getString("credential","").orEmpty()) else ""}
                    val found=withContext(Dispatchers.IO){availableModels(requestKey.first,requestKey.second,credential)}
                    choices=found
                    if(model.isBlank() && found.isNotEmpty())model=found.first()
                    if(found.isEmpty())discoveryError="No models available for this account."
                }catch(e:Exception){discoveryError="Models could not be listed. Enter a model ID or try again."}finally{discovering=false}
            }
            LaunchedEffect(provider,endpoint){
                val saved=c.provider()==provider && endpoint==p.getString("endpoint",endpoint) && !p.getString("credential","").isNullOrBlank()
                if(saved || (provider==Provider.OLLAMA && endpoint=="http://127.0.0.1:11434"))discover()
            }
            FieldTextAction({scope.launch{discover()}},enabled=!discovering){Text(if(discovering)"Finding models…" else "Find available models")}
            if(discoveryError.isNotBlank())Caption(discoveryError)
        }
    }
    FormAction(enabled = !importing && !testing && !downloading, onClick = {
        val selectedProvider = provider
        val selectedEndpoint = endpoint.trim()
        val selectedModel = model.trim()
        val enteredKey = secret.trim()
        probeStatus=if(selectedProvider==Provider.DEVICE)"Loading the model and generating a test reply…" else "Checking the selected configuration…"
        testing = true
        scope.launch {
        runCatching {
            val remote = selectedProvider !in setOf(Provider.DEVICE, Provider.SUMMARY)
            val same = c.provider() == selectedProvider && selectedEndpoint == p.getString("endpoint", "http://127.0.0.1:11434")
            var credential = if (same && remote) p.getString("credential", "").orEmpty() else ""
            if (remote) {
                require(selectedModel.isNotBlank()) { "Enter the model ID first." }
                modelEndpoint(selectedProvider, selectedEndpoint, selectedModel)
                if (enteredKey.isNotBlank()) credential = encryptCredential(enteredKey)
                if (selectedProvider == Provider.GEMINI || selectedProvider == Provider.CLAUDE)
                    require(credential.isNotEmpty()) { "Enter your provider key." }
            }
            require(selectedProvider != Provider.DEVICE || fileReady) { "Choose a model file first." }
            if (remote || selectedProvider == Provider.DEVICE) {
                val probe = org.json.JSONArray().put(org.json.JSONObject().put("role","user").put("content","Reply with the single word Ready."))
                withContext(Dispatchers.IO) {
                    require(modelRequest(c, selectedProvider, selectedModel, probe, false, selectedEndpoint, credential) {}.isNotBlank()) {
                        "The model returned an empty response."
                    }
                }
            }
            p.edit().putString("provider", selectedProvider.name).putString("model", selectedModel)
                .putString("endpoint", selectedEndpoint).putString("credential", credential).apply()
            active=selectedProvider
            secret = ""
        }.fold({ probeStatus=if(selectedProvider==Provider.SUMMARY)"Built-in summaries enabled" else "Test reply received · Ready to use" }, { if(it is kotlinx.coroutines.CancellationException)throw it; probeStatus=it.message ?: "Connection test failed" })
        testing = false
        }
    }) { Text(if (testing) "Testing connection…" else "Test and use this option") }
    if(probeStatus.isNotBlank())Caption(probeStatus)
}
