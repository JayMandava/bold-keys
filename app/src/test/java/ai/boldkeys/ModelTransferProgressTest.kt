package ai.boldkeys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ModelTransferProgressTest {
    @Test fun throttlesProgressButAlwaysEmitsCompletion() {
        var clock = 0L
        val progress = ModelTransferProgress { clock }
        progress.start(100)
        progress.update(5, 100)
        assertEquals(0L, (progress.state.value as Transfer.Downloading).done)
        clock = 250
        progress.update(45, 100)
        assertEquals(45L, (progress.state.value as Transfer.Downloading).done)
        progress.update(100, 100)
        assertEquals(100L, (progress.state.value as Transfer.Downloading).done)
        progress.verify()
        assertSame(Transfer.Verifying, progress.state.value)
        progress.clear()
        assertNull(progress.state.value)
    }

    @Test fun reportsUnknownTotalsAndBoundsKnownFractions() {
        assertNull(downloadFraction(300, -1))
        assertNull(downloadFraction(0, 0))
        assertEquals(0.5f, downloadFraction(50, 100))
        assertEquals(0f, downloadFraction(-1, 100))
        assertEquals(1f, downloadFraction(101, 100))
    }
}
