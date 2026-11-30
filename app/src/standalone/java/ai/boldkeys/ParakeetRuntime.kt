@file:Suppress("UNUSED_PARAMETER")

package ai.boldkeys

import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest

internal object ParakeetRuntime {
    const val deliveredOnDemand = false
    const val details = "Optional 137 MB model download."

    fun installed(context: Context) = true

    suspend fun install(
        context: Context,
        confirmation: ActivityResultLauncher<IntentSenderRequest>,
        onProgress: (Transfer) -> Unit,
    ) = true

    fun load(context: Context) = runCatching { System.loadLibrary("parakeet") }.isSuccess
}
