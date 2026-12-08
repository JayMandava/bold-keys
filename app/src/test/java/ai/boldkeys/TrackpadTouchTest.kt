package ai.boldkeys

import android.os.Looper
import android.text.Selection
import android.text.InputType
import android.util.Size
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.SurroundingText
import android.widget.inline.InlinePresentationSpec
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], qualifiers = "mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class TrackpadTouchTest {
    private lateinit var service: BoldKeysService
    private lateinit var root: LinearLayout
    private lateinit var bar: SuggestionBar
    private lateinit var connection: BaseInputConnection
    private val editor get() = requireNotNull(connection.editable)
    private val arrows = mutableListOf<KeyEvent>()
    private var exposesSurroundingText = true
    private var exposesCursorText = true
    private var cursorOffsetKnown = true

    @Before fun setUp() {
        service = Robolectric.buildService(BoldKeysService::class.java).get()
        root = service.onCreateInputView() as LinearLayout
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), 0)
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        bar = (root.getChildAt(0) as InlineAutofillStrip).getChildAt(0) as SuggestionBar
        connection = object : BaseInputConnection(View(service), true) {
            override fun sendKeyEvent(event: KeyEvent): Boolean { arrows += event; return true }
            override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
                if (!exposesSurroundingText) return null
                val text = super.getSurroundingText(beforeLength, afterLength, flags) ?: return null
                val start = minOf(Selection.getSelectionStart(editable), Selection.getSelectionEnd(editable))
                val offset = if (cursorOffsetKnown) start - text.selectionStart else -1
                return SurroundingText(text.text, text.selectionStart, text.selectionEnd, offset)
            }
            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
                if (exposesCursorText) super.getTextBeforeCursor(n, flags) else null
        }
        editor.append("abcdefghijklmnopqrstuvwxyz")
        Selection.setSelection(editor, 13)
        ReflectionHelpers.setField(service, "mStartedInputConnection", connection)
        service.onUpdateSelection(0, 0, 13, 13, -1, -1)
        setSuggestions()
    }

    private fun setSuggestions() {
        val suggestions = listOf("hello", "world")
        renderTestSuggestions(service, connection, suggestions)
    }

    private fun words() = ReflectionHelpers.getField<List<String>>(bar, "words")
    private fun range() = Selection.getSelectionStart(editor) to Selection.getSelectionEnd(editor)

    private data class Finger(val id: Int, val x: Float, val y: Float)
    private val shift get() = Finger(3, 24f, root.height - 22f)
    private val pad = Finger(7, 200f, 28f)
    private var time = 10L

    private fun touch(action: Int, vararg fingers: Finger, index: Int = 0) {
        val properties = fingers.map { f -> MotionEvent.PointerProperties().apply { id = f.id; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
        val coordinates = fingers.map { f -> MotionEvent.PointerCoords().apply { x = f.x; y = f.y; pressure = 1f; size = 1f } }.toTypedArray()
        val event = MotionEvent.obtain(10L, time++, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            fingers.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
        try { assertTrue(root.dispatchTouchEvent(event)) } finally { event.recycle() }
    }

    @Test fun shiftDragCrossesBothSuggestionSlotsAndReversesWithoutPicking() {
        touch(MotionEvent.ACTION_DOWN, shift)
        touch(MotionEvent.ACTION_POINTER_DOWN, shift, pad, index = 1)
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(x = 265f))
        assertEquals(13 to 18, range())
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(x = 135f))
        assertEquals(8 to 13, range())
        touch(MotionEvent.ACTION_POINTER_UP, shift, pad.copy(x = 135f), index = 1)
        touch(MotionEvent.ACTION_UP, shift)
        assertFalse(bar.trackpadActive)
        assertEquals("abcdefghijklmnopqrstuvwxyz", editor.toString())
    }

    @Test fun startsOverEitherSuggestionOnlyWithShiftAndContinuesIntoTheKeys() {
        for (side in listOf(80f, 320f)) {
            val start = pad.copy(x = side)
            touch(MotionEvent.ACTION_DOWN, shift)
            touch(MotionEvent.ACTION_POINTER_DOWN, shift, start, index = 1)
            assertTrue(bar.trackpadActive)
            val below = start.copy(x = side + 39, y = 53f)
            touch(MotionEvent.ACTION_MOVE, shift, below)
            assertEquals(13 to 16, range())
            touch(MotionEvent.ACTION_POINTER_UP, shift, below, index = 1)
            touch(MotionEvent.ACTION_UP, shift)
            connection.setSelection(13, 13)
            service.onUpdateSelection(13, 16, 13, 13, -1, -1)
        }
        touch(MotionEvent.ACTION_DOWN, pad.copy(x = 80f))
        assertFalse(bar.trackpadActive)
        touch(MotionEvent.ACTION_UP, pad.copy(x = 80f))
    }

    @Test fun verticalDragContinuesAboveAndBelowBarWithShiftArrows() {
        touch(MotionEvent.ACTION_DOWN, shift)
        touch(MotionEvent.ACTION_POINTER_DOWN, shift, pad, index = 1)
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(y = -24f))
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(y = 80f))
        touch(MotionEvent.ACTION_POINTER_UP, shift, pad.copy(y = 80f), index = 1)
        touch(MotionEvent.ACTION_UP, shift)
        val down = arrows.filter { it.action == KeyEvent.ACTION_DOWN }
        assertEquals(List(2) { KeyEvent.KEYCODE_DPAD_UP } + List(4) { KeyEvent.KEYCODE_DPAD_DOWN }, down.map { it.keyCode })
        assertTrue(down.all { it.isShiftPressed })
    }

    @Test fun suggestionsFreezeUntilReleaseAndExtraPointerCannotTakeOver() {
        touch(MotionEvent.ACTION_DOWN, pad)
        val extra = Finger(11, 340f, 27f)
        touch(MotionEvent.ACTION_POINTER_DOWN, pad, extra, index = 1)
        service.onUpdateSelection(13, 13, 13, 13, -1, -1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertEquals(listOf("hello", "world"), words())
        touch(MotionEvent.ACTION_MOVE, pad, extra.copy(x = 260f))
        assertTrue(arrows.isEmpty())
        touch(MotionEvent.ACTION_POINTER_UP, pad, extra.copy(x = 260f), index = 0)
        assertFalse(bar.trackpadActive)
        touch(MotionEvent.ACTION_UP, extra.copy(x = 260f))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertTrue(words().isEmpty())
        assertEquals("abcdefghijklmnopqrstuvwxyz", editor.toString())
    }

    @Test fun ordinarySuggestionAndTrackpadTapsStillChooseWords() {
        ReflectionHelpers.setField(service, "mInputEditorInfo", EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        ReflectionHelpers.setField(service, "smart", true)
        editor.clear()
        setSuggestions()
        touch(MotionEvent.ACTION_DOWN, pad.copy(x = 300f))
        touch(MotionEvent.ACTION_UP, pad.copy(x = 300f, y = 80f))
        assertEquals("", editor.toString())
        for ((x, expected) in listOf(300f to "world ", 200f to "hello ")) {
            editor.clear()
            setSuggestions()
            touch(MotionEvent.ACTION_DOWN, pad.copy(x = x))
            touch(MotionEvent.ACTION_UP, pad.copy(x = x))
            assertEquals(expected, editor.toString())
        }
    }

    @Test fun releaseDoesNotAcceptStaleSuggestions() = verifyFreshSuggestionAfterDrag(MotionEvent.ACTION_UP)

    @Test fun cancelDoesNotAcceptStaleSuggestions() = verifyFreshSuggestionAfterDrag(MotionEvent.ACTION_CANCEL)

    private fun verifyFreshSuggestionAfterDrag(end: Int) {
        prepareSuggestionContexts()
        val looper = shadowOf(Looper.getMainLooper())

        val moved = pad.copy(x = 254f)
        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_MOVE, moved)
        assertEquals(4, arrows.count { it.action == KeyEvent.ACTION_DOWN && it.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT })
        // Apply the editor's response to the arrow events through its usual callback.
        connection.setSelection(7, 7)
        service.onUpdateSelection(3, 3, 7, 7, -1, -1)
        looper.idleFor(Duration.ofMillis(20))
        assertEquals("the", words().first())
        touch(end, moved)

        val left = pad.copy(x = 60f)
        for (finger in listOf(left, pad)) {
            touch(MotionEvent.ACTION_DOWN, finger)
            touch(MotionEvent.ACTION_UP, finger)
            assertEquals("teh adn", editor.toString())
        }

        // A tap that began before refresh must not silently choose the replacement candidate.
        touch(MotionEvent.ACTION_DOWN, left)
        looper.idleFor(Duration.ofMillis(20))
        assertEquals("and", words().first())
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString())

        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh and ", editor.toString())
    }

    private fun prepareSuggestionContexts() {
        ReflectionHelpers.setField(service, "mInputEditorInfo", EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        ReflectionHelpers.setField(service, "smart", true)
        val engine = SpellEngine.fromTsv(service.assets.open("words.tsv").bufferedReader().use { it.readText() })
        ReflectionHelpers.setField(service, "engine", engine)
        editor.clear()
        editor.append("teh adn")
        connection.setSelection(3, 3)
        service.onUpdateSelection(13, 13, 3, 3, -1, -1)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(20))
        assertEquals("the", words().first())

    }

    @Test fun aLateCaretMoveCannotApplyAnEarlierSuggestionEvenBeforeSelectionCallback() {
        prepareSuggestionContexts()
        val moved = pad.copy(x = 254f)
        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_MOVE, moved)
        touch(MotionEvent.ACTION_UP, moved)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertEquals("the", words().first())
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString()) // the first refresh ran before the editor moved

        connection.setSelection(7, 7) // the editor moves before reporting the update
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertEquals("and", words().first())
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh and ", editor.toString())
    }

    @Test fun queuedMovementUsesTheLivePreMoveTextNotWhatWasLastRendered() {
        prepareSuggestionContexts()
        connection.setSelection(0, 3)
        connection.commitText("recieve", 1) // input changes before the strip has repainted
        val moved = pad.copy(x = 254f)
        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_MOVE, moved)
        touch(MotionEvent.ACTION_UP, moved)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("recieve adn", editor.toString())
        connection.setSelection(11, 11)
        service.onUpdateSelection(7, 7, 11, 11, -1, -1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("recieve and ", editor.toString())
    }

    @Test fun thePreviousDragCannotConfirmANewMovement() {
        prepareSuggestionContexts()
        for ((x, landed) in listOf(254f to 7, 146f to 3)) {
            val moved = pad.copy(x = x)
            touch(MotionEvent.ACTION_DOWN, pad)
            touch(MotionEvent.ACTION_MOVE, moved)
            touch(MotionEvent.ACTION_UP, moved)
            if (landed == 7) connection.setSelection(landed, landed) // first drag lands before the next starts
        }
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(20))
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString())
        connection.setSelection(3, 3)
        service.onUpdateSelection(7, 7, 3, 3, -1, -1)
        looper.idleFor(Duration.ofMillis(20))
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("the  adn", editor.toString())
    }

    @Test fun aKnownHorizontalEdgeDoesNotLeaveSuggestionsFrozen() {
        prepareSuggestionContexts()
        connection.setSelection(7, 7)
        service.onUpdateSelection(3, 3, 7, 7, -1, -1)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(20))
        assertEquals("and", words().first())
        val moved = pad.copy(x = 254f)
        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_MOVE, moved)
        touch(MotionEvent.ACTION_UP, moved)
        looper.idleFor(Duration.ofMillis(20))
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh and ", editor.toString())
    }

    @Test fun aDifferentKnownOffsetInvalidatesEvenIdenticalSurroundingText() {
        prepareSuggestionContexts()
        val prefix = "untouched ".repeat(20) + "teh"
        editor.clear()
        editor.append("$prefix $prefix ")
        val second = 2 * prefix.length + 1
        connection.setSelection(prefix.length, prefix.length)
        service.onUpdateSelection(3, 3, prefix.length, prefix.length, -1, -1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertEquals("the", words().first())
        connection.setSelection(second, second)
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("$prefix $prefix ", editor.toString())
    }

    @Test fun aTapCannotChooseAWordRenderedAfterFingerDown() {
        prepareSuggestionContexts()
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        connection.setSelection(7, 7)
        service.onUpdateSelection(3, 3, 7, 7, -1, -1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertEquals("and", words().first())
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString())
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh and ", editor.toString())
    }

    @Test fun manualCorrectionStillWorksWithUnknownOffsetOrLegacyCursorReads() {
        cursorOffsetKnown = false
        for (surrounding in listOf(true, false)) {
            exposesSurroundingText = surrounding
            prepareSuggestionContexts()
            connection.setSelection(7, 7)
            service.onUpdateSelection(3, 3, 7, 7, -1, -1)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            val left = pad.copy(x = 60f)
            touch(MotionEvent.ACTION_DOWN, left)
            touch(MotionEvent.ACTION_UP, left)
            assertEquals("teh and ", editor.toString())
        }
    }

    @Test fun recoveringEditorDataDoesNotConfirmAQueuedMove() {
        prepareSuggestionContexts()
        exposesSurroundingText = false
        exposesCursorText = false
        val moved = pad.copy(x = 254f)
        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_MOVE, moved)
        exposesSurroundingText = true
        exposesCursorText = true
        touch(MotionEvent.ACTION_UP, moved)
        val left = pad.copy(x = 60f)
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofMillis(20))
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString())
        connection.setSelection(7, 7)
        service.onUpdateSelection(3, 3, 7, 7, -1, -1)
        looper.idleFor(Duration.ofMillis(20))
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh and ", editor.toString())
    }

    @Test fun aMissingEditorBufferNeverAuthorizesAnOldSuggestion() {
        prepareSuggestionContexts()
        exposesSurroundingText = false
        exposesCursorText = false
        val left = pad.copy(x = 60f)
        touch(MotionEvent.ACTION_DOWN, left)
        touch(MotionEvent.ACTION_UP, left)
        assertEquals("teh adn", editor.toString())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertTrue(words().isEmpty())
    }

    @Test fun inlineSuggestionCannotReceiveATapWhileTrackpadOwnsTheStrip() {
        val strip = root.getChildAt(0) as InlineAutofillStrip
        var releases = 0
        val chip = object : View(service) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_UP) releases++
                return true
            }
        }
        val spec = InlinePresentationSpec.Builder(Size(48, 40), Size(160, 40)).build()
        assertTrue(strip.showCandidates(listOf(InlineAutofillStrip.Candidate(spec) { _, ready -> ready(chip) })))
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), 0)
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val chipFinger = Finger(11, 260f, 25f)
        touch(MotionEvent.ACTION_DOWN, chipFinger)
        touch(MotionEvent.ACTION_UP, chipFinger)
        assertEquals(1, releases)

        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_POINTER_DOWN, pad, chipFinger, index = 1)
        touch(MotionEvent.ACTION_POINTER_UP, pad, chipFinger, index = 1)
        touch(MotionEvent.ACTION_UP, pad)
        assertEquals(1, releases)
    }

    @Test fun liftingShiftFirstDoesNotCollapseAnActiveSelection() {
        touch(MotionEvent.ACTION_DOWN, shift)
        touch(MotionEvent.ACTION_POINTER_DOWN, shift, pad, index = 1)
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(x = 226f))
        touch(MotionEvent.ACTION_POINTER_UP, shift, pad.copy(x = 226f), index = 0)
        touch(MotionEvent.ACTION_MOVE, pad.copy(x = 252f))
        assertEquals(13 to 17, range())
        touch(MotionEvent.ACTION_UP, pad.copy(x = 252f))
        assertFalse(bar.trackpadActive)
        assertTrue(arrows.isEmpty())
    }

    @Test fun padFirstCancellationAlsoReleasesShiftInTheOtherView() {
        touch(MotionEvent.ACTION_DOWN, pad)
        touch(MotionEvent.ACTION_POINTER_DOWN, pad, shift, index = 1)
        touch(MotionEvent.ACTION_MOVE, pad.copy(x = 226f), shift)
        touch(MotionEvent.ACTION_CANCEL, pad.copy(x = 226f), shift)
        assertFalse(bar.trackpadActive)
        assertFalse((root.getChildAt(1) as KeyboardView).isShiftHeld())

        ReflectionHelpers.setField(service, "mInputEditorInfo", EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        ReflectionHelpers.setField(service, "smart", true)
        editor.clear()
        setSuggestions()
        touch(MotionEvent.ACTION_DOWN, pad.copy(x = 300f))
        touch(MotionEvent.ACTION_UP, pad.copy(x = 300f))
        assertEquals("world ", editor.toString())
    }

    @Test fun cancellationClearsTheSelectionGestureBeforeAnotherDrag() {
        touch(MotionEvent.ACTION_DOWN, shift)
        touch(MotionEvent.ACTION_POINTER_DOWN, shift, pad, index = 1)
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(x = 226f))
        touch(MotionEvent.ACTION_CANCEL, shift, pad.copy(x = 226f))
        assertFalse(bar.trackpadActive)
        connection.setSelection(5, 5)
        service.onUpdateSelection(13, 15, 5, 5, -1, -1)
        touch(MotionEvent.ACTION_DOWN, shift)
        touch(MotionEvent.ACTION_POINTER_DOWN, shift, pad, index = 1)
        touch(MotionEvent.ACTION_MOVE, shift, pad.copy(x = 174f))
        assertEquals(3 to 5, range())
    }
}
