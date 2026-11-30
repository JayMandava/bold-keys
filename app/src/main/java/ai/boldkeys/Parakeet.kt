package ai.boldkeys

import android.content.Context
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal object ParakeetNative {
    private var loaded = false

    @Synchronized fun loadRuntime(context: Context): Boolean {
        if (!loaded) loaded = ParakeetRuntime.load(context)
        return loaded
    }
    external fun load(path: String): Long
    external fun decode(handle: Long, audio: FloatArray): ByteArray?
    external fun close(handle: Long)
}

internal object Parakeet {
    const val PREF = "voiceParakeet"
    private val runtime = lazy { Executors.newSingleThreadExecutor { task -> Thread(task, "bold-parakeet") } }
    private val session = AtomicLong(0)
    private var resident = 0L
    private var owner = -1L
    fun enabled(context: Context, language: String) = language == "en" &&
        context.getSharedPreferences("bk", Context.MODE_PRIVATE).getBoolean(PREF, false) &&
        ParakeetRuntime.installed(context) && ParakeetModel.installed(context)

    fun current() = session.get()
    fun prepare(context: Context, expected: Long): Future<Boolean> = runtime.value.submit(Callable {
        if (session.get() != expected) return@Callable false
        if (resident != 0L && owner == expected) {
            return@Callable true
        }
        close()
        val directory = ParakeetModel.directory(context)
        try {
            if (!ParakeetModel.valid(directory) ||
                session.get() != expected || !ParakeetNative.loadRuntime(context)) return@Callable false
            resident = ParakeetNative.load(directory.absolutePath)
            owner = expected
            if (session.get() != expected) { close(); return@Callable false }
            resident != 0L
        } catch (_: Exception) { close(); false }
    })

    fun decode(expected: Long, audio: FloatArray, canceled: AtomicBoolean): String? = runtime.value.submit(Callable {
        if (session.get() != expected || canceled.get() || owner != expected || resident == 0L) return@Callable null
        val result = ParakeetNative.decode(resident, audio)
        try {
            result?.takeIf { !canceled.get() && session.get() == expected }?.toString(Charsets.UTF_8)?.trim()
        } finally { result?.fill(0) }
    }).get()

    fun evict() {
        val expires = session.incrementAndGet()
        if (runtime.isInitialized()) runtime.value.execute { if (owner < expires) close() }
    }

    private fun close() {
        if (resident == 0L) return
        ParakeetNative.close(resident)
        resident = 0L
        owner = -1L
    }
}
