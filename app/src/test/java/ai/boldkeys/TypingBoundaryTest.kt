package ai.boldkeys

import org.junit.Assert.*
import org.junit.Test

class TypingBoundaryTest {
    private val engine = SpellEngine(
        listOf("hello", "son", "the", "sec", "photo", "their", "there")
            .map { it to 1_000_000 }
    )

    @Test fun iAndOrdinaryTyposShareBoundaries() {
        for (before in listOf("x+", "x=", "x%", "x&", "x:", "x\\", "x@", "x#", "x/", "x.", "x_", "x-", "5", "o", "e\u0301", "\uD83D")) {
            assertNull(before, TypingBoundary.englishI("i", before, "en", true))
            assertNull(before, Autofix.fix(engine, "hrllo", before))
        }
        assertEquals("I", TypingBoundary.englishI("i", "typed ", "en", true))
        assertEquals("hello", Autofix.fix(engine, "hrllo", "typed "))
        assertNull(TypingBoundary.englishI("i", "", "en", false))
        assertNull(TypingBoundary.englishI("i", "", "fr", true))
        assertTrue(TypingBoundary.leftOfWord("l'"))
    }

    @Test fun recognizeOnlyNeverCreatesDictionaryCandidatesOrCallsContextModel() {
        // The old engine still sees the old neighbors: the guard is about commits, not ranking.
        assertEquals("son", engine.autocorrect("json"))
        for (word in listOf("thx", "json", "gradle", "adb")) {
            assertFalse(word, engine.isWord(word))
            assertNull(word, Autofix.fix(engine, word, "a "))
            assertTrue(word, engine.complete(word.take(2), 10).none { it.word == word })
            var calls = 0
            assertNull(ContextJudge.judgeCandidates(engine, "we say", word, null) { _, _ ->
                ++calls; floatArrayOf()
            })
            assertEquals(word, 0, calls)
        }
        val localized = SpellEngine(emptyList(), accented = true)
        assertFalse(Autofix.recognizesOnly(localized, "json"))
        assertFalse(Autofix.recognizesOnly(engine, "jsonic"))
    }

    @Test fun deferredPeriodAnchorsBothSidesAndSupportsUndoTail() {
        val pending = TypingBoundary.PendingPeriod("hrllo", "hello", "We say hrllo", 13)
        fun at(text: String, start: Int, end: Int = start, offset: Int = 0) =
            TypingBoundary.snapshot(text, start, end, offset, 161)
        assertTrue(pending.matches(at("We say hrllo.", 13)))
        assertTrue(pending.matches(at("We say hrllo. ", 13)))
        assertFalse(pending.matches(null))
        assertFalse(pending.matches(at("We say hrllo.", 13, offset = -1)))
        assertFalse(pending.matches(at("We say hrllo.com", 13)))
        assertFalse(pending.matches(at("We say hrllo..", 13)))
        assertFalse(pending.matches(at("We say hrllo. selected", 13, 22)))
        assertFalse(pending.matches(at("We say hrllo.com", 16)))
        assertFalse(pending.matches(at("You say hrllo.", 14)))
        assertFalse("same suffix, different absolute caret", pending.matches(at("We say hrllo.", 13, offset = 33)))
        assertNull(at("bad offset", -1))
        assertEquals("hrllo.", pending.originalTail)
        assertEquals("hello", pending.replacement)
    }

    @Test fun onlyPeriodCaretUpdatesOrNoOpsPreservePending() {
        val pending = TypingBoundary.PendingPeriod("hrllo", "hello", "We say hrllo", 13)
        assertTrue(pending.compatibleSelectionUpdate(12, 12, 13, 13))
        assertTrue(pending.compatibleSelectionUpdate(13, 13, 13, 13))
        assertFalse(pending.compatibleSelectionUpdate(13, 13, 6, 6))
        assertFalse(pending.compatibleSelectionUpdate(13, 13, 13, 14))
        assertFalse(pending.compatibleSelectionUpdate(12, 12, 14, 14))
    }
}
