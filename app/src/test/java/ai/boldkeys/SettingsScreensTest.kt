package ai.boldkeys

import android.content.Context
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/** Real navigation and persisted settings; no permission requests or model transfers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class SettingsScreensTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var activity: ActivityController<ComponentActivity>

    @Before fun setup() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().getSharedPreferences("bk", Context.MODE_PRIVATE).edit().clear().commit()
        activity.get().setContent { MaterialTheme { SettingsApp() } }
        compose.waitForIdle()
    }

    private fun open(title: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
        compose.onNodeWithText(title).performScrollTo().performClick()
    }

    @Test fun typingNavigationPersistsLayoutAndKeepsHelpIndependent() {
        open("Typing")
        compose.onNodeWithText("QWERTZ").performScrollTo().performClick()
        assertEquals("qwertz", Prefs.layout(activity.get()))
        compose.onNodeWithContentDescription("Layout and accents: show full instructions")
            .performScrollTo().performClick()
        compose.onNode(hasText("Z and Y swap places", substring = true))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Language behavior: show full instructions")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithContentDescription("Layout and accents: hide full instructions")
            .performScrollTo().performClick()
        compose.onAllNodes(hasText("Z and Y swap places", substring = true)).assertCountEquals(0)
    }

    @Test fun appearanceOffersEveryColourAndPreservesIndependentBacklightChoice() {
        Prefs.put(activity.get(), "backlight", "on")
        Prefs.put(activity.get(), "backlightColor", "amber")
        open("Appearance")
        for ((id, label) in KeyColour.choices) {
            compose.onNodeWithText(label).performScrollTo().performClick()
            compose.onNodeWithText(label).assertIsSelected()
            assertEquals(id, Prefs.theme(activity.get()))
            assertEquals("on", Prefs.backlightMode(activity.get()))
            assertEquals("amber", Prefs.backlightColor(activity.get()))
        }
        compose.onNodeWithText("White & Gold").performScrollTo().performClick()
        assertEquals(false, Prefs.isDark(activity.get()))
        compose.onNode(hasText("Choose a dark colour", substring = true))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Red").performScrollTo().performClick()
        compose.onNodeWithText("Glows all the time.").performScrollTo().assertIsDisplayed()
        compose.onAllNodes(hasText("Choose a dark colour", substring = true))
            .assertCountEquals(0)
    }

    @Test fun oceanDriveOnlyOffersNeonAndRestoresEachPaletteSelection() {
        val context = activity.get()
        Prefs.put(context, "backlightColor", "amber")
        open("Appearance")
        val oceanDrive = compose.onNodeWithText("Ocean Drive")
        oceanDrive.performScrollTo().performClick()
        compose.onNodeWithContentDescription("amber backlight color").assertDoesNotExist()
        val violet = compose.onNodeWithContentDescription("Neon violet backlight color")
        violet.performScrollTo().performClick()
        assertEquals("Neon violet", Prefs.backlightColor(context, KeyColour.OCEAN_DRIVE))
        compose.onNodeWithText("Black").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Neon aqua backlight color").assertDoesNotExist()
        compose.onNodeWithContentDescription("amber backlight color").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        oceanDrive.performScrollTo().performClick()
        violet.performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
    }

    @Test fun christmasUsesWhiteWithoutOverwritingTheOtherPalettes() {
        val context = activity.get()
        Prefs.setBacklightColor(context, KeyColour.BLACK, "amber")
        Prefs.setBacklightColor(context, KeyColour.OCEAN_DRIVE, "Neon violet")
        open("Appearance")
        compose.onNodeWithText("Christmas").performScrollTo().performClick()
        compose.onNodeWithText("Christmas").assertIsSelected()
        assertEquals(KeyColour.CHRISTMAS.id, Prefs.theme(context))
        val white = compose.onNodeWithContentDescription("white backlight color")
        white.performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"))
        white.performClick()
        compose.onNodeWithContentDescription("amber backlight color").assertDoesNotExist()
        compose.onNodeWithContentDescription("Neon violet backlight color").assertDoesNotExist()
        assertEquals("amber", Prefs.backlightColor(context, KeyColour.BLACK))
        assertEquals("Neon violet", Prefs.backlightColor(context, KeyColour.OCEAN_DRIVE))
    }

    @Test fun appearanceOffersAnEditorAsSoonAsThisBuildIsSelected() {
        val context = activity.get()
        val resolver = context.contentResolver
        Settings.Secure.putString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD, "other.keyboard/.Service")
        open("Appearance")
        compose.onNodeWithText("Enable keyboard").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Type here").assertDoesNotExist()

        Settings.Secure.putString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD, "${context.packageName}/ai.boldkeys.BoldKeysService")
        compose.onNodeWithText("Type here").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Enable keyboard").assertDoesNotExist()
    }

    @Test fun selectingAnotherThemeKeepsTheAppearanceEditorFocused() {
        val context = activity.get()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, "${context.packageName}/ai.boldkeys.BoldKeysService")
        open("Appearance")
        val editor = compose.onNode(hasSetTextAction())
        editor.performScrollTo().performClick().performTextInput("draft")
        editor.assertIsFocused()
        compose.onNodeWithText("Ocean Drive").performScrollTo().performClick()
        editor.assertIsFocused().assertTextEquals("draft", includeEditableText = true)
        assertEquals("ocean_drive", Prefs.theme(context))
    }

    @Test fun aboutDisclosesNetworkExceptionBeforePrivacyHelpIsExpanded() {
        open("About")
        compose.onNode(hasText("Optional downloads contact Hugging Face", substring = true))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Privacy details: show full instructions")
            .assertTextEquals("Privacy details")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onAllNodes(hasText("Model downloads contact Hugging Face over HTTPS only when you tap Download", substring = true))
            .assertCountEquals(0)
        compose.onNodeWithContentDescription("Privacy details: show full instructions")
            .performScrollTo().performClick()
        compose.onNode(hasText("Model downloads contact Hugging Face over HTTPS only when you tap Download", substring = true))
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun experimentalKeepsAudioAndDownloadWarningsVisibleWithoutExpandingHelp() {
        open("Experimental")
        compose.onNode(hasText("There is no online recognition fallback", substring = true))
            .performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Only the model download contacts Hugging Face", substring = true))
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Voice controls: show full instructions")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertEquals(false, Prefs.voiceTyping(activity.get()))
    }

    @Test fun modelDownloadGuidanceAppearsBeforeTheFirstModel() {
        val note = "This may take a few minutes. Keep this screen open until it finishes."
        val sections = listOf(
            Triple("Context model", "Models", "Gemma 3 270M (compact)"),
            Triple("Experimental", "Voice model", "Optional 32.2 MB multilingual Whisper Tiny Q5 model."),
        )
        for ((screen, heading, firstModel) in sections) {
            open(screen)
            val notes = compose.onAllNodesWithText(note)
            notes.assertCountEquals(if (screen == "Experimental") 2 else 1)
            val guidance = notes[0].performScrollTo().assertIsDisplayed()
            val title = compose.onNodeWithText(heading).fetchSemanticsNode()
            val model = compose.onNodeWithText(firstModel, substring = true).fetchSemanticsNode()
            val message = guidance.fetchSemanticsNode()
            assertTrue(title.positionInRoot.y < message.positionInRoot.y)
            assertTrue(message.positionInRoot.y < model.positionInRoot.y)
            compose.onNodeWithContentDescription("Back").performClick()
        }
    }

    @Test fun parakeetGuidanceAppearsBeforeItsDownloadButton() {
        open("Experimental")
        val note = "This may take a few minutes. Keep this screen open until it finishes."
        val guidance = compose.onAllNodesWithText(note)[1].performScrollTo().assertIsDisplayed()
        val title = compose.onNodeWithText("Parakeet for English").fetchSemanticsNode()
        val button = compose.onNodeWithText("Download Parakeet").fetchSemanticsNode()
        val message = guidance.fetchSemanticsNode()
        assertTrue(title.positionInRoot.y < message.positionInRoot.y)
        assertTrue(message.positionInRoot.y < button.positionInRoot.y)
    }

    @Test fun voiceDownloadProgressExposesKnownAndUnknownTotals() {
        val transfer = androidx.compose.runtime.mutableStateOf<Transfer>(Transfer.Downloading(10_000_000, 20_000_000))
        activity.get().setContent { MaterialTheme { VoiceDownloadProgress(transfer.value, "Checking the download…") } }
        compose.onNodeWithText("10 MB of 20 MB").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(.5f, 0f..1f)))
            .assertIsDisplayed()
        compose.runOnIdle { transfer.value = Transfer.Downloading(10_000_000, -1) }
        compose.onNodeWithText("10 MB downloaded").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
            .assertIsDisplayed()
        compose.runOnIdle { transfer.value = Transfer.Verifying }
        compose.onNodeWithText("Checking the download…").assertIsDisplayed()
    }
}
