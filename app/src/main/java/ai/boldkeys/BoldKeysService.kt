package ai.boldkeys

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import java.io.File
import java.util.concurrent.Executors

/** The keyboard service: turns presses from [KeyboardView] into text, and runs the suggestions, autocorrect and trackpad. */
class BoldKeysService : InputMethodService(), KeyboardView.Listener, SuggestionBar.Listener {
    private lateinit var kb: KeyboardView
    private lateinit var bar: SuggestionBar
    private var inlineAutofill: InlineAutofillStrip? = null
    private lateinit var feedback: Feedback

    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var engine: SpellEngine? = null
    @Volatile private var engineLang = ""
    private var lang = "en" // the language of the dictionary in use; follows the setting
    private var autocorrectOn = true
    private var suggestOn = true
    private var emoticonsOn = true
    private var autoCapsOn = true
    private var doubleSpaceOn = true
    private var nextWordOn = true
    private var learnedStamp = 0L
    private var learnedRevision = 0L
    private var engineGeneration = 0
    @Volatile private var learningAllowed = false // no editor means no personalized updates
    private var urlLike = false // a web-address field: suggestions only, nothing is changed for the user
    private var smart = false // dictionary features allowed by the editor; URI fields use suggestions only
    private data class SuggestionTarget(
        val editor: InputConnection,
        val snapshot: TypingBoundary.Snapshot,
        val language: String,
        val reportedSelection: Pair<Int, Int>?,
    )
    private data class DisplayedSuggestions(val words: List<String>, val target: SuggestionTarget)
    private var shown: DisplayedSuggestions? = null
    private data class PendingCaretMove(
        val editor: InputConnection,
        val origin: SuggestionTarget?,
        val reportedSelection: Pair<Int, Int>?,
    )
    private var pendingCaretMove: PendingCaretMove? = null
    private var moveOriginCaptured = false

    // The context model (optional): judges the word just typed by the sentence around it, a moment after the space is typed.
    private val lmWorker = Executors.newSingleThreadExecutor()
    @Volatile private var lm: ContextLm? = null
    @Volatile private var lmId: String? = null
    private var contextOn = false
    @Volatile private var lmJob = 0
    private var lmCaret: Int? = null

    /** The last autocorrect, kept so Backspace right after it can put back what was typed. */
    private class Undo(val typed: String, val fixed: String, val sep: String,
                       val editor: InputConnection, val caret: Int)
    private var undo: Undo? = null

    private data class DeferredPeriod(val pending: TypingBoundary.PendingPeriod, val editor: InputConnection)
    private var deferredPeriod: DeferredPeriod? = null
    private data class FirstSpace(val editor: InputConnection, val caret: Int, val time: Long)
    private var firstSpace: FirstSpace? = null

    private fun clearTransientTypingEdits() {
        deferredPeriod = null
        undo = null
        lmCaret = null
        ++lmJob
        firstSpace = null
    }

    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "voiceTyping", Parakeet.PREF, "language", "layout" -> ui.post {
                if (!Prefs.voiceTyping(this) || key != "voiceTyping") {
                    cancelVoice()
                    Parakeet.evict()
                }
                updateVoice()
            }
            Prefs.THEME -> if (isInputViewShown && ::kb.isInitialized && ::bar.isInitialized) applyKeyboardAppearance()
            Prefs.BACKLIGHT_MODE, Prefs.BACKLIGHT_LEVEL,
            Prefs.BACKLIGHT_COLOR, Prefs.OCEAN_DRIVE_BACKLIGHT_COLOR ->
                if (isInputViewShown && ::kb.isInitialized) kb.applyBacklightSettings()
        }
    }
    private var voiceCapture: VoiceCapture? = null
    private var voiceEpoch = 0
    private var voiceEditor = false
    private var voicePhase = KeyboardView.VoiceState.IDLE
    private var voiceAnchor: VoiceEditorAnchor? = null

    private fun voiceReady() = voiceEditor && Prefs.voiceTyping(this) &&
        (VoiceModel.installed(this) || Parakeet.enabled(this, Prefs.language(this))) &&
        checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
    private fun updateVoice() {
        if (!::kb.isInitialized) return
        kb.voiceEnabled = voiceReady() && voicePhase == KeyboardView.VoiceState.IDLE
        kb.voiceState = voicePhase
    }
    private fun cancelVoice() {
        ++voiceEpoch; voiceCapture?.cancel(); voiceCapture = null; voiceAnchor = null
        voicePhase = KeyboardView.VoiceState.IDLE
        if (::kb.isInitialized) kb.resetVoiceGesture()
        updateVoice()
    }
    override fun onVoiceCancel() { cancelVoice() }
    override fun onVoiceStart(): Boolean {
        deferredPeriod = null
        if (!voiceReady() || voicePhase != KeyboardView.VoiceState.IDLE) return false
        val connection = currentInputConnection ?: return false
        val anchor = runCatching { VoiceEditorAnchor.capture(connection) }.getOrNull() ?: return false
        val epoch = ++voiceEpoch
        voiceAnchor = anchor; voicePhase = KeyboardView.VoiceState.STARTING
        ++lmJob; undo = null; firstSpace = null
        val capture = VoiceCapture(this, Prefs.language(this), { phase ->
            if (epoch == voiceEpoch) {
                when (phase) {
                    VoiceCapture.Phase.RECORDING -> if (voicePhase == KeyboardView.VoiceState.STARTING) {
                        voicePhase = KeyboardView.VoiceState.RECORDING
                        if (::feedback.isInitialized) feedback.key()
                    }
                    VoiceCapture.Phase.TRANSCRIBING -> voicePhase = KeyboardView.VoiceState.TRANSCRIBING
                }
                updateVoice()
            }
        }, { text, error -> completeVoice(epoch, connection, text, error) })
        voiceCapture = capture
        updateVoice(); capture.start()
        return true
    }
    override fun onVoiceStop() {
        if (voicePhase != KeyboardView.VoiceState.STARTING && voicePhase != KeyboardView.VoiceState.RECORDING) return
        voicePhase = KeyboardView.VoiceState.TRANSCRIBING
        updateVoice(); voiceCapture?.stop()
    }

    /** Delayed output may only write into the untouched editor that began this recording. */
    private fun completeVoice(epoch: Int, connection: android.view.inputmethod.InputConnection, text: String?, error: String?) {
        if (epoch != voiceEpoch || voicePhase == KeyboardView.VoiceState.IDLE) return
        val eligible = voiceReady() && currentInputConnection === connection &&
            runCatching { voiceAnchor?.matches(connection) == true }.getOrDefault(false)
        val output = text?.takeIf { it.isNotBlank() && error == null && voicePhase == KeyboardView.VoiceState.TRANSCRIBING }
            ?.let { voiceAnchor?.insertion(it) }
        cancelVoice()
        if (!eligible) return
        if (output != null) {
            // Only word-boundary spacing is added; never invoke Send or autocorrect.
            ++lmJob; undo = null; firstSpace = null
            if (runCatching { connection.commitText(output, 1) }.getOrDefault(false)) scheduleRefresh()
        } else if (error != null && ::kb.isInitialized) {
            // Nonvisual feedback only; never announce the transcript or add keyboard UI.
            kb.announceForAccessibility(error)
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSharedPreferences("bk", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(preferenceListener)
        loadEngine(Prefs.language(this))
    }

    /** Builds the dictionary for [language] behind the typing; until it is ready there are no suggestions. */
    private fun loadEngine(language: String) {
        if (language == engineLang) return
        saveLearned()
        engineLang = language; lang = language; engine = null
        learnedStamp = 0L
        val generation = ++engineGeneration
        worker.execute {
            val words = assets.open(Lang.wordsAsset(language)).bufferedReader().use { it.readText() }
            val e = SpellEngine.fromTsv(words, Lang.hasAccents(language), Lang.extraAccentFold(language))
            runCatching { e.loadFollowers(assets.open(Lang.pairsAsset(language)).bufferedReader().use { it.readText() }) }
            if (language == "en") runCatching { e.loadSupplement(assets.open("suggestion_phrases_en.tsv").bufferedReader().use { it.readText() }) }
            ui.post {
                if (generation != engineGeneration || engineLang != language) return@post
                // Read Settings edits at publication, never publish a worker's stale private snapshot.
                e.loadLearned(readLearned(language))
                learnedStamp = learningStamp(learnedFile())
                learnedRevision = LearningFiles.revision(this, language)
                e.onLearnedChanged = { ui.removeCallbacks(saveLearning); ui.postDelayed(saveLearning, 1000) }
                e.setLayout(Prefs.layout(this)); e.british = Prefs.spelling(this) == "uk"
                engine = e
                refreshStrip()
            }
        }
    }

    override fun onDestroy() { Parakeet.evict(); getSharedPreferences("bk", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(preferenceListener); cancelVoice(); saveLearned(); lmWorker.execute { lm?.close(); lm = null }; super.onDestroy() }

    /** Loads the chosen model when the setting is on (and one is installed), and lets go of it when it is off or changed. */
    private fun syncContextModel() {
        ContextModels.init(this)
        val want = if (contextOn) ContextModels.selected() else null
        if (want?.id == lmId) return
        lmId = want?.id
        lmWorker.execute {
            lm?.close(); lm = null
            if (want != null) lm = ContextLm.load(ContextModels.file(want).absolutePath)
        }
    }

    /**
     * After a space or punctuation mark has been typed, asks the model whether the word before it was the right one. This runs behind the typing
     * (the space is already in): if the model disagrees and nothing has been typed since, the word is swapped in place and Backspace undoes it.
     */
    private fun judgeInContext(word: String, fixed: String?, sep: String, before: String,
                               editor: InputConnection, caret: Int) {
        val e = engine ?: return
        if (!contextOn || !autocorrectOn || lm == null || Autofix.recognizesOnly(e, word) ||
            !Autofix.eligible(word, before, e.accented) || !word.all { it.isLetter() || it == '\'' }) return
        val left = ContextJudge.leftContext(before) ?: return
        val shownWord = fixed ?: word
        val leftAnchor = (before + shownWord + sep).takeLast(TypingBoundary.LOOK_BEHIND)
        val job = ++lmJob
        lmCaret = caret
        lmWorker.execute {
            val model = lm ?: return@execute
            if (job != lmJob) return@execute // a newer word has been typed: this one is stale
            val pick = ContextJudge.judge(model, e, left, word, fixed, sep != " ") ?: return@execute
            ui.post { applyContextPick(e, job, word, shownWord, pick, sep, editor, caret, leftAnchor) }
        }
    }

    /** Revalidate delayed model output against the current editor and the local output policy. */
    private fun applyContextPick(e: SpellEngine, job: Int, word: String, shownWord: String, pick: String, sep: String,
                                 editor: InputConnection, caret: Int, leftAnchor: String) {
        val ic = currentInputConnection ?: return
        if (ic !== editor || !smart || !contextOn || !autocorrectOn || urlLike || engine !== e ||
            Autofix.recognizesOnly(e, word) || !SuggestionSafety.allows(pick) || job != lmJob) return
        lmCaret = null
        val tail = shownWord + sep
        val snapshot = editorSnapshot(ic, leftAnchor.length) ?: return
        if (!snapshot.atWordEnd || snapshot.before != leftAnchor || snapshot.caret != caret) return
        val out = matchCase(word, pick)
        if (!replaceBeforeCursor(ic, tail, out + sep)) return
        firstSpace = null
        undo = Undo(word, out, sep, editor, caret - tail.length + out.length + sep.length)
        refreshAutoCaps(); refreshStrip()
    }

    // ---- closing when the user taps outside the keyboard

    private val hideRunnable = Runnable { requestHideSelf(0) }
    private var watchingOutside = false

    internal fun isAppearanceTestEditor(info: EditorInfo?): Boolean =
        info != null && info.packageName == packageName && info.privateImeOptions == APPEARANCE_TEST_IME_OPTION

    /**
     * Asks Android to report touches that land outside the keyboard (the touch still goes on to the app underneath). A tap in the text field
     * you are typing in moves the cursor or restarts input, and that cancels the hide, so tapping back into the field keeps the keyboard up.
     */
    private fun watchOutsideTouches() {
        if (watchingOutside) return
        val w = window?.window ?: return
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        val inner = w.callback
        w.callback = object : Window.Callback by inner {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && !isAppearanceTestEditor(currentInputEditorInfo)) {
                    val field = editorOnScreen
                    val slop = 12 * resources.displayMetrics.density // the field's position lags a few pixels while the page shifts
                    val inField = field != null && event.rawX in field.left - slop..field.right + slop && event.rawY in field.top - slop..field.bottom + slop
                    ui.removeCallbacks(hideRunnable)
                    if (!inField) ui.postDelayed(hideRunnable, 330) // a tap in the text field you are typing in keeps the keyboard up
                }
                return inner.dispatchTouchEvent(event)
            }
        }
        watchingOutside = true
    }

    /** Tapping the text field you are already typing in makes the app ask for the keyboard: that cancels a pending close, even if the cursor does not move. */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        ui.removeCallbacks(hideRunnable)
        return super.onShowInputRequested(flags, configChange)
    }

    override fun onCreateInputView(): View {
        inlineAutofill?.clear()
        watchOutsideTouches()
        feedback = Feedback(this)
        kb = KeyboardView(this, feedback, this).apply { personalizedLearningAllowed = learningAllowed }
        bar = SuggestionBar(this, feedback, this) { kb.isShiftHeld() }
        updateVoice()
        return LinearLayout(this).apply {
            root = this
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = true // Shift and the trackpad are independent fingers.
            setBackgroundColor(0xFF000000.toInt())
            val strip = InlineAutofillStrip(this@BoldKeysService, bar)
            inlineAutofill = strip
            addView(strip, LinearLayout.LayoutParams(-1, -2))
            addView(kb, LinearLayout.LayoutParams(-1, -2))
            // The keyboard is drawn edge to edge: keep the keys clear of the system's navigation bar.
            setOnApplyWindowInsetsListener { v, insets -> applyBarInsets(v, insets); insets }
        }
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? =
        InlineAutofillStrip.request(this, uiExtras)

    override fun onInlineSuggestionsResponse(response: android.view.inputmethod.InlineSuggestionsResponse): Boolean =
        inlineAutofill?.show(response.inlineSuggestions) ?: false

    private var root: View? = null

    private fun applyKeyboardAppearance() {
        kb.applySettings()
        bar.applyTheme(Prefs.keyTheme(this))
    }

    private fun applyBarInsets(v: View, insets: android.view.WindowInsets) {
        val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
        // any of these can be the one that carries the bar's height, depending on the navigation mode and when the window was shown
        val bottom = maxOf(bars.bottom, insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom, insets.getInsets(android.view.WindowInsets.Type.tappableElement()).bottom)
        if (v.paddingBottom != bottom || v.paddingLeft != bars.left || v.paddingRight != bars.right) v.setPadding(bars.left, 0, bars.right, bottom)
    }

    /** The window can be shown before its insets arrive (or with stale ones), which left the bottom row under the navigation bar until the keyboard was switched. Ask again, and read them directly. */
    private fun refreshInsets() {
        val v = root ?: return
        v.requestApplyInsets()
        v.rootWindowInsets?.let { applyBarInsets(v, it) }
    }

    override fun onWindowShown() { super.onWindowShown(); refreshInsets(); root?.postDelayed({ refreshInsets() }, 250) }

    override fun onEvaluateFullscreenMode() = false

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        resetTrackpad()
        inlineAutofill?.clear()
        // Flush the previous ordinary editor before changing policy. Incognito text is never added.
        cancelVoice()
        saveLearned()
        clearTransientTypingEdits()
        selStart = info.initialSelStart; selEnd = info.initialSelEnd
        smart = false; shown = null // no prior-editor candidates while new input policy is being applied
        super.onStartInput(info, restarting)
        applyLearningPolicy(info)
        if (::kb.isInitialized) kb.resetAccessibilityInput()
        if (::bar.isInitialized) bar.setSuggestions(emptyList()) // remove prior-editor candidate nodes immediately
    }

    private fun applyLearningPolicy(info: EditorInfo) {
        voiceEditor = info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            info.inputType and InputType.TYPE_MASK_VARIATION !in SECRET_VARIATIONS
        updateVoice()
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        learningAllowed = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0 &&
            info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            variation !in SECRET_VARIATIONS && variation != InputType.TYPE_TEXT_VARIATION_URI
        if (::kb.isInitialized) { kb.personalizedLearningAllowed = learningAllowed; kb.setEnterAction(info.imeOptions) }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyLearningPolicy(info)
        ui.removeCallbacks(hideRunnable)
        // what the user chose in Settings, read afresh each time the keyboard opens
        autocorrectOn = Prefs.autocorrect(this); suggestOn = Prefs.suggestions(this); emoticonsOn = Prefs.emoticons(this); autoCapsOn = Prefs.autoCapitals(this)
        doubleSpaceOn = Prefs.doubleSpace(this); nextWordOn = Prefs.nextWord(this); loadEngine(Prefs.language(this))
        engine?.british = Prefs.spelling(this) == "uk"; engine?.setLayout(Prefs.layout(this))
        contextOn = Prefs.contextModel(this) && lang == "en"; syncContextModel() // the context model has only been measured on English
        if (!restarting) kb.resetPicker() // a new text field starts on the letter keys, even if the last one left the emoji picker open (a restart in the same field leaves it alone)
        applyKeyboardAppearance()
        reloadLearnedIfChanged()
        currentInputConnection?.requestCursorUpdates(android.view.inputmethod.InputConnection.CURSOR_UPDATE_MONITOR or android.view.inputmethod.InputConnection.CURSOR_UPDATE_FILTER_EDITOR_BOUNDS)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        // search boxes (e.g. NewPipe) often set "no suggestions" + "filter" because the app shows its own; the user still wants help typing there
        val search = info.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_SEARCH
        // address bars (Brave, Chrome) double as search boxes: they get the suggestion strip but are never auto-corrected or rewritten
        urlLike = variation == InputType.TYPE_TEXT_VARIATION_URI
        smart = cls == InputType.TYPE_CLASS_TEXT &&
            (search || urlLike || info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0) &&
            variation !in (if (search || urlLike) SECRET_VARIATIONS else PRIVATE_VARIATIONS)
        clearTransientTypingEdits()
        refreshAutoCaps()
        refreshStrip()
        refreshInsets()
    }

    override fun onFinishInputView(finishingInput: Boolean) { resetTrackpad(); clearTransientTypingEdits(); inlineAutofill?.clear(); cancelVoice(); super.onFinishInputView(finishingInput) }
    override fun onWindowHidden() {
        resetTrackpad()
        clearTransientTypingEdits()
        inlineAutofill?.clear()
        cancelVoice()
        Parakeet.evict()
        super.onWindowHidden()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            cancelVoice()
            Parakeet.evict()
        }
    }
    override fun onFinishInput() {
        resetTrackpad()
        clearTransientTypingEdits()
        inlineAutofill?.clear()
        cancelVoice(); voiceEditor = false; updateVoice()
        super.onFinishInput()
        saveLearned()
        learningAllowed = false; smart = false; shown = null
        if (::bar.isInitialized) bar.setSuggestions(emptyList())
        if (::kb.isInitialized) { kb.personalizedLearningAllowed = false; kb.resetAccessibilityInput() }
    }

    /** Where the text field being typed in is on the screen (kept up to date by the system), so a tap in it is not mistaken for a tap away. */
    private var editorOnScreen: android.graphics.RectF? = null

    override fun onUpdateCursorAnchorInfo(info: android.view.inputmethod.CursorAnchorInfo) {
        val b = info.editorBoundsInfo?.editorBounds
        editorOnScreen = b?.let { android.graphics.RectF(it).also { r -> info.matrix.mapRect(r) } }
    }

    private var selStart = 0
    private var selEnd = 0
    private var dragAnchor = -1 // where a trackpad selection started; -1 when none is being dragged
    private var dragFocus = 0

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if ((voicePhase != KeyboardView.VoiceState.IDLE) && (oldSelStart != newSelStart || oldSelEnd != newSelEnd)) cancelVoice()
        if (deferredPeriod?.pending?.compatibleSelectionUpdate(oldSelStart, oldSelEnd, newSelStart, newSelEnd) == false) {
            deferredPeriod = null
        }
        fun keepsAnchor(caret: Int) =
            TypingBoundary.keepsSelectionAnchor(caret, oldSelStart, oldSelEnd, newSelStart, newSelEnd)
        if (undo?.caret?.let(::keepsAnchor) == false) undo = null
        if (firstSpace?.caret?.let(::keepsAnchor) == false) firstSpace = null
        if (lmCaret?.let(::keepsAnchor) == false) { lmCaret = null; ++lmJob }
        selStart = newSelStart; selEnd = newSelEnd
        ui.removeCallbacks(hideRunnable) // the cursor moved: the tap was in the field, not away from it
        if (::bar.isInitialized) scheduleRefresh()
    }

    /**
     * The strip and the automatic capital need several calls into the app (the text before the cursor, the selection, the caps mode). Doing them inside
     * the key press held the press up for milliseconds, so they wait a few milliseconds instead, and a burst of typing does them once at the end.
     */
    private val refreshNow = Runnable { refreshAutoCaps(); refreshStrip() }
    private fun scheduleRefresh() { ui.removeCallbacks(refreshNow); ui.postDelayed(refreshNow, 14) }

    // ---- typing

    override fun onText(text: String) {
        pendingCaretMove = null
        if (voicePhase != KeyboardView.VoiceState.IDLE) cancelVoice()
        ++lmJob; lmCaret = null
        val period = deferredPeriod
        deferredPeriod = null // every subsequent action consumes or cancels the pending decision
        val previousSpace = firstSpace
        firstSpace = null
        val ic = currentInputConnection ?: return
        val prose = smart && !urlLike
        if (text == " " && prose && period != null && finishPeriod(ic, period)) return
        val e = engine
        val separator = prose && text.length == 1 && text[0] in SEPARATORS
        val checkEmoticon = prose && emoticonsOn && text.length == 1 && (separator || text[0] in EMOTICON_ENDS)
        val snapshot = when {
            separator -> editorSnapshot(ic)
            checkEmoticon -> editorSnapshot(ic, 6)
            else -> null
        }
        if (doubleSpaceOn && text == " " && snapshot?.atWordEnd == true && previousSpace != null && previousSpace.editor === ic &&
            snapshot.caret == previousSpace.caret &&
            DoubleSpacePeriod.shouldReplace(snapshot.before.takeLast(DoubleSpacePeriod.LOOK_BEHIND), SystemClock.uptimeMillis(), previousSpace.time)) {
            undo = null
            if (!replaceBeforeCursor(ic, " ", ". ")) ic.commitText(" ", 1)
            refreshAutoCaps(); refreshStrip()
            return
        }
        if (checkEmoticon && snapshot != null && convertEmoticon(ic, text, snapshot)) return
        if (separator && snapshot != null) {
            val word = wordAtEnd(snapshot.before)
            if (word.isNotEmpty()) {
                val ctx = snapshot.before.dropLast(word.length)
                val standalone = TypingBoundary.leftOfWord(ctx)
                val recognized = e != null && Autofix.recognizesOnly(e, word)
                val canLearn = standalone && snapshot.atWordEnd && learningAllowed && !recognized
                // A colon or question mark can begin a URL scheme/query. Keep their raw prefix.
                val mayCorrect = Lang.autoReplaces(lang) && !recognized && standalone && snapshot.atWordEnd && snapshot.caret != null &&
                    text != ":" && text != "?"
                val candidate = if (!mayCorrect) null else
                    TypingBoundary.englishI(word, ctx, lang, autoCapsOn)
                        ?: if (autocorrectOn && e != null) Autofix.fix(e, word, ctx)?.takeIf(SuggestionSafety::allows)
                            ?.let { matchCase(word, it) } else null
                val mayUseContext = mayCorrect && text != "." && autocorrectOn && contextOn && lm != null && e != null
                if (text == ".") {
                    // The editor sees the period immediately. Only an immediately following keyboard
                    // Space and an unmodified editor/tail let us finish a plain sentence correction.
                    undo = null
                    val pending = if (candidate != null && candidate != word && snapshot.caret != null)
                        TypingBoundary.PendingPeriod(word, candidate, snapshot.before, snapshot.caret + 1) else null
                    // A period may still turn out to be part of a URL; do not learn the prefix yet.
                    if (ic.commitText(".", 1) && pending != null) deferredPeriod = DeferredPeriod(pending, ic)
                    scheduleRefresh()
                    return
                }
                if (candidate != null && candidate != word && snapshot.caret != null) {
                    val caret = snapshot.caret - word.length + candidate.length + text.length
                    if (!replaceBeforeCursor(ic, word, candidate + text)) {
                        undo = null
                        ic.commitText(text, 1)
                        scheduleRefresh()
                        return
                    }
                    undo = Undo(word, candidate, text, ic, caret)
                    rememberSpace(ic, text, caret)
                    refreshAutoCaps(); refreshStrip()
                    if (mayUseContext) judgeInContext(word, candidate, text, ctx, ic, caret)
                    return
                }
                if (canLearn && e != null && text != ":" && text != "?") { reloadLearnedIfChanged(); e.noteTyped(word, previousWordForLearning(e, ctx)) }
                if (mayUseContext) {
                    val inserted = ic.commitText(text, 1)
                    undo = null; refreshAutoCaps(); refreshStrip()
                    if (inserted) {
                        val caret = snapshot.caret + text.length
                        rememberSpace(ic, text, caret)
                        judgeInContext(word, null, text, ctx, ic, caret)
                    }
                    return
                }
            }
        }
        undo = null
        if (ic.commitText(text, 1) && snapshot?.atWordEnd == true) {
            snapshot.caret?.let { rememberSpace(ic, text, it + text.length) }
        }
        scheduleRefresh()
    }

    private fun rememberSpace(ic: InputConnection, text: String, caret: Int) {
        if (doubleSpaceOn && text == " ") firstSpace = FirstSpace(ic, caret, SystemClock.uptimeMillis())
    }

    private fun replaceBeforeCursor(ic: InputConnection, original: String, replacement: String): Boolean {
        ic.beginBatchEdit()
        try {
            if (!ic.deleteSurroundingText(original.length, 0)) return false
            if (ic.commitText(replacement, 1)) return true
            ic.commitText(original, 1)
            return false
        } finally {
            ic.endBatchEdit()
        }
    }

    private fun editorSnapshot(ic: InputConnection, before: Int = TypingBoundary.LOOK_BEHIND): TypingBoundary.Snapshot? {
        val text = ic.getSurroundingText(before, 1, 0) ?: return null
        return TypingBoundary.snapshot(text.text, text.selectionStart, text.selectionEnd, text.offset, before)
    }

    private fun finishPeriod(ic: InputConnection, state: DeferredPeriod): Boolean {
        val p = state.pending
        if (ic !== state.editor || !p.matches(editorSnapshot(ic, TypingBoundary.LOOK_BEHIND + 1))) return false
        if (!replaceBeforeCursor(ic, p.originalTail, p.replacement + ". ")) return false
        undo = Undo(p.original, p.replacement, ". ", ic,
            p.caretAfterPeriod + p.replacement.length - p.original.length + 1)
        refreshAutoCaps(); refreshStrip()
        return true
    }

    /** Turns a text emoticon just completed by [typed] into its emoji; the undo list remembers it so Backspace gives the text back. */
    private fun convertEmoticon(ic: InputConnection, typed: String, snapshot: TypingBoundary.Snapshot): Boolean {
        val caret = snapshot.caret ?: return false
        if (!snapshot.atWordEnd) return false
        val before = snapshot.before
        fun boundary(len: Int, k: String) = len == k.length || before[len - k.length - 1].isWhitespace()
        val now = before + typed
        for ((k, emoji) in Layouts.emoticonsNow) if (now.endsWith(k) && boundary(now.length, k)) {
            if (!replaceBeforeCursor(ic, k.dropLast(1), emoji)) return false
            undo = Undo(k, emoji, "", ic, caret - (k.length - 1) + emoji.length)
            refreshAutoCaps(); refreshStrip()
            return true
        }
        if (typed.length == 1 && typed[0] in SEPARATORS) {
            for ((k, emoji) in Layouts.emoticonsOnSpace) if (before.endsWith(k) && boundary(before.length, k)) {
                if (!replaceBeforeCursor(ic, k, emoji + typed)) return false
                val after = caret - k.length + emoji.length + typed.length
                undo = Undo(k, emoji, typed, ic, after)
                rememberSpace(ic, typed, after)
                refreshAutoCaps(); refreshStrip()
                return true
            }
        }
        return false
    }

    private val directCallGuard = DirectCallGuard()
    override fun onShortcutGestureStart() { deferredPeriod = null; firstSpace = null; directCallGuard.beginGesture() }

    override fun onShortcut(letter: Char): Boolean {
        deferredPeriod = null; firstSpace = null; ++lmJob
        if (voicePhase != KeyboardView.VoiceState.IDLE) cancelVoice()
        val sc = Shortcuts.get(this, letter) ?: return false
        if (sc.type == Shortcut.DIRECT_CALL && !directCallGuard.acquire()) return true
        val result = Shortcuts.execute(this, sc)
        result.text?.let { onText(it) }
        result.error?.let { android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show() }
        return true
    }

    /** A letter was held and an accented form chosen: it replaces the plain letter that was typed when the key went down. */
    override fun onAccent(accent: String) {
        pendingCaretMove = null
        deferredPeriod = null; ++lmJob
        if (voicePhase != KeyboardView.VoiceState.IDLE) cancelVoice()
        val ic = currentInputConnection ?: return
        firstSpace = null
        undo = null
        ic.deleteSurroundingText(1, 0)
        ic.commitText(accent, 1)
        refreshAutoCaps()
        refreshStrip()
    }

    override fun onDelete() {
        pendingCaretMove = null
        deferredPeriod = null; ++lmJob
        if (voicePhase != KeyboardView.VoiceState.IDLE) cancelVoice()
        val ic = currentInputConnection ?: return
        firstSpace = null
        val u = undo
        if (u != null) {
            val tail = u.fixed + u.sep
            val snapshot = editorSnapshot(ic, tail.length)
            if (ic === u.editor && snapshot?.caret == u.caret && !snapshot.hasSelection && snapshot.before == tail) {
                // take the correction back: what was typed returns, and the word is learned so it is not "fixed" again
                undo = null
                if (!replaceBeforeCursor(ic, tail, u.typed + u.sep)) return
                if (learningAllowed && u.typed.all { it.isLetter() || it == '\'' }) {
                    reloadLearnedIfChanged(); engine?.teach(u.typed)
                }
                refreshAutoCaps(); refreshStrip()
                return
            }
        }
        undo = null
        if (ic.getSelectedText(0).isNullOrEmpty()) ic.deleteSurroundingText(lastCharLength(ic), 0) else ic.commitText("", 1)
        scheduleRefresh()
    }

    /** How many units the character before the cursor takes: one for a letter, but two or more for an emoji, a skin tone, a flag or a letter with its accent, which must go together or half of it is left behind. */
    private fun lastCharLength(ic: android.view.inputmethod.InputConnection): Int {
        val before = ic.getTextBeforeCursor(32, 0)?.toString() ?: return 1
        if (before.isEmpty()) return 1
        val it = android.icu.text.BreakIterator.getCharacterInstance()
        it.setText(before)
        val end = it.last()
        val start = it.previous()
        return if (start == android.icu.text.BreakIterator.DONE) 1 else (end - start).coerceAtLeast(1)
    }

    override fun onEnter() {
        pendingCaretMove = null
        deferredPeriod = null; ++lmJob
        if (voicePhase != KeyboardView.VoiceState.IDLE) cancelVoice()
        firstSpace = null
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noAction = info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        val e = engine
        val snapshot = if (smart && !urlLike && learningAllowed && e != null)
            currentInputConnection?.let { editorSnapshot(it) } else null
        val word = snapshot?.let { wordAtEnd(it.before) }.orEmpty()
        if (snapshot != null && snapshot.atWordEnd && word.isNotEmpty() && e != null && !Autofix.recognizesOnly(e, word)) {
            val before = snapshot.before.dropLast(word.length)
            if (TypingBoundary.leftOfWord(before)) {
                reloadLearnedIfChanged()
                e.noteTyped(word, previousWordForLearning(e, before))
            }
        }
        undo = null
        if (!noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
        refreshAutoCaps()
        refreshStrip()
    }

    // ---- suggestions

    private fun wordAtEnd(context: String): String {
        val before = context.takeLast(40)
        var i = before.length
        while (i > 0 && (before[i - 1].isLetter() || before[i - 1] == '\'')) i--
        if (i == 0 && before.length == 40) return ""
        var w = before.substring(i)
        w = w.trimStart('\'')
        return Lang.stripElision(w, lang)
    }

    private fun previousWord(before: String): String = Lang.stripElision(LearningData.previousWord(before), lang)

    // A protected predecessor is never a new pair key, but the ordinary next word is still learned.
    private fun previousWordForLearning(e: SpellEngine, before: String): String =
        previousWord(before).takeUnless { Autofix.recognizesOnly(e, it) }.orEmpty()

    private fun editorAllowsSuggestions(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return smart && info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            info.inputType and InputType.TYPE_MASK_VARIATION !in SECRET_VARIATIONS
    }

    private fun suggestionTarget(ic: InputConnection): SuggestionTarget? {
        val snapshot = editorSnapshot(ic) ?: run {
            // Some editors implement only the older cursor-relative reads.
            if (!ic.getSelectedText(0).isNullOrEmpty()) return null
            val before = ic.getTextBeforeCursor(TypingBoundary.LOOK_BEHIND, 0)?.toString() ?: return null
            val after = ic.getTextAfterCursor(1, 0) ?: return null
            TypingBoundary.Snapshot(before, after.firstOrNull(), null, false)
        }
        if (snapshot.hasSelection) return null
        return SuggestionTarget(ic, snapshot, lang, if (snapshot.caret == null) reportedSelection() else null)
    }

    private fun reportedSelection(): Pair<Int, Int>? = if (selStart >= 0 && selEnd >= 0) selStart to selEnd else null

    private fun awaitingCaret(target: SuggestionTarget?): Boolean {
        val move = pendingCaretMove ?: return false
        if (target == null) return true
        if (target.editor !== move.editor) return false
        val origin = move.origin
        if (origin == null) {
            if (move.reportedSelection != null && reportedSelection()?.let { it != move.reportedSelection } == true) return false
            // A recovered editor read may still be at the pre-dispatch cursor.
            pendingCaretMove = move.copy(origin = target)
            return true
        }
        if (target.snapshot.before != origin.snapshot.before || target.snapshot.after != origin.snapshot.after) return false
        val before = origin.snapshot.caret
        val after = target.snapshot.caret
        if (before != null && after != null && before != after) return false
        val previous = origin.reportedSelection
        val current = target.reportedSelection
        return previous == null || current == null || previous == current
    }

    override fun onStaleSuggestionTap() = scheduleRefresh()

    private fun refreshStrip() {
        if (!::bar.isInitialized || bar.trackpadActive) return
        val e = engine
        val target = if (e != null && suggestOn && editorAllowsSuggestions()) currentInputConnection?.let(::suggestionTarget) else null
        // A timer can run before the app applies a queued arrow. Keep the old strip frozen.
        if (awaitingCaret(target)) {
            if (target == null) publishSuggestions(emptyList(), null)
            return
        }
        pendingCaretMove = null
        val words = if (e != null && target != null) {
            val before = target.snapshot.before
            val word = wordAtEnd(before)
            when {
                word.isNotEmpty() -> e.suggest(word, 2, previousWord(before.dropLast(word.length))).map { matchCase(word, it.word) }
                nextWordOn -> nextWordSuggestions(e, before.takeLast(60))
                else -> emptyList()
            }.filter(SuggestionSafety::allows)
        } else emptyList()
        publishSuggestions(words, target)
    }

    private fun publishSuggestions(words: List<String>, target: SuggestionTarget?) {
        val previous = shown
        shown = target?.takeIf { words.isNotEmpty() }?.let { DisplayedSuggestions(words, it) }
        if (::bar.isInitialized) bar.setSuggestions(words, renew = previous != shown)
    }

    /** With no word being typed: the words that most often follow the one just finished, or the usual ways to start a sentence. */
    private fun nextWordSuggestions(e: SpellEngine, before: String): List<String> {
        if (before.isNotEmpty() && !before.last().isWhitespace()) return emptyList() // right after punctuation or a symbol: nothing sensible to offer
        val trimmed = before.trimEnd()
        val sentenceStart = trimmed.isEmpty() || trimmed.last() in ".!?" || before.endsWith("\n")
        val list = if (sentenceStart) Lang.starters(lang) else {
            val prev = previousWord(before)
            e.nextWords(Lang.stripElision(prev, lang), 2)
        }
        return list.map { w -> if (sentenceStart) w.replaceFirstChar { it.uppercase() } else w }
    }

    override fun onPick(index: Int): Boolean {
        if (::bar.isInitialized && bar.ownsStripTouches()) return false
        if (!editorAllowsSuggestions() || !suggestOn || (::kb.isInitialized && kb.pickerOpen())) return false
        val ic = currentInputConnection ?: return false
        val rendered = shown ?: return false
        val pick = rendered.words.getOrNull(index) ?: return false
        if (!LearningData.validWord(pick) || !SuggestionSafety.allows(pick)) return false
        val live = suggestionTarget(ic)
        if (rendered.target.editor !== ic || rendered.target != live || awaitingCaret(live)) {
            scheduleRefresh()
            return false
        }

        val before = rendered.target.snapshot.before
        val word = wordAtEnd(before)
        deferredPeriod = null
        if (voicePhase != KeyboardView.VoiceState.IDLE) cancelVoice()
        firstSpace = null
        shown = null
        ++lmJob
        val inserted = if (word.isEmpty()) ic.commitText("$pick ", 1) else replaceBeforeCursor(ic, word, "$pick ")
        if (inserted && learningAllowed) {
            reloadLearnedIfChanged()
            engine?.let { it.noteTyped(pick, previousWordForLearning(it, before.dropLast(word.length)), selected = true) }
        }
        undo = null
        refreshAutoCaps(); refreshStrip()
        return inserted
    }

    /** Gives [cand] the capitals [typed] had: ALL CAPS stays all caps, a first capital stays a first capital. */
    private fun matchCase(typed: String, cand: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> cand.uppercase()
        typed.isNotEmpty() && typed[0].isUpperCase() -> cand.replaceFirstChar { it.uppercase() }
        else -> cand
    }

    // ---- trackpad

    private fun resetTrackpad() {
        pendingCaretMove = null
        moveOriginCaptured = false
        if (::bar.isInitialized) bar.resetTouch(notify = false)
        dragAnchor = -1
    }

    override fun onTrackpadGesture(active: Boolean) {
        moveOriginCaptured = false
        dragAnchor = -1
        if (!active) scheduleRefresh()
    }

    override fun onMove(dx: Int, dy: Int, select: Boolean) {
        if ((dx != 0 || dy != 0) && (voicePhase != KeyboardView.VoiceState.IDLE)) cancelVoice()
        if (select && (dx != 0 || dy != 0)) kb.cancelShiftHold()
        if (dx != 0 || dy != 0) clearTransientTypingEdits()
        if (kb.isCurrencyHeld()) { kb.trackpadVolume(dy); return } // the currency key (with the speaker) is held: the trackpad's up and down are the volume
        if (kb.pickerOpen()) { kb.pickerScroll(dx, dy); return } // with the symbol or emoji picker open the trackpad scrolls it
        val touchGesture = ::bar.isInitialized && bar.trackpadActive
        if ((!touchGesture || !moveOriginCaptured || pendingCaretMove == null) && (dx != 0 || dy != 0)) {
            moveOriginCaptured = touchGesture
            val ic = currentInputConnection
            val observableEditor = ic?.takeIf { suggestOn && editorAllowsSuggestions() }
            val origin = observableEditor?.let(::suggestionTarget)
            val atHorizontalEdge = origin?.snapshot?.caret != null && dy == 0 &&
                ((dx < 0 && origin.snapshot.caret == 0) ||
                    (dx > 0 && origin.snapshot.after == null && ic?.getTextAfterCursor(1, 0)?.isEmpty() == true))
            if (!atHorizontalEdge) {
                pendingCaretMove = observableEditor?.let { PendingCaretMove(it, origin, reportedSelection()) }
            } else {
                val prior = pendingCaretMove
                if (prior?.origin != null && prior.origin != origin) pendingCaretMove = null
            }
        }
        if (!touchGesture) scheduleRefresh()
        val meta = if (select) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        fun press(code: Int, times: Int) {
            repeat(kotlin.math.abs(times)) {
                val t = SystemClock.uptimeMillis()
                currentInputConnection?.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
                currentInputConnection?.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
            }
        }
        if (!select || dy != 0) dragAnchor = -1
        if (select && dx != 0 && dy == 0) {
            // Shift+arrow key events are ignored by many apps (browsers, custom editors), so select by setting the range directly.
            if (dragAnchor < 0) { dragAnchor = selStart; dragFocus = selEnd; if (selStart != selEnd && dx < 0) { dragAnchor = selEnd; dragFocus = selStart } }
            dragFocus = (dragFocus + dx).coerceAtLeast(0)
            if (currentInputConnection?.setSelection(minOf(dragAnchor, dragFocus), maxOf(dragAnchor, dragFocus)) == true) { undo = null; return }
            dragAnchor = -1
        }
        if (dx != 0) press(if (dx > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT, dx)
        if (dy != 0) press(if (dy > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, dy)
        undo = null
    }

    private fun refreshAutoCaps() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        if (info.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return
        if (!::kb.isInitialized) return
        kb.setAutoShift(autoCapsOn && ic.getCursorCapsMode(info.inputType) != 0)
    }

    // ---- bounded words, preferences and pairs, kept in the existing private file

    private val saveLearning = Runnable { saveLearned() }
    private fun learnedFile() = File(filesDir, Lang.learnedName(lang))

    private fun readLearned(language: String = lang): Map<String, Int> = runCatching {
        File(filesDir, Lang.learnedName(language)).takeIf { it.isFile && it.length() <= LearningData.MAX_FILE_BYTES }
            ?.readText()?.let(LearningData::parse)
    }.getOrNull() ?: emptyMap()

    /** Settings edits (including clearing) replace memory before the next learning action. */
    private fun learningStamp(f: File): Long = if (f.exists()) 31 * f.lastModified() + f.length() else 0L

    private fun reloadLearnedIfChanged() {
        val e = engine ?: return
        val stamp = learningStamp(learnedFile())
        val revision = LearningFiles.revision(this, lang)
        if (stamp != learnedStamp || revision != learnedRevision) {
            learnedStamp = stamp; learnedRevision = revision; e.loadLearned(readLearned())
        }
    }

    private fun saveLearned() {
        ui.removeCallbacks(saveLearning)
        if (!learningAllowed) return
        val e = engine ?: return
        reloadLearnedIfChanged()
        runCatching {
            val f = learnedFile()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(LearningData.encode(e.learningSnapshot()))
            if (tmp.renameTo(f)) learnedStamp = learningStamp(f) else tmp.delete()
        }
    }

    private companion object {
        /** The last character of every text face that is changed as soon as it is typed. */
        val EMOTICON_ENDS: Set<Char> = Layouts.emoticonsNow.keys.map { it.last() }.toSet()
        const val SEPARATORS = " .,!?;:"
        val SECRET_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        )
        val PRIVATE_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_FILTER,
        )
    }
}
