package ai.boldkeys

import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class ParakeetTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val directory get() = ParakeetModel.directory(app)

    @After fun cleanUp() {
        ParakeetModel.delete(app)
    }

    @Test fun exactSizePresenceIsNotProofOfIntegrity() {
        assertFalse(ParakeetModel.installed(app))
        makeInvalidFiles()
        assertTrue(ParakeetModel.installed(app))
        assertFalse(ParakeetModel.valid(directory))
        File(directory, "tokens.txt").delete()
        assertFalse(ParakeetModel.installed(app))
    }

    @Test fun selectionRequiresOptInAndRemainsEnglishOnly() {
        makeInvalidFiles()
        assertFalse(Parakeet.enabled(app, "en"))
        Prefs.put(app, Parakeet.PREF, true)
        assertEquals(!ParakeetRuntime.deliveredOnDemand, ParakeetRuntime.installed(app))
        assertEquals("Stale model files cannot enable an absent Play runtime",
            !ParakeetRuntime.deliveredOnDemand, Parakeet.enabled(app, "en"))
        for (other in listOf("fr", "de", "auto")) assertFalse(Parakeet.enabled(app, other))
        assertTrue(ParakeetModel.delete(app))
        assertFalse(Parakeet.enabled(app, "en"))
        assertFalse(app.getSharedPreferences("bk", 0).getBoolean(Parakeet.PREF, false))
    }

    @Test fun evictionRejectsStaleWorkAndMissingModelDoesNotLoadNativeCode() {
        val old = Parakeet.current()
        Parakeet.evict()
        assertFalse(Parakeet.prepare(app, old).get(10, TimeUnit.SECONDS))
        assertFalse(Parakeet.prepare(app, Parakeet.current()).get(10, TimeUnit.SECONDS))
        assertNull(Parakeet.decode(old, FloatArray(4000), AtomicBoolean(false)))
    }

    private fun makeInvalidFiles() {
        assertTrue(directory.mkdirs())
        val sizes = mapOf("encoder.int8.onnx" to 131113202L, "decoder.int8.onnx" to 3955863L,
            "joiner.int8.onnx" to 1411403L, "tokens.txt" to 9953L)
        for ((name, length) in sizes) RandomAccessFile(File(directory, name), "rw").use { it.setLength(length) }
    }
}
