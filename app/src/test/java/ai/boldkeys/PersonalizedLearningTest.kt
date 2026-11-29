package ai.boldkeys

import android.text.InputType
import android.text.Selection
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.SurroundingText
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.io.File

/** Real service typing/Enter/undo paths and actual learned-word files, without a native model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class PersonalizedLearningTest {
    private lateinit var service: BoldKeysService
    private lateinit var connection: BaseInputConnection
    private lateinit var engine: SpellEngine
    private lateinit var learned: File

    /** BaseInputConnection's fallback can return an unknown offset; use the real editable and selection. */
    private class AnchoredConnection(view: View) : BaseInputConnection(view, true) {
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? {
            val buffer = editable ?: return null
            val anchor = Selection.getSelectionStart(buffer)
            val focus = Selection.getSelectionEnd(buffer)
            if (anchor !in 0..buffer.length || focus !in 0..buffer.length) return null
            val left = minOf(anchor, focus)
            val right = maxOf(anchor, focus)
            val start = maxOf(0, left - beforeLength)
            val end = minOf(buffer.length, right + afterLength)
            return SurroundingText(buffer.subSequence(start, end).toString(), left - start, right - start, start)
        }
    }

    @Before fun setUp() {
        service = Robolectric.buildService(BoldKeysService::class.java).get()
        connection = AnchoredConnection(View(RuntimeEnvironment.getApplication()))
        engine = SpellEngine(listOf("hello" to 1_000_000, "son" to 1_000_000))
        learned = File(service.filesDir, "learned.tsv").apply { delete() }
        ReflectionHelpers.setField(service, "engine", engine)
        ReflectionHelpers.setField(service, "engineLang", "en")
        ReflectionHelpers.setField(service, "smart", true)
        ReflectionHelpers.setField(service, "autocorrectOn", false)
        engine.onLearnedChanged = { ReflectionHelpers.callInstanceMethod<Unit>(service, "saveLearned") }
    }

    private fun start(flags: Int = 0, type: Int = InputType.TYPE_CLASS_TEXT) {
        service.onStartInput(EditorInfo().apply { inputType = type; imeOptions = flags }, false)
        ReflectionHelpers.setField(service, "mStartedInputConnection", connection)
        // Simulate a configured input view; private-editor tests intentionally retain stale smart state.
        ReflectionHelpers.setField(service, "smart", true)
    }

    private fun clearEditor() {
        val buffer = connection.editable!!
        buffer.clear()
        Selection.setSelection(buffer, 0)
    }

    private fun type(text: String) = text.forEach { service.onText(it.toString()) }

    private fun word(word: String, enter: Boolean = false) {
        clearEditor()
        connection.commitText(word, 1)
        if (enter) service.onEnter() else service.onText(" ")
    }

    @Test fun activeEditorPolicyAlsoControlsEmojiPersonalization() {
        val keyboard = KeyboardView(service, Feedback(service), service)
        ReflectionHelpers.setField(service, "kb", keyboard)
        start(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(keyboard.personalizedLearningAllowed)
        start()
        assertTrue(keyboard.personalizedLearningAllowed)
        start(type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertFalse(keyboard.personalizedLearningAllowed)
    }

    @Test fun ordinaryEditorLearnsAndPersistsNormally() {
        start()
        word("zorbword"); word("zorbword", enter = true)
        service.onFinishInput()
        assertEquals(2, engine.learnedSnapshot()["zorbword"])
        assertTrue(learned.readText().contains("zorbword\t2\n"))
    }

    @Test fun incognitoNeitherLearnsInMemoryNorPersistsAfterReturningToNormal() {
        start(); word("ordinaryword"); word("ordinaryword")
        val before = learned.readBytes()
        start(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        for (i in 0..3) word("privateword", enter = i % 2 == 0)
        service.onFinishInput()
        assertArrayEquals(before, learned.readBytes())
        assertFalse(engine.learnedSnapshot().containsKey("privateword"))
        start(); word("anotherword"); word("anotherword"); service.onFinishInput()
        assertFalse(learned.readText().contains("privateword"))
        assertTrue(learned.readText().contains("anotherword"))
    }

    @Test fun passwordEmailUriAndNumericPasswordDoNotLearnEvenIfSmartStateIsStale() {
        for (type in listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )) {
            start(type = type)
            word("secretword"); word("secretword", enter = true)
            service.onFinishInput()
            assertFalse("inputType=$type", engine.learnedSnapshot().containsKey("secretword"))
            assertFalse("inputType=$type", learned.exists())
        }
    }

    @Test fun webAddressDoesNotRewriteStandaloneIOrLearnIt() {
        start(type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        ReflectionHelpers.setField(service, "urlLike", true)
        word("i")
        assertEquals("i ", connection.editable.toString())
        service.onFinishInput()
        assertFalse(learned.exists())
    }

    @Test fun incognitoUndoDoesNotTeachAnAutocorrectedWord() {
        start(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        // The existing undo path calls teach(); use a real correction to exercise that branch.
        connection.commitText("hellp", 1)
        service.onText(" ")
        assertEquals("hello ", connection.editable.toString())
        service.onDelete()
        assertEquals("hellp ", connection.editable.toString())
        service.onFinishInput()
        assertFalse(engine.learnedSnapshot().containsKey("hellp"))
        assertFalse(learned.exists())
    }
    @Test fun newEditorImmediatelyClearsPreviousCandidatesBeforeViewSetup() {
        val bar=SuggestionBar(service,Feedback(service),service){false}
        ReflectionHelpers.setField(service,"bar",bar)
        bar.setSuggestions(listOf("previousprivateword"));ReflectionHelpers.setField(service,"shown",listOf("previousprivateword"))
        service.onStartInput(EditorInfo().apply{inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD},false)
        assertFalse(ReflectionHelpers.getField<Boolean>(service,"smart"))
        assertTrue(ReflectionHelpers.getField<List<String>>(service,"shown").isEmpty())
        assertTrue(ReflectionHelpers.getField<List<String>>(bar,"words").isEmpty())
    }

    @Test fun safetyDoesNotCensorCommittedTypingPasteOrUndo() {
        start()
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        for (typed in listOf("fuck", "merde", "scheiße", "sexual", "Dick")) {
            word(typed)
            assertEquals("$typed ", connection.editable.toString())
        }
        connection.editable!!.clear()
        connection.commitText("verbatim fuck merde scheiße", 1) // external paste/commit is never rewritten
        service.onText(" ")
        assertEquals("verbatim fuck merde scheiße ", connection.editable.toString())
        connection.editable!!.clear(); connection.commitText("hellp", 1)
        service.onText(" "); assertEquals("hello ", connection.editable.toString())
        service.onDelete(); assertEquals("hellp ", connection.editable.toString())
    }

    @Test fun staleUnsafeSuggestionCannotBeActivatedEvenFromLearnedWord() {
        val keyboard = KeyboardView(service, Feedback(service), service)
        ReflectionHelpers.setField(service, "kb", keyboard)
        start()
        ReflectionHelpers.setField(service, "suggestOn", true)
        engine.teach("fuck")
        ReflectionHelpers.setField(service, "shown", listOf("fuck"))
        service.onPick(0)
        assertEquals("", connection.editable.toString())
    }

    @Test fun delayedModelOutputRechecksSafetyEditorAndJob() {
        start()
        ReflectionHelpers.setField(service, "contextOn", true)
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        ReflectionHelpers.setField(service, "lmJob", 7)
        val raw = "we say helo "
        connection.commitText(raw, 1)
        fun apply(pick: String, job: Int = 7, editor: InputConnection = connection,
                  caret: Int = raw.length, left: String = raw) =
            ReflectionHelpers.callInstanceMethod<Unit>(service, "applyContextPick",
                ReflectionHelpers.ClassParameter.from(SpellEngine::class.java, engine),
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, job),
                ReflectionHelpers.ClassParameter.from(String::class.java, "helo"),
                ReflectionHelpers.ClassParameter.from(String::class.java, "helo"),
                ReflectionHelpers.ClassParameter.from(String::class.java, pick),
                ReflectionHelpers.ClassParameter.from(String::class.java, " "),
                ReflectionHelpers.ClassParameter.from(InputConnection::class.java, editor),
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, caret),
                ReflectionHelpers.ClassParameter.from(String::class.java, left))
        fun unchanged() = assertEquals(raw, connection.editable.toString())

        apply("fuck"); unchanged()
        apply("hello", job = 6); unchanged()
        apply("hello", editor = AnchoredConnection(View(RuntimeEnvironment.getApplication()))); unchanged()
        apply("hello", caret = raw.lastIndex); unchanged()
        apply("hello", left = "we saw helo "); unchanged()
        Selection.setSelection(connection.editable!!, raw.lastIndex, raw.length)
        apply("hello"); unchanged()
        Selection.setSelection(connection.editable!!, raw.length)
        for ((field, disabled) in listOf("urlLike" to true, "smart" to false, "autocorrectOn" to false)) {
            ReflectionHelpers.setField(service, field, disabled)
            apply("hello"); unchanged()
            ReflectionHelpers.setField(service, field, !disabled)
        }
        ReflectionHelpers.setField(service, "lmCaret", raw.length)
        service.onUpdateSelection(raw.lastIndex, raw.lastIndex, raw.length, raw.length, -1, -1)
        assertEquals(7, ReflectionHelpers.getField<Int>(service, "lmJob"))
        // Coalesced move starts before the model's expected caret and returns there.
        Selection.setSelection(connection.editable!!, 2)
        service.onUpdateSelection(raw.lastIndex, raw.lastIndex, 2, 2, -1, -1)
        Selection.setSelection(connection.editable!!, raw.length)
        service.onUpdateSelection(2, 2, raw.length, raw.length, -1, -1)
        apply("hello"); unchanged()
        assertEquals(8, ReflectionHelpers.getField<Int>(service, "lmJob"))
        apply("hello", job = 8)
        assertEquals("we say hello ", connection.editable.toString())
        service.onDelete()
        unchanged()
    }

    @Test fun recognitionOnlyDoesNotPersistOrBecomeAFollowerAfterRepeatedTyping() {
        start()
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        assertEquals("son", engine.autocorrect("json")) // the narrow service guard has something to prevent
        repeat(4) { index ->
            clearEditor()
            connection.commitText("use ", 1)
            type("json")
            if (index % 2 == 0) service.onText(" ") else service.onEnter()
            assertTrue(connection.editable.toString().startsWith("use json"))
        }
        clearEditor()
        connection.commitText("use ", 1)
        type("referenceword ")
        clearEditor()
        type("json nextordinary ")
        service.onFinishInput()
        assertEquals(1, engine.learnedSnapshot()["referenceword"])
        assertEquals("ordinary next word is retained", 1, engine.learnedSnapshot()["nextordinary"])
        assertTrue("baseline pair should still be learned", "use referenceword" in engine.learningSnapshot())
        assertFalse("json nextordinary" in engine.learningSnapshot())
        assertFalse("json" in engine.learnedSnapshot())
        assertFalse("use json" in engine.learningSnapshot())
        assertFalse("json" in engine.nextWords("use", 4))
        assertFalse("json" in learned.readText())
        // An explicit Personal Dictionary choice is separate from automatic typing/Enter.
        engine.teach("json")
        assertTrue(engine.isWord("json"))
    }

    @Test fun periodWaitsForSpaceButLeavesUrlAndUndoVerbatim() {
        start()
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        type("hellp.")
        assertEquals("hellp.", connection.editable.toString())
        type(" ")
        assertEquals("hello. ", connection.editable.toString())
        service.onDelete()
        assertEquals("hellp. ", connection.editable.toString())

        // Use a fresh unlearned ordinary typo and verify a following label cancels the pending edit.
        clearEditor()
        type("hrllo.com ")
        assertEquals("hrllo.com ", connection.editable.toString())
    }

    @Test fun expectedCaretPreservesUndoButCoalescedDepartureAndReturnInvalidatesIt() {
        start()
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        type("hellp ")
        assertEquals("hello ", connection.editable.toString())
        service.onUpdateSelection(5, 5, 6, 6, -1, -1)
        service.onDelete()
        assertEquals("hellp ", connection.editable.toString())

        clearEditor()
        type("hrllo ")
        assertEquals("hello ", connection.editable.toString())
        Selection.setSelection(connection.editable!!, 2)
        service.onUpdateSelection(5, 5, 2, 2, -1, -1)
        Selection.setSelection(connection.editable!!, 6)
        service.onUpdateSelection(2, 2, 6, 6, -1, -1)
        service.onDelete()
        assertEquals("hello", connection.editable.toString())
        assertFalse("hrllo" in engine.learnedSnapshot())
    }

    @Test fun hidingKeyboardCancelsPendingPeriodUndoAndModelJob() {
        start()
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        type("hellp.")
        val priorJob = ReflectionHelpers.getField<Int>(service, "lmJob")
        ReflectionHelpers.setField(service, "lmCaret", 6)
        service.onWindowHidden()
        assertNull(ReflectionHelpers.getField<Int?>(service, "lmCaret"))
        assertTrue(ReflectionHelpers.getField<Int>(service, "lmJob") > priorJob)
        type(" ")
        assertEquals("hellp. ", connection.editable.toString())

        clearEditor()
        type("hrllo ")
        assertEquals("hello ", connection.editable.toString())
        service.onWindowHidden()
        service.onDelete()
        assertEquals("hello", connection.editable.toString())
        assertFalse("hrllo" in engine.learnedSnapshot())
    }

    @Test fun identicalEarlierTailCannotConsumeLaterUndo() {
        start()
        ReflectionHelpers.setField(service, "autocorrectOn", true)
        connection.commitText("hello ", 1)
        type("hellp ")
        assertEquals("hello hello ", connection.editable.toString())
        // No cursor callback: the real editor snapshot itself must reject the wrong caret.
        Selection.setSelection(connection.editable!!, "hello ".length)
        service.onDelete()
        assertEquals("hellohello ", connection.editable.toString())
        assertFalse("hellp" in engine.learnedSnapshot())
    }
}
