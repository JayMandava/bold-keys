package ai.boldkeys

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.splitcompat.SplitCompat
import com.google.android.play.core.splitinstall.SplitInstallManagerFactory
import com.google.android.play.core.splitinstall.SplitInstallRequest
import com.google.android.play.core.splitinstall.SplitInstallSessionState
import com.google.android.play.core.splitinstall.SplitInstallStateUpdatedListener
import com.google.android.play.core.splitinstall.model.SplitInstallSessionStatus
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal object ParakeetRuntime {
    private const val MODULE = "parakeet_runtime"
    const val deliveredOnDemand = true
    const val details = "Optional engine download from Google Play, plus a 137 MB model."

    fun installed(context: Context) =
        runCatching { MODULE in SplitInstallManagerFactory.create(context.applicationContext).installedModules }.getOrDefault(false)

    suspend fun install(
        context: Context,
        confirmation: ActivityResultLauncher<IntentSenderRequest>,
        onProgress: (Transfer) -> Unit,
    ): Boolean {
        if (installed(context)) return true
        val manager = runCatching { SplitInstallManagerFactory.create(context.applicationContext) }.getOrNull() ?: return false
        return withTimeoutOrNull(10 * 60 * 1000L) {
            suspendCancellableCoroutine { result ->
                val main = Handler(Looper.getMainLooper())
                var session: Int? = null
                var asked = false
                lateinit var listener: SplitInstallStateUpdatedListener
                fun finish(success: Boolean) {
                    manager.unregisterListener(listener)
                    if (result.isActive) result.resume(success)
                }
                fun observe(state: SplitInstallSessionState) {
                    if (state.sessionId() != session || !result.isActive) return
                    when (state.status()) {
                        SplitInstallSessionStatus.DOWNLOADING ->
                            onProgress(Transfer.Downloading(state.bytesDownloaded(), state.totalBytesToDownload()))
                        SplitInstallSessionStatus.DOWNLOADED, SplitInstallSessionStatus.INSTALLING ->
                            onProgress(Transfer.Verifying)
                        SplitInstallSessionStatus.INSTALLED -> finish(true)
                        SplitInstallSessionStatus.FAILED, SplitInstallSessionStatus.CANCELED -> finish(false)
                        SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION -> if (!asked) {
                            asked = true
                            if (!runCatching { manager.startConfirmationDialogForResult(state, confirmation) }.getOrDefault(false)) {
                                manager.cancelInstall(state.sessionId())
                                finish(false)
                            }
                        }
                    }
                }
                listener = SplitInstallStateUpdatedListener(::observe)
                manager.registerListener(listener)
                result.invokeOnCancellation {
                    main.post {
                        manager.unregisterListener(listener)
                        session?.let { manager.cancelInstall(it) }
                    }
                }
                manager.startInstall(SplitInstallRequest.newBuilder().addModule(MODULE).build())
                    .addOnSuccessListener { id ->
                        if (!result.isActive) {
                            if (id != 0) manager.cancelInstall(id)
                        } else if (id == 0 || installed(context)) {
                            finish(true)
                        } else {
                            session = id
                            // Recover a status broadcast that arrived before the task returned its ID.
                            manager.getSessionState(id).addOnSuccessListener(::observe)
                                .addOnFailureListener { if (installed(context)) finish(true) }
                        }
                    }
                    .addOnFailureListener { finish(installed(context)) }
            }
        } ?: false
    }

    fun load(context: Context) = installed(context) && runCatching {
        SplitCompat.install(context.applicationContext)
        System.loadLibrary("onnxruntime")
        System.loadLibrary("sherpa-onnx-c-api")
        System.loadLibrary("parakeet")
    }.isSuccess
}
