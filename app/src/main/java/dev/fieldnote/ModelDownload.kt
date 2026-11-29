package dev.fieldnote

import android.content.Context
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal object ModelDownload {
    const val bytes = 613722264L
    private const val url = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/8d42ab5f1db14cad987fac57aeb17d070f9e180d/Qwen3-0.6B.litertlm"
    private const val checksum = "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108"
    data class Entry(val name:String,val description:String,val size:Long,val address:String,val sha:String)
    val catalogue=listOf(
        Entry("Qwen3 0.6B","Short summaries and compact structured replies.",bytes,url,checksum),
        Entry("Qwen2.5 1.5B","Longer explanations and instruction following. Larger download and higher memory use.",1597922856L,
            "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm","c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e")
    )
    private val lock = Mutex()

    suspend fun obtain(c: Context, entry:Entry, progress: (Int) -> Unit) = lock.withLock {
        withContext(Dispatchers.IO) {
            val bytes=entry.size
            val partial = File(c.noBackupFilesDir, entry.sha+".partial")
            if (partial.length() > bytes) check(partial.delete())
            val offset = partial.length()
            require(c.noBackupFilesDir.usableSpace > bytes - offset + 32_000_000) { "Free up more storage to download this model." }
            if (offset < bytes) {
                val conn = URL(entry.address).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
                    val append = when (conn.responseCode) {
                        200 -> false
                        206 -> {
                            require(conn.getHeaderField("Content-Range")?.startsWith("bytes $offset-") == true)
                            true
                        }
                        else -> error("Model download returned HTTP ${conn.responseCode}")
                    }
                    var received = if (append) offset else 0
                    var percentage = -1
                    conn.inputStream.use { input ->
                        java.io.FileOutputStream(partial, append).use { output ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                require(received + n <= bytes)
                                output.write(buffer,0,n)
                                received += n
                                val next = (100 * received / bytes).toInt()
                                if (percentage != next) { percentage = next; progress(next) }
                            }
                        }
                    }
                } finally { conn.disconnect() }
            }
            require(partial.length() == bytes) { "Download paused. Tap Download to resume." }
            val digest = MessageDigest.getInstance("SHA-256")
            partial.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer,0,n)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != entry.sha) {
                partial.delete()
                error("Model verification failed. Download again.")
            }
            currentCoroutineContext().ensureActive()
            Os.rename(partial.path,localModelFile(c).path)
        }
    }

}
