package ai.boldkeys

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.android.controller.ActivityController
import java.time.Duration

/** Exercises real key/picker hit targets and delayed touch handling, without a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], qualifiers = "mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class KeyboardViewTest {
    private lateinit var activity: Activity
    private lateinit var activityController: ActivityController<Activity>
    private lateinit var keyboard: KeyboardView
    private val typed = mutableListOf<String>()
    private val shortcuts = mutableListOf<Char>()
    private var callGuard: DirectCallGuard? = null
    private var calls = 0
    private var deletes = 0
    private var voiceStarts = 0
    private var voiceStops = 0
    private var voiceCancels = 0

    @Before fun setUp() {
        activityController = Robolectric.buildActivity(Activity::class.java).setup()
        activity = activityController.get()
        activity.getSharedPreferences("bk", 0).edit().clear().putString("pattern", "off").apply()
        keyboard = KeyboardView(activity, Feedback(activity), object : KeyboardView.Listener {
            override fun onVoiceStart(): Boolean { voiceStarts++; return true }
            override fun onVoiceStop() { voiceStops++ }
            override fun onVoiceCancel() { voiceCancels++ }
            override fun onText(text: String) { typed += text }
            override fun onDelete() { deletes++ }
            override fun onEnter() {}
            override fun onShortcutGestureStart() { callGuard?.beginGesture() }
            override fun onShortcut(letter: Char): Boolean { shortcuts += letter; if (callGuard?.acquire() == true) calls++; return true }
        })
        activity.setContentView(keyboard)
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        keyboard.layout(0, 0, 400, keyboard.measuredHeight)
        advance(1000)
    }

    @After fun tearDown() { activityController.pause().stop().destroy() }

    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun key(row: Int, column: Int): RectF {
        val cells = field(keyboard, "cells") as List<*>
        val cell = (cells[row] as List<*>)[column]!!
        return field(cell, "rect") as RectF
    }
    private fun pickerRect(name: String): RectF {
        val geo = KeyboardView::class.java.getDeclaredMethod("pickGeo").apply { isAccessible = true }.invoke(keyboard)!!
        return field(geo, name) as RectF
    }
    private fun event(action: Int, rect: RectF) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, rect.centerX(), rect.centerY(), 0).let {
            keyboard.onTouchEvent(it); it.recycle()
        }
    }
    private fun tap(rect: RectF) { event(MotionEvent.ACTION_DOWN, rect); event(MotionEvent.ACTION_UP, rect) }
    private fun multi(action: Int, first: RectF, second: RectF) {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0 }, MotionEvent.PointerProperties().apply { id = 1 })
        val coords = arrayOf(first, second).map { r -> MotionEvent.PointerCoords().apply { x = r.centerX(); y = r.centerY(); pressure = 1f; size = 1f } }.toTypedArray()
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0).let { keyboard.onTouchEvent(it); it.recycle() }
    }
    private val shift get() = key(3, 0)
    private val speed get() = key(3, 4)
    private val q get() = key(0, 0)

    @Test fun shortShiftStillCapitalizesOnlyOneLetter() {
        tap(shift)
        assertEquals(KeyboardView.Shift.ONCE, keyboard.shift)
        tap(q); tap(q)
        assertEquals(listOf("Q", "q"), typed)
    }

    @Test fun doubleTapStillLocksAndTapUnlocks() {
        tap(shift); advance(100); tap(shift)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        tap(q); tap(q)
        assertEquals(listOf("Q", "Q"), typed)
        tap(shift)
        assertEquals(KeyboardView.Shift.OFF, keyboard.shift)
    }

    @Test fun holdLocksAtThresholdAndSurvivesTypingAndAutoCapsRefresh() {
        event(MotionEvent.ACTION_DOWN, shift)
        advance(449)
        assertEquals(KeyboardView.Shift.ONCE, keyboard.shift)
        advance(1)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_UP, shift)
        keyboard.setAutoShift(false)
        tap(q); tap(q)
        assertEquals(listOf("Q", "Q"), typed)
        tap(shift); tap(q)
        assertEquals("q", typed.last())
    }

    @Test fun holdAlsoLocksWhenAutomaticCapitalWasAlreadyOn() {
        keyboard.setAutoShift(true)
        event(MotionEvent.ACTION_DOWN, shift)
        advance(450)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_UP, shift)
    }

    @Test fun holdingALockedShiftUnlocksWithoutRelocking() {
        tap(shift); tap(shift)
        event(MotionEvent.ACTION_DOWN, shift)
        advance(1000)
        assertEquals(KeyboardView.Shift.OFF, keyboard.shift)
        event(MotionEvent.ACTION_UP, shift)
    }

    @Test fun releasedCancelledMovedOrDetachedHoldCannotLockLater() {
        event(MotionEvent.ACTION_DOWN, shift); event(MotionEvent.ACTION_UP, shift)
        advance(500)
        assertNotEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_DOWN, shift); event(MotionEvent.ACTION_CANCEL, shift)
        advance(500)
        assertNotEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_DOWN, shift); event(MotionEvent.ACTION_MOVE, q)
        advance(500)
        assertNotEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_UP, q)
        event(MotionEvent.ACTION_DOWN, shift)
        activity.setContentView(View(activity))
        advance(500)
        assertNotEquals(KeyboardView.Shift.CAPS, keyboard.shift)
    }

    @Test fun usingHeldShiftToTypeDoesNotLockIt() {
        event(MotionEvent.ACTION_DOWN, shift)
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), shift, q)
        multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), shift, q)
        advance(500)
        event(MotionEvent.ACTION_UP, shift)
        assertEquals(listOf("Q"), typed)
        assertEquals(KeyboardView.Shift.OFF, keyboard.shift)
    }

    @Test fun selectionAndNewFieldCancelThePendingHold() {
        event(MotionEvent.ACTION_DOWN, shift)
        keyboard.cancelShiftHold() // the service calls this when Shift+trackpad selects text
        advance(500)
        assertNotEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_UP, shift)
        event(MotionEvent.ACTION_DOWN, shift)
        keyboard.resetPicker() // onStartInputView for a new field
        advance(500)
        assertNotEquals(KeyboardView.Shift.CAPS, keyboard.shift)
    }

    @Test fun selectionAfterThresholdUndoesOnlyTheCurrentHoldLock() {
        event(MotionEvent.ACTION_DOWN, shift)
        advance(500)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        keyboard.cancelShiftHold()
        event(MotionEvent.ACTION_UP, shift)
        assertEquals(KeyboardView.Shift.ONCE, keyboard.shift)
        advance(500)
        event(MotionEvent.ACTION_DOWN, shift); advance(500); event(MotionEvent.ACTION_UP, shift)
        keyboard.cancelShiftHold() // an already completed hold is not a pending selection gesture
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
    }

    @Test fun rightShiftHoldLocksWithoutTogglingOnReleaseWhenEmojiIsDisabled() {
        activity.getSharedPreferences("bk", 0).edit().putBoolean("emojiPages", false).apply()
        keyboard.applySettings()
        event(MotionEvent.ACTION_DOWN, speed)
        advance(450)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        event(MotionEvent.ACTION_UP, speed)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        tap(speed)
        assertEquals(KeyboardView.Shift.OFF, keyboard.shift)
        tap(speed); tap(q)
        assertEquals(listOf("Q"), typed)
    }

    @Test fun speedShortcutDoesNotActivateCapsOrEmojiPicker() {
        event(MotionEvent.ACTION_DOWN, speed)
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
        multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
        advance(500)
        event(MotionEvent.ACTION_UP, speed)
        assertEquals(listOf('Q'), shortcuts)
        assertEquals(KeyboardView.Shift.OFF, keyboard.shift)
        assertFalse(keyboard.pickerOpen())
    }

    @Test fun directCallGuardScopesAllLetterTapsInOneSpeedHold() {
        callGuard = DirectCallGuard()
        event(MotionEvent.ACTION_DOWN, speed)
        repeat(2) {
            multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
            multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
            advance(4000)
        }
        assertEquals(1, calls)
        event(MotionEvent.ACTION_UP, speed)
        event(MotionEvent.ACTION_DOWN, speed)
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
        multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
        event(MotionEvent.ACTION_UP, speed)
        assertEquals(2, calls)
        assertTrue(typed.isEmpty())
        assertFalse(keyboard.pickerOpen())
    }

    @Test fun rightShiftShortcutAfterThresholdDoesNotLeaveCapsLocked() {
        activity.getSharedPreferences("bk", 0).edit().putBoolean("emojiPages", false).apply()
        keyboard.applySettings()
        event(MotionEvent.ACTION_DOWN, speed)
        advance(500)
        assertEquals(KeyboardView.Shift.CAPS, keyboard.shift)
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
        multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), speed, q)
        event(MotionEvent.ACTION_UP, speed)
        assertEquals(listOf('Q'), shortcuts)
        assertEquals(KeyboardView.Shift.OFF, keyboard.shift)
        assertFalse(keyboard.pickerOpen())
    }

    @Test fun symbolsCloseIsLeftMoreIsRightAndPagesWrap() {
        repeat(2) {
            tap(key(3, 3))
            assertTrue(keyboard.pickerOpen())
            val close = pickerRect("close"); val more = pickerRect("more")
            assertTrue(close.right < more.left)
            tap(more); advance(1000)
            assertTrue(keyboard.pickerOpen())
            assertTrue((field(keyboard, "pickScroll") as Float) > 0f)
            tap(more); advance(1000)
            tap(more); advance(1000)
            assertEquals(0f, field(keyboard, "pickScroll") as Float, 0.1f)
            tap(close)
            assertFalse(keyboard.pickerOpen())
        }
        tap(q)
        assertEquals(listOf("q"), typed)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun incognitoEmojiSelectionTypesWithoutUpdatingHistory() {
        keyboard.personalizedLearningAllowed = false
        tap(speed)
        val geo = KeyboardView::class.java.getDeclaredMethod("pickGeo").apply { isAccessible = true }.invoke(keyboard)!!
        val grid = field(geo, "grid") as RectF
        val cell = RectF(grid.left, grid.top, grid.left + (field(geo, "cw") as Float), grid.top + (field(geo, "ch") as Float))
        tap(cell)
        assertTrue(typed.isNotEmpty())
        assertEquals("", Prefs.string(activity, "emojiRecent", ""))
        keyboard.personalizedLearningAllowed = true
        tap(cell)
        assertTrue(Prefs.string(activity, "emojiRecent", "").isNotEmpty())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun incognitoToneChoiceTypesWithoutRememberingToneOrHistory() {
        keyboard.personalizedLearningAllowed = false
        tap(speed)
        val bases = field(keyboard, "pickBases") as List<*>
        val index = bases.indexOfFirst { it is Emoji.Item && it.tones.isNotEmpty() }
        assertTrue("Native emoji font should have a tone-capable item", index >= 0)
        val item = bases[index] as Emoji.Item
        val cellField = KeyboardView::class.java.getDeclaredField("pCell").apply { isAccessible = true }
        val toneField = KeyboardView::class.java.getDeclaredField("toneIndex").apply { isAccessible = true }
        val choose = KeyboardView::class.java.getDeclaredMethod("chooseTone").apply { isAccessible = true }
        cellField.setInt(keyboard, index); toneField.setInt(keyboard, 1); choose.invoke(keyboard)
        assertEquals(item.tones[0], typed.last())
        assertEquals("", Prefs.string(activity, "emojiTones", ""))
        assertEquals("", Prefs.string(activity, "emojiRecent", ""))
        keyboard.personalizedLearningAllowed = true
        cellField.setInt(keyboard, index); toneField.setInt(keyboard, 2); choose.invoke(keyboard)
        assertTrue(Prefs.string(activity, "emojiTones", "").contains(item.plain + "=2"))
        assertTrue(Prefs.string(activity, "emojiRecent", "").isNotEmpty())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Emoji.load filters with Paint.hasGlyph; legacy shadows have no emoji font.
    fun emojiCloseMoreAndDeleteHaveIndependentHitTargets() {
        tap(speed)
        assertTrue(keyboard.pickerOpen())
        assertTrue("Native font should provide multiple emoji groups", (field(keyboard, "pickSections") as List<*>).size > 1)
        val close = pickerRect("close"); val more = pickerRect("more"); val del = pickerRect("del")
        assertTrue(close.right < del.left)
        assertTrue(del.right < more.left)
        tap(more); advance(1000)
        assertTrue(keyboard.pickerOpen())
        assertTrue((field(keyboard, "pickScroll") as Float) > 0f)
        tap(del)
        assertEquals(1, deletes)
        assertTrue(keyboard.pickerOpen())
        tap(close)
        assertFalse(keyboard.pickerOpen())
        tap(speed); tap(pickerRect("close"))
        assertFalse(keyboard.pickerOpen())
    }

    @Test fun voiceOffRetainsFingerDownSpace() {
        event(MotionEvent.ACTION_DOWN, key(3, 2))
        assertEquals(listOf(" "), typed)
        advance(600)
        event(MotionEvent.ACTION_UP, key(3, 2))
        assertEquals(0, voiceStarts)
    }

    @Test fun voiceEnabledQuickTapStillTypesExactlyOneSpace() {
        keyboard.voiceEnabled = true
        event(MotionEvent.ACTION_DOWN, key(3, 2)); advance(100)
        assertTrue(typed.isEmpty())
        event(MotionEvent.ACTION_UP, key(3, 2)); advance(600)
        assertEquals(listOf(" "), typed)
        assertEquals(0, voiceStarts)
    }

    @Test fun voiceHoldStartsOnceAndReleaseStopsWithoutSpace() {
        keyboard.voiceEnabled = true
        event(MotionEvent.ACTION_DOWN, key(3, 2)); advance(1000)
        assertEquals(1, voiceStarts)
        event(MotionEvent.ACTION_UP, key(3, 2))
        assertEquals(1, voiceStops)
        assertTrue(typed.isEmpty())
    }

    @Test fun anotherFingerFlushesSpaceBeforeTheLetter() {
        keyboard.voiceEnabled = true
        val space = key(3, 2)
        event(MotionEvent.ACTION_DOWN, space)
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), space, q)
        assertEquals(listOf(" ", "q"), typed)
        advance(600)
        assertEquals(0, voiceStarts)
        event(MotionEvent.ACTION_CANCEL, space)
    }

    @Test fun canceledSpaceNeverTypesOrStartsVoiceLater() {
        keyboard.voiceEnabled = true
        event(MotionEvent.ACTION_DOWN, key(3, 2)); advance(100)
        event(MotionEvent.ACTION_CANCEL, key(3, 2)); advance(600)
        assertTrue(typed.isEmpty()); assertEquals(0, voiceStarts)
    }

    @Test fun cancelAndEditorResetDisarmHeldSpace() {
        keyboard.voiceEnabled = true
        event(MotionEvent.ACTION_DOWN, key(3, 2)); advance(600)
        event(MotionEvent.ACTION_CANCEL, key(3, 2))
        assertEquals(1, voiceCancels)
        event(MotionEvent.ACTION_DOWN, key(3, 2))
        keyboard.resetVoiceGesture(); advance(600)
        event(MotionEvent.ACTION_UP, key(3, 2))
        assertEquals(1, voiceStarts); assertTrue(typed.isEmpty())
    }

    @Test fun slidingOffHeldSpaceDiscardsVoiceWithoutTypingOrStoppingIt() {
        keyboard.voiceEnabled = true
        val space = key(3, 2)
        event(MotionEvent.ACTION_DOWN, space); advance(600)
        event(MotionEvent.ACTION_MOVE, q); event(MotionEvent.ACTION_UP, q)
        assertEquals(1, voiceStarts); assertEquals(1, voiceCancels); assertEquals(0, voiceStops)
        assertTrue(typed.isEmpty())
    }
    @Test fun touchCancellationAlsoDiscardsPendingTranscription() {
        keyboard.voiceState = KeyboardView.VoiceState.TRANSCRIBING
        event(MotionEvent.ACTION_CANCEL, key(3, 2))
        assertEquals(1, voiceCancels); assertTrue(typed.isEmpty())
        keyboard.voiceState = KeyboardView.VoiceState.IDLE
    }
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun changingBacklightReusesRenderedKeyFaces() {
        Prefs.put(activity, "backlight", "on")
        keyboard.applySettings()
        val bitmap = Bitmap.createBitmap(keyboard.width, keyboard.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        keyboard.draw(canvas)
        val faces = field(keyboard, "faces") as Map<*, *>
        val original = faces.toMap()
        val lighting = field(keyboard, "lighting") as Map<*, *>
        val originalLighting = lighting.toMap()
        assertTrue(original.isNotEmpty())

        Prefs.put(activity, "backlightLevel", 0.9f)
        keyboard.applySettings()
        keyboard.draw(canvas)
        assertEquals(original.keys, faces.keys)
        for ((key, face) in original) assertSame(face, faces[key])

        Prefs.put(activity, "theme", KeyColour.OCEAN_DRIVE.id)
        keyboard.applySettings()
        assertTrue(faces.isEmpty())
        keyboard.draw(canvas)
        assertTrue(faces.isNotEmpty())
        assertEquals(originalLighting.keys, lighting.keys)
        for ((key, samples) in originalLighting) assertSame(samples, lighting[key])
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun openEmojiPickerRestylesItsButtonsWhenTheThemeChanges() {
        Prefs.put(activity, Prefs.THEME, KeyColour.OCEAN_DRIVE.id)
        keyboard.applySettings()
        tap(speed)
        assertTrue(keyboard.pickerOpen())
        val bitmap = Bitmap.createBitmap(keyboard.width, keyboard.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        keyboard.draw(canvas)

        Prefs.put(activity, Prefs.THEME, KeyColour.WHITE.id)
        keyboard.applySettings()
        val close = pickerRect("close")
        repeat(2) {
            bitmap.eraseColor(Color.TRANSPARENT)
            keyboard.draw(canvas)
            val hasDarkLabel = (-18..18).any { dx ->
                (-7..7).any { dy ->
                    Color.red(bitmap.getPixel(close.centerX().toInt() + dx, close.centerY().toInt() + dy)) < 45
                }
            }
            assertTrue("The White picker’s Close label must use the current theme’s dark ink", hasDarkLabel)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun oceanDriveUsesNeonBacklightAndCoralVoiceOutlineEvenWithBacklightOff() {
        Prefs.put(activity, "theme", KeyColour.OCEAN_DRIVE.id)
        Prefs.put(activity, "backlightColor", "amber")
        Prefs.put(activity, "oceanDriveBacklightColor", "amber")
        Prefs.put(activity, "backlight", "off")
        keyboard.applySettings()
        val palette = Prefs.backlightColors(KeyColour.OCEAN_DRIVE)
        assertEquals(palette.getValue("Neon aqua"), field(keyboard, "glowRgb"))
        Prefs.setBacklightColor(activity, KeyColour.OCEAN_DRIVE, "Neon violet")
        keyboard.applySettings()
        assertEquals(palette.getValue("Neon violet"), field(keyboard, "glowRgb"))
        assertEquals("amber", Prefs.backlightColor(activity))

        val space = key(3, 2)
        fun renderedOutline(): Int {
            val bitmap = Bitmap.createBitmap(keyboard.width, keyboard.height, Bitmap.Config.ARGB_8888)
            keyboard.draw(Canvas(bitmap))
            return bitmap.getPixel((space.left - 2).toInt(), space.centerY().toInt())
        }
        val idle = renderedOutline()
        keyboard.voiceState = KeyboardView.VoiceState.RECORDING
        val recording = renderedOutline()
        assertTrue("The spacebar should glow even with regular backlighting off", Color.red(recording) > Color.red(idle) + 60)
        assertTrue("The voice outline should be coral", Color.red(recording) > Color.green(recording) + 40)
        assertTrue("The voice outline should be coral", Color.green(recording) > Color.blue(recording) + 15)
    }

    @Test fun christmasWhiteBacklightStillHonoursOffOnAndAuto() {
        Prefs.put(activity, Prefs.THEME, KeyColour.CHRISTMAS.id)
        Prefs.put(activity, Prefs.BACKLIGHT_LEVEL, 0.8f)
        Prefs.setBacklightColor(activity, KeyColour.BLACK, "amber")
        val ambient = keyboard.javaClass.getDeclaredField("ambient").apply { isAccessible = true }
        val modes = listOf(Triple("off", 1f, 0f), Triple("on", 0f, 0.8f),
            Triple("auto", 0f, 0f), Triple("auto", 0.5f, 0.4f))
        for ((mode, roomDarkness, glow) in modes) {
            Prefs.put(activity, Prefs.BACKLIGHT_MODE, mode)
            ambient.setFloat(keyboard, roomDarkness)
            keyboard.applySettings()
            assertEquals(Prefs.backlightColors(KeyColour.CHRISTMAS).getValue("white"), field(keyboard, "glowRgb"))
            assertEquals(mode, glow, field(keyboard, "glow") as Float, 0.001f)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun transcriptionBacklightPulsesSlowlyWithoutChangingKeyboardSize() {
        val scale = android.animation.ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType).apply { isAccessible = true }
        scale.invoke(null, 1f)
        val before = keyboard.measuredHeight
        keyboard.voiceState = KeyboardView.VoiceState.RECORDING
        assertEquals(1f, keyboard.voiceBacklightLevelAt(SystemClock.uptimeMillis()), 0.001f)
        keyboard.voiceState = KeyboardView.VoiceState.TRANSCRIBING
        val start = SystemClock.uptimeMillis()
        assertEquals(1f, keyboard.voiceBacklightLevelAt(start), 0.001f)
        fun renderedGreen(): Int {
            val bitmap = android.graphics.Bitmap.createBitmap(keyboard.width, keyboard.height, android.graphics.Bitmap.Config.ARGB_8888)
            keyboard.draw(android.graphics.Canvas(bitmap))
            val rc = key(3, 2)
            return android.graphics.Color.green(bitmap.getPixel((rc.left - 2).toInt(), rc.centerY().toInt()))
        }
        val bright = renderedGreen()
        advance(800)
        assertTrue("The actual spacebar outline must visibly dim", bright > renderedGreen() + 50)
        assertEquals(0.1f, keyboard.voiceBacklightLevelAt(start + 800), 0.001f)
        assertEquals(1f, keyboard.voiceBacklightLevelAt(start + 1600), 0.001f)
        assertEquals(before, keyboard.measuredHeight)
        scale.invoke(null, 0f)
        assertEquals(0.55f, keyboard.voiceBacklightLevelAt(start + 800), 0.001f)
        keyboard.voiceState = KeyboardView.VoiceState.IDLE
        assertEquals(0f, keyboard.voiceBacklightLevelAt(start), 0.001f)
        scale.invoke(null, 1f)
    }
}
