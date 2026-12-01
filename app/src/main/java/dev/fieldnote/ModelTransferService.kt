package dev.fieldnote

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.*

class ModelTransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var transfer: Job? = null
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private val id = 208

    companion object {
        fun command(c: Context, sha: String, pause: Boolean = false) {
            val intent = Intent(c, ModelTransferService::class.java).putExtra("sha", sha)
                .setAction(if (pause) "pause" else "download")
            c.startForegroundService(intent)
        }
    }

    private fun action(entry: ModelDownload.Entry, pause: Boolean): PendingIntent {
        val intent = Intent(this, ModelTransferService::class.java)
            .putExtra("sha",entry.sha).setAction(if(pause)"pause" else "download")
        return PendingIntent.getForegroundService(this,id,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun notice(entry: ModelDownload.Entry, state: String, percent:Int): Notification {
        val active=state=="Downloading"
        val builder=Notification.Builder(this,"model-transfers")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(entry.name).setContentText(if(active)"$percent% · Downloading" else state)
            .setOnlyAlertOnce(true).setOngoing(active)
        if(active || state=="Paused") builder.setProgress(100,percent,false)
            .addAction(Notification.Action.Builder(null,if(active)"Pause" else "Continue",action(entry,active)).build())
        return builder.build()
    }

    private fun publish(entry:ModelDownload.Entry,state:String,percent:Int) {
        prefs().edit().putString("transferModel",entry.sha).putString("transferState",state)
            .putInt("transferPercent",percent).apply()
        notices.notify(id,notice(entry,state,percent))
    }

    override fun onStartCommand(intent:Intent?, flags:Int, startId:Int):Int {
        val entry=ModelDownload.catalogue.find{it.sha==intent?.getStringExtra("sha")}?:run{stopSelf();return START_NOT_STICKY}
        notices.createNotificationChannel(NotificationChannel("model-transfers","Model downloads",NotificationManager.IMPORTANCE_LOW))
        val percent=if(prefs().getString("transferModel",null)==entry.sha)prefs().getInt("transferPercent",0) else 0
        startForeground(id,notice(entry,"Downloading",percent))
        if(intent?.action=="pause"){
            transfer?.cancel()
            publish(entry,"Paused",percent)
            stopForeground(STOP_FOREGROUND_DETACH);stopSelf(startId)
        } else if(transfer?.isActive!=true){
            publish(entry,"Downloading",percent)
            transfer=scope.launch {
                try {
                    // Mobile data and venue Wi-Fi drop out. Retry a few times; each retry resumes where it stopped (HTTP Range).
                    var attempt=0
                    while(true){
                        try{
                            ModelDownload.obtain(this@ModelTransferService,entry){progress->
                                ensureActive()
                                publish(entry,"Downloading",progress)
                            }
                            break
                        }catch(e:java.io.IOException){
                            attempt++
                            if(attempt>=5)throw e
                            publish(entry,"Downloading",prefs().getInt("transferPercent",0))
                            delay(3000L*attempt)
                        }
                    }
                    prefs().edit().putString("installedModelName",entry.name).apply()
                    publish(entry,"Ready",100)
                }catch(e:CancellationException){throw e}
                catch(e:java.io.IOException){publish(entry,"Paused",prefs().getInt("transferPercent",0))} // connection lost: resumable
                catch(e:Exception){publish(entry,e.localizedMessage?:"Download interrupted",prefs().getInt("transferPercent",0))}
                finally {if(isActive){stopForeground(STOP_FOREGROUND_DETACH);stopSelf()}}
            }
        }
        return START_REDELIVER_INTENT
    }
    override fun onTimeout(startId:Int,fgsType:Int){transfer?.cancel();prefs().edit().putString("transferState","Paused").apply();stopSelf()}
    override fun onDestroy(){scope.cancel();super.onDestroy()}
    override fun onBind(intent:Intent?):IBinder?=null
}
