package ai.boldkeys

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
private const val NO_POINTER = -1

/**
 * The row above the keys: the best suggestions on either side and, in the middle, the trackpad. Dragging on the trackpad moves the text
 * cursor (sideways by letters, up and down by lines); holding a shift key while dragging selects, as on the real keyboard.
 */
class SuggestionBar(context: Context, private val feedback: Feedback, private val listener: Listener, private val shiftHeld: () -> Boolean) : View(context) {
    interface Listener {
        fun onPick(index: Int): Boolean
        fun onMove(dx: Int, dy: Int, select: Boolean)
        fun onTrackpadGesture(active: Boolean) {}
        fun onStaleSuggestionTap() {}
    }

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    private var th = KeyTheme(true)
    fun applyTheme(theme: KeyTheme) {
        if (th.colour == theme.colour) return
        th = theme
        invalidate()
    }

    internal var inlineAutofillVisible = false
        set(value) { field = value; accessibilityGeneration++; invalidate() }

    private var words: List<String> = emptyList()
    private var suggestionsStale = false

    fun setSuggestions(w: List<String>, renew: Boolean = false) {
        val next = w.take(2)
        if (!suggestionsStale && next == words && (!renew || next.isEmpty())) return
        suggestionsStale = false
        words = next
        accessibilityGeneration++
        invalidate()
    }

    private val face: Typeface = runCatching {
        Typeface.Builder(context.assets, "Nunito.ttf").setFontVariationSettings("'wght' 700").build()
    }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = face; color = 0xFFF4F6F8.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val pad = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(52f).toInt())
    }

    private fun padRect() = pad.apply {
        val s = dp(40f); val cx = width / 2f; val cy = height / 2f + dp(2.5f) // a touch below the middle, so the gap to the keys is not tighter than the one above
        set(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
    }

    private var dragPointer = NO_POINTER
    internal val trackpadActive get() = dragPointer != NO_POINTER
    internal fun ownsStripTouches() = trackpadActive || shiftHeld()
    private var tapPointer = NO_POINTER
    private var padTapAllowed = false
    private var selecting = false
    private var pressed = false
    private var lastX = 0f; private var lastY = 0f
    private var accX = 0f; private var accY = 0f
    private var downSlot = -1
    private var downGeneration = 0
    private var travel = 0f
    private var downAt = 0L

    private fun slotAt(x: Float, y: Float): Int {
        if (x < 0f || x >= width || y < 0f || y >= height) return -1
        val p = padRect()
        if (p.contains(x, y)) return -2
        return if (x < p.left) 0 else if (x > p.right && !inlineAutofillVisible) 1 else -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTouch()
                val slot = slotAt(e.x, e.y)
                downGeneration = accessibilityGeneration
                selecting = shiftHeld()
                if (slot == -2 || selecting) {
                    dragPointer = e.getPointerId(0)
                    padTapAllowed = !selecting && !suggestionsStale
                    lastX = e.x; lastY = e.y; accX = 0f; accY = 0f; travel = 0f; downAt = e.eventTime
                    pressed = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    listener.onTrackpadGesture(true)
                    feedback.buzz("ms3")
                    invalidate()
                } else if (!suggestionsStale) {
                    downSlot = slot
                    tapPointer = e.getPointerId(0)
                } else if (slot >= 0) {
                    listener.onStaleSuggestionTap()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Another finger is never a suggestion tap or a replacement for the drag owner.
                tapPointer = NO_POINTER
                padTapAllowed = false
            }
            MotionEvent.ACTION_MOVE -> if (trackpadActive) {
                val index = e.findPointerIndex(dragPointer)
                if (index < 0) resetTouch() else moveTrackpad(e.getX(index), e.getY(index))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val pointer = e.getPointerId(i)
                val x = e.getX(i)
                val y = e.getY(i)
                if (trackpadActive && pointer == dragPointer) {
                    moveTrackpad(x, y)
                    val pick = padTapAllowed && padRect().contains(x, y) && travel < dp(8f) && e.eventTime - downAt < 350
                    resetTouch()
                    if (pick && downGeneration == accessibilityGeneration) pickSuggestion(0)
                } else if (pointer == tapPointer) {
                    val slot = downSlot
                    resetTouch()
                    if (slot >= 0 && slotAt(x, y) == slot && downGeneration == accessibilityGeneration) pickSuggestion(slot)
                }
            }
            MotionEvent.ACTION_CANCEL -> resetTouch()
        }
        return true
    }

    private fun moveTrackpad(x: Float, y: Float) {
        // The owning finger keeps tracking anywhere in the IME; only DOWN tests the hit region.
        val mx = x - lastX
        val my = y - lastY
        accX += mx; accY += my
        travel += abs(mx) + abs(my)
        lastX = x; lastY = y
        // Once Shift starts a selection, lifting that thumb first must not collapse it.
        selecting = selecting || shiftHeld()
        if (selecting) padTapAllowed = false
        val stepX = dp(13f)
        val stepY = dp(26f)
        val horizontal = abs(accX) > abs(accY) * 1.4f
        val vertical = abs(accY) > abs(accX) * 1.4f
        val dx = if (vertical) 0 else (accX / stepX).toInt()
        val dy = if (horizontal) 0 else (accY / stepY).toInt()
        if (dx == 0 && dy == 0) return
        // Discard off-axis drift after a dominant step, so it cannot stall a long swipe.
        accX = if (vertical) 0f else accX - dx * stepX
        accY = if (horizontal) 0f else accY - dy * stepY
        feedback.buzz("ms3")
        moveCursor(dx, dy, selecting)
    }

    private fun moveCursor(dx: Int, dy: Int, select: Boolean) {
        if (!suggestionsStale) {
            suggestionsStale = true
            accessibilityGeneration++
            invalidate()
        }
        listener.onMove(dx, dy, select)
    }

    internal fun resetTouch(notify: Boolean = true) {
        tapPointer = NO_POINTER
        if (!trackpadActive) return
        dragPointer = NO_POINTER
        pressed = false
        parent?.requestDisallowInterceptTouchEvent(false)
        if (notify) listener.onTrackpadGesture(false)
        invalidate()
    }

    override fun onDetachedFromWindow() { resetTouch(); super.onDetachedFromWindow() }

    private fun pickSuggestion(index: Int): Boolean {
        if (suggestionsStale || ownsStripTouches() || index !in words.indices) return false
        if (!listener.onPick(index)) return false
        feedback.key()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(th.bg)
        val p = padRect()
        // the words
        val slotW = p.left - dp(8f)
        for (i in 0 until 2) {
            if (i == 1 && inlineAutofillVisible) continue
            val w = words.getOrNull(i) ?: continue
            text.typeface = if (i == 0) face else Typeface.create(face, Typeface.NORMAL)
            text.color = if (i == 0) th.barText else th.barText2
            text.textSize = dp(17f)
            while (text.measureText(w) > slotW - dp(16f) && text.textSize > dp(10f)) text.textSize -= dp(0.5f)
            val cx = if (i == 0) slotW / 2f + dp(2f) else p.right + (width - p.right) / 2f - dp(2f) + dp(4f)
            canvas.drawText(w, cx, height / 2f - (text.ascent() + text.descent()) / 2f, text)
        }
        // the trackpad: a silver square ring around a dark, slightly domed centre
        val r = RectF(p)
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, th.ringTop, th.ringBottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(r, dp(9f), dp(9f), fill)
        val inner = RectF(r).apply { inset(dp(3.2f), dp(3.2f)) }
        fill.shader = LinearGradient(0f, inner.top, 0f, inner.bottom, if (pressed) 0xFF0c0e10.toInt() else 0xFF1c2127.toInt(), 0xFF07080a.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(inner, dp(6.5f), dp(6.5f), fill)
        fill.shader = RadialGradient(inner.centerX() - inner.width() * 0.12f, inner.top + inner.height() * 0.3f, inner.width() * 0.7f, if (pressed) 0x14FFFFFF else 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(inner, dp(6.5f), dp(6.5f), fill)
        fill.shader = null
        line.strokeWidth = dp(1f); line.color = 0x99000000.toInt()
        canvas.drawRoundRect(inner, dp(6.5f), dp(6.5f), line)
        // faint dividers either side of the pad
        if (th.divider != 0) {
            line.strokeWidth = dp(1f); line.color = th.divider
            canvas.drawLine(p.left - dp(6f), dp(12f), p.left - dp(6f), height - dp(12f), line)
            canvas.drawLine(p.right + dp(6f), dp(12f), p.right + dp(6f), height - dp(12f), line)
        }
        accessibility.drawFocus(canvas)
    }

    private var accessibilityGeneration = 1
    private var accessibilityReady = false
    private val accessibility by lazy { AccessibleControls(this, ::accessibleSuggestions) }
    init { val helper = accessibility; helper.install(); accessibilityReady = true }
    override fun invalidate() { super.invalidate(); if (accessibilityReady) accessibility.refresh() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { accessibility.refresh() }
    override fun dispatchHoverEvent(event: MotionEvent) = accessibility.hover(event) || super.dispatchHoverEvent(event)
    override fun dispatchKeyEvent(event: KeyEvent) = accessibility.key(event) || super.dispatchKeyEvent(event)
    override fun onFocusChanged(gain: Boolean, direction: Int, previous: Rect?) { super.onFocusChanged(gain, direction, previous); if (accessibilityReady) accessibility.focus(gain, direction, previous) }
    override fun getAccessibilityClassName(): CharSequence = SuggestionBar::class.java.name

    private fun accessibleSuggestions(): List<AccessibleControl> {
        if (width <= 0 || height <= 0) return emptyList()
        val p = padRect(); val out = ArrayList<AccessibleControl>()
        words.forEachIndexed { i, word ->
            if (i == 1 && inlineAutofillVisible) return@forEachIndexed
            val r = if (i == 0) Rect(0, 0, p.left.toInt(), height) else Rect(p.right.toInt(), 0, width, height)
            out.add(AccessibleControl(1000 + accessibilityGeneration * 2 + i, r, "Suggestion ${i + 1}: $word", sensitive = true,
                actions = if (suggestionsStale) emptyMap() else mapOf(AccessibilityNodeInfo.ACTION_CLICK to "Use suggestion")) { pickSuggestion(i) })
        }
        val moves = mapOf(
            R.id.a11y_move_left to Triple(-1, 0, false), R.id.a11y_move_right to Triple(1, 0, false),
            R.id.a11y_move_up to Triple(0, -1, false), R.id.a11y_move_down to Triple(0, 1, false),
            R.id.a11y_select_left to Triple(-1, 0, true), R.id.a11y_select_right to Triple(1, 0, true),
            R.id.a11y_select_up to Triple(0, -1, true), R.id.a11y_select_down to Triple(0, 1, true),
        )
        val actions = mutableMapOf(
            R.id.a11y_move_left to "Previous character", R.id.a11y_move_right to "Next character", R.id.a11y_move_up to "Previous line", R.id.a11y_move_down to "Next line",
            R.id.a11y_select_left to "Select previous character", R.id.a11y_select_right to "Select next character", R.id.a11y_select_up to "Select previous line", R.id.a11y_select_down to "Select next line",
        )
        val bounds = Rect(); p.roundOut(bounds)
        out.add(AccessibleControl(1, bounds, "Trackpad", actions = actions) { action ->
            moves[action]?.let { (dx, dy, select) -> feedback.key(); moveCursor(dx, dy, select); true } ?: false
        })
        return out
    }

}
