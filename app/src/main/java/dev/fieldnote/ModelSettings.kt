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
import androidx.compose.ui.unit.dp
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
    FieldChoice("Answer using",provider.label,Provider.entries.filter{it!=Provider.DEVICE}.map{it.label},{label->
        val option=Provider.entries.first{it.label==label}
        if(provider!=option){provider=option;secret="";model=option.defaultModel;endpoint=if(option==Provider.OPENAI)"https://api.openai.com/v1" else "http://127.0.0.1:11434"}
    })
    // What a cloud AI may see. Changing it takes effect at once; the consent screen explains each level.
    var level by remember { mutableStateOf(c.shareLevel()) }
    var askConsent by remember { mutableStateOf(false) }
    var afterConsent by remember { mutableStateOf<(() -> Unit)?>(null) }
    if (provider.isCloud) {
        FieldChoice("What Momo's AI can see",level.label,ShareLevel.entries.map{it.label},{label->
            val chosen=ShareLevel.entries.first{it.label==label}
            if(chosen==ShareLevel.OFF){level=chosen;p.edit().putString("aiShare",chosen.name).apply();Telemetry.record("settings.ai_sharing",0,true,200,chosen.name)}
            else {afterConsent=null;askConsent=true}
        })
        Caption(level.explain)
    }
    if (askConsent) ShareConsentDialog(provider, level, onDismiss = { askConsent = false }) { chosen ->
        level = chosen; p.edit().putString("aiShare", chosen.name).apply(); Telemetry.record("settings.ai_sharing", 0, true, 200, chosen.name); askConsent = false
        afterConsent?.invoke(); afterConsent = null
    }
    when (provider) {
        Provider.SUMMARY -> Caption("Nothing leaves your phone. The drift alarm, long-term check, goal tips, replay and safety replies all work without AI.")
        Provider.DEVICE -> Unit
        else -> {
            Caption(if (provider == Provider.OLLAMA) "Your own server gets what Momo uses. It stays on your network." else "This provider gets only what you allow below. GPS, contacts, phone numbers and emails are never sent.")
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
    // Removing the on-phone model (it was too slow and too weak on most phones) frees its storage.
    if (fileReady && !downloading) FieldTextAction(onClick = {
        releaseDeviceEngine(); if (localModelFile(c).delete()) { fileReady = false; inform("Removed the downloaded model") }
    }) { Text("Remove downloaded model (${localModelFile(c).length() / 1_000_000} MB)") }
    fun testAndUse() {
        val selectedProvider = provider
        val selectedEndpoint = endpoint.trim()
        val selectedModel = model.trim()
        val enteredKey = secret.trim()
        probeStatus=if(selectedProvider==Provider.DEVICE)"Loading the model and generating a test reply…" else "Checking the selected configuration…"
        testing = true
        scope.launch {
        runCatching {
            val remote = selectedProvider !in setOf(Provider.DEVICE, Provider.SUMMARY)
            val selectedModel = selectedModel.ifBlank { selectedProvider.defaultModel }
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
    }
    FormAction(enabled = !importing && !testing && !downloading, onClick = {
        // A cloud AI is switched on only after the person has seen and chosen what it may see.
        if (provider.isCloud && c.shareLevel() == ShareLevel.OFF) { afterConsent = { testAndUse() }; askConsent = true } else testAndUse()
    }) { Text(if (testing) "Testing connection…" else "Test and use this option") }
    if(probeStatus.isNotBlank())Caption(probeStatus)
}

/** The consent screen: what each level sends, with an example, before any data can leave the phone. */
@Composable
fun ShareConsentDialog(provider: Provider, current: ShareLevel, onDismiss: () -> Unit, onChoose: (ShareLevel) -> Unit) {
    var pick by remember { mutableStateOf(if (current == ShareLevel.OFF) ShareLevel.NUMBERS else current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What can ${provider.shortName} see?") },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("Your phone does all the maths. The AI only gets what you allow. GPS, contacts, phone numbers and emails are never sent. Under every AI reply you can tap \"See what was sent\".") }
                items(ShareLevel.entries.filter { it != ShareLevel.OFF }.size) { i ->
                    val level = ShareLevel.entries.filter { it != ShareLevel.OFF }[i]
                    Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
                        RadioButton(selected = pick == level, onClick = { pick = level })
                        Column {
                            Text(level.label, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            Caption(level.explain)
                            Caption("Example: " + level.example)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChoose(pick) }) { Text("Allow ${pick.label.lowercase()}") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
