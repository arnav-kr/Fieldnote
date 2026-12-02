package dev.fieldnote

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class RefreshStatus(val running:Boolean=false,val message:String="")
internal object JournalRefresh {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val status=MutableStateFlow(RefreshStatus())
    val state=status.asStateFlow()

    fun request(context:Context){
        if(status.value.running)return
        val c=context.applicationContext
        status.value=RefreshStatus(true,"Checking sources…")
        scope.launch {
            val began=System.nanoTime()
            var failedSync=false
            val results=mutableListOf<String>()
            try{
                if(Health.permissions.any{c.allowed(it)}){
                    val result=withTimeoutOrNull(20000){withContext(Dispatchers.IO){
                        val done=CompletableDeferred<String>()
                        Health.pull(c){error->done.complete(error?:"Health up to date")}
                        done.await()
                    }}
                    results+=result?:"Health is still importing"
                }
                c.prefs().getString("timelineDocument",null)?.let{uri->
                    results+=runCatching{withContext(Dispatchers.IO){TimelineDocument.refresh(c,Uri.parse(uri))}}
                        .fold({"Timeline: $it new"},{"Timeline file unavailable"})
                }
                if(Collector.active)results+="Phone monitoring active"
                if(c.prefs().getBoolean("googleSync",false)){
                    status.value=RefreshStatus(true,"Checking Google activity…")
                    results+=runCatching{refreshGoogle(c)}.fold({"Google: $it new"},{
                        if(it is TimeoutCancellationException)"Google timed out" else it.localizedMessage?:"Google unavailable"
                    })
                }
            }catch(e:Exception){failedSync=true;results+=e.localizedMessage?:"Sync interrupted"}
            finally{
                Telemetry.record("sync",(System.nanoTime()-began)/1_000_000,!failedSync,if(failedSync)500 else 200,"${results.size} sources")
                status.value=RefreshStatus(false,results.joinToString(" · ").ifBlank{"Connect a source to sync."})
            }
        }
    }
}
