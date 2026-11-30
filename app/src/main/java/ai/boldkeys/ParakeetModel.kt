package ai.boldkeys

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

internal object ParakeetModel {
    private const val SOURCE =
        "https://huggingface.co/krut42/voice-parakeet-tdt-110m-en-int8/resolve/d5b332d3956a2cae93c092425e7c7d3418be5361/"
    private data class Artifact(val name: String, val bytes: Long, val hash: String)
    private val artifacts = listOf(
        Artifact("encoder.int8.onnx", 131113202, "0f35509ddeb9b39002fb077d979a9fe74f06eb0bc4dd5c34f512f82e5111d657"),
        Artifact("decoder.int8.onnx", 3955863, "f7c331c5504c2e593c76ed22b728e3f554af6c4a383dde862e719ced08b1da19"),
        Artifact("joiner.int8.onnx", 1411403, "bf7dff69e9f2cdbe9943d70da358f38b361c115ba0105bae7e908e0d6ec782f6"),
        Artifact("tokens.txt", 9953, "450e56bd2f036fe5b6aa821865838cc5aa9d8b0106134ce9a9ba0664abe6cd10"),
    )
    private val modelBytes = artifacts.sumOf { it.bytes }
    private val progress = ModelTransferProgress()
    val transfer = progress.state
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile var busy = false
        private set
    @Volatile private var canceled = false
    @Volatile private var connection: HttpsURLConnection? = null

    fun directory(context: Context) = File(context.noBackupFilesDir, "parakeet-110m-int8")

    fun installed(context: Context): Boolean =
        artifacts.all { File(directory(context), it.name).let { file -> file.isFile && file.length() == it.bytes } }

    fun valid(directory: File): Boolean = artifacts.all { item ->
        val file = File(directory, item.name)
        file.isFile && file.length() == item.bytes &&
            file.inputStream().buffered().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(65536)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
                digest.digest().joinToString("") { "%02x".format(it) } == item.hash
            }
    }

    @Synchronized fun cancel() {
        canceled = true
        connection?.disconnect()
    }

    @Synchronized fun delete(context: Context): Boolean {
        if (busy) return false
        Prefs.put(context, Parakeet.PREF, false)
        Parakeet.evict()
        return directory(context).deleteRecursively()
    }

    @Synchronized fun download(context: Context, done: (String) -> Unit) {
        if (busy || installed(context)) return
        val app = context.applicationContext
        busy = true
        canceled = false
        progress.start(modelBytes)
        worker.execute {
            val destination = directory(app)
            val stage = File(app.noBackupFilesDir, "parakeet-110m-int8.part")
            val message = try {
                check(stage.deleteRecursively() && stage.mkdirs())
                var completed = 0L
                for (item in artifacts) {
                    fetch(item, File(stage, item.name)) { progress.update(completed + it, modelBytes) }
                    completed += item.bytes
                }
                progress.verify()
                check(valid(stage))
                synchronized(this) {
                    check(!canceled && destination.deleteRecursively() && stage.renameTo(destination))
                }
                "Parakeet is ready. Turn it on to use it for English."
            } catch (_: Exception) {
                if (canceled) "Parakeet download canceled." else "Could not download or verify Parakeet. Please try again."
            } finally {
                stage.deleteRecursively()
                synchronized(this) { busy = false; progress.clear() }
            }
            Handler(Looper.getMainLooper()).post { done(message) }
        }
    }

    private fun fetch(item: Artifact, file: File, onProgress: (Long) -> Unit) {
        check(!canceled)
        val conn = URL(SOURCE + item.name).openConnection() as HttpsURLConnection
        connection = conn
        try {
            conn.connectTimeout = 20_000
            conn.readTimeout = 20_000
            check(!canceled && conn.responseCode == 200)
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        check(!canceled)
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= item.bytes)
                        output.write(buffer, 0, count)
                        onProgress(total)
                    }
                    check(total == item.bytes)
                }
            }
        } finally {
            conn.disconnect()
            connection = null
        }
    }
}
