package ai.boldkeys

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ModelTransferProgress(private val elapsed: () -> Long = SystemClock::elapsedRealtime) {
    private val current = MutableStateFlow<Transfer?>(null)
    val state = current.asStateFlow()
    private var lastUpdate = 0L

    fun start(total: Long = 0) {
        lastUpdate = elapsed()
        current.value = Transfer.Downloading(0, total)
    }

    fun update(done: Long, total: Long) {
        val now = elapsed()
        if ((total > 0 && done >= total) || now - lastUpdate >= 250) {
            lastUpdate = now
            current.value = Transfer.Downloading(done, total)
        }
    }

    fun verify() { current.value = Transfer.Verifying }

    fun clear() { current.value = null }
}

internal fun downloadFraction(done: Long, total: Long): Float? =
    if (total > 0) (done.toDouble() / total).coerceIn(0.0, 1.0).toFloat() else null
