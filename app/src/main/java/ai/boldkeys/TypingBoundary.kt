package ai.boldkeys

/** Automatic edits need a standalone word; a protected token can still be explicitly selected. */
internal object TypingBoundary {
    // Opening punctuation can also be a code delimiter. Prefer to abstain over rewriting its fragment.
    private const val GLUE = "@#/\\._-:+&=%"
    const val LOOK_BEHIND = 160

    fun leftOfWord(before: String): Boolean = before.lastOrNull()?.let { ch ->
        !ch.isLetterOrDigit() && ch !in GLUE && !Character.isSurrogate(ch) &&
            Character.getType(ch) !in marks
    } ?: true

    private val marks = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt())

    data class Snapshot(val before: String, val after: Char?, val caret: Int?, val hasSelection: Boolean) {
        val atWordEnd: Boolean get() = !hasSelection && (after == null || after.isWhitespace())
    }

    /** Convert a single Android surrounding-text observation. -1 is an unknown absolute offset. */
    fun snapshot(text: CharSequence, start: Int, end: Int, offset: Int, limit: Int): Snapshot? {
        if (start !in 0..text.length || end !in 0..text.length) return null
        val left = minOf(start, end)
        val right = maxOf(start, end)
        val caret = if (offset in 0..(Int.MAX_VALUE - left)) offset + left else null
        return Snapshot(text.subSequence(maxOf(0, left - limit), left).toString(),
            text.getOrNull(right), caret, start != end)
    }

    fun englishI(word: String, before: String, language: String, autoCapitals: Boolean): String? =
        "I".takeIf { word == "i" && language == "en" && autoCapitals && leftOfWord(before) }

    /** A late callback may start before the edit; only its destination must match. */
    fun keepsSelectionAnchor(caret: Int, oldStart: Int, oldEnd: Int, start: Int, end: Int): Boolean =
        (oldStart == start && oldEnd == end) || (start == caret && end == caret)

    data class PendingPeriod(val original: String, val replacement: String, val exactTextBeforePeriod: String,
                             val caretAfterPeriod: Int) {
        val originalTail: String get() = "$original."
        val anchor: String get() = "$exactTextBeforePeriod."

        fun matches(current: Snapshot?): Boolean = current != null && current.caret == caretAfterPeriod &&
            current.before == anchor && current.atWordEnd

        fun compatibleSelectionUpdate(oldStart: Int, oldEnd: Int, start: Int, end: Int): Boolean =
            keepsSelectionAnchor(caretAfterPeriod, oldStart, oldEnd, start, end)
    }
}
