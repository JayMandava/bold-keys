@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package ai.boldkeys

import android.content.ActivityNotFoundException
import android.widget.LinearLayout
import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val APPEARANCE_TEST_IME_OPTION = "ai.boldkeys.appearance_test"

class SetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BoldTheme { SettingsApp() } }
    }
}

private fun imeState(context: Context): Pair<Boolean, Boolean> {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    val enabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith(context.packageName + "/") == true
    return enabled to current
}

@Composable
private fun rememberImeState(): Pair<Boolean, Boolean> {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var state by remember(context) { mutableStateOf(imeState(context)) }
    DisposableEffect(context, owner) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { state = imeState(context) }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state = imeState(context)
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, observer)
        owner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            resolver.unregisterContentObserver(observer)
            owner.lifecycle.removeObserver(lifecycleObserver)
        }
    }
    return state
}

// ---- the personal dictionary lives in one small file the keyboard reads: word, a tab, how many times it was typed

private fun dictFile(c: Context) = File(c.filesDir, Lang.learnedName(Prefs.language(c))) // each language keeps its own list

private fun dictionaryData(c: Context): Map<String, Int> = runCatching {
    dictFile(c).takeIf { it.isFile && it.length() <= LearningData.MAX_FILE_BYTES }?.readText()?.let(LearningData::parse).orEmpty()
}.getOrDefault(emptyMap())

private fun readDictionary(c: Context): List<String> = dictionaryData(c).filter { (w, n) -> ' ' !in w && n >= SpellEngine.LEARN_AFTER }.keys.sorted()

private fun writeDictionary(c: Context, edit: (MutableMap<String, Int>) -> Unit) {
    val map = dictionaryData(c).toMutableMap()
    edit(map)
    val f = dictFile(c)
    val tmp = File(f.parentFile, f.name + ".tmp")
    tmp.writeText(LearningData.encode(map))
    check(tmp.renameTo(f)) { "Could not save the personal dictionary" }
    LearningFiles.edited(c, Prefs.language(c))
}

private enum class Screen(val title: String) {
    EXPERIMENTAL("Experimental"), HOME("Bold Keys"), TYPING("Typing"), LOOK("Appearance"), FEEL("Key feel"), SYMBOLS("Symbols & emoji"), DICTIONARY("Personal dictionary"), SHORTCUTS("Speed key"), CONTEXT("Context model"), ABOUT("About"), LICENSES("Licenses & credits"),
}

@Composable
internal fun SettingsApp() {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.HOME.name) }
    val current = Screen.valueOf(screen)
    BackHandler(enabled = current != Screen.HOME) { screen = Screen.HOME.name }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(current.title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (current != Screen.HOME) IconButton(onClick = { screen = Screen.HOME.name }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (current) {
                Screen.HOME -> homeItems(context) { screen = it.name }
                Screen.TYPING -> typingItems(context)
                Screen.LOOK -> lookItems(context)
                Screen.FEEL -> feelItems(context)
                Screen.SYMBOLS -> symbolItems(context)
                Screen.DICTIONARY -> dictionaryItems(context)
                Screen.SHORTCUTS -> item(key = "shortcuts") { ShortcutsContent(context) }
                Screen.EXPERIMENTAL -> item(key = "voice") { VoiceSettings(context) }
                Screen.CONTEXT -> contextItems(context)
                Screen.ABOUT -> aboutItems(context) { screen = Screen.LICENSES.name }
                Screen.LICENSES -> licenseItems(context)
            }
        }
    }
}

// ---------------------------------------------------------------- home

private fun androidx.compose.foundation.lazy.LazyListScope.homeItems(context: Context, open: (Screen) -> Unit) {
    item(key = "status") { StatusCards() }
    item(key = "try") { TryCard() }
    item(key = "sections") {
        Card(shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(vertical = 6.dp)) {
                NavRow("Typing", "Autocorrect, suggestions and capitals") { open(Screen.TYPING) }
                NavRow("Appearance", "Key colours, size and backlight") { open(Screen.LOOK) }
                NavRow("Key feel", "How hard each key press buzzes") { open(Screen.FEEL) }
                NavRow("Symbols & emoji", "The emoji key, skin tone, and the sym key") { open(Screen.SYMBOLS) }
                NavRow("Personal dictionary", "${readDictionary(context).size} words you have taught it") { open(Screen.DICTIONARY) }
                NavRow("Speed key", "${Shortcuts.all(context).size} letters assigned") { open(Screen.SHORTCUTS) }
                NavRow("Context model", if (Prefs.contextModel(context)) "On: sentence-aware corrections" else "Off: optional local download") { open(Screen.CONTEXT) }
                NavRow("Experimental", "Optional on-device voice typing") { open(Screen.EXPERIMENTAL) }
                NavRow("About", "Privacy and credits") { open(Screen.ABOUT) }
            }
        }
    }
}

@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(title) },
            trailingContent = { Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        )
        Note(subtitle)
    }
}

@Composable
private fun StatusCards() {
    val context = LocalContext.current
    val (enabled, current) = rememberImeState()
    val ready = enabled && current
    val bg by animateColorAsState(if (ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer, label = "hero")
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), colors = CardDefaults.cardColors(containerColor = bg)) {
            Column(Modifier.padding(vertical = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie9Sided.toShape()), contentAlignment = Alignment.Center) {
                    Text(if (ready) "✓" else "⌨", fontSize = 26.sp, color = MaterialTheme.colorScheme.onPrimary)
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(if (ready) "All set" else "Almost there", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
            }
            Note(when { ready -> "This is your keyboard now. Open any text box and type."; !enabled -> "Turn the keyboard on, then switch to it."; else -> "Switch to it to start typing." })
            }
        }
        if (!ready) Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(8.dp)) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Step 1") },
                    headlineContent = { Text(if (enabled) "Keyboard is on" else "Turn the keyboard on") },
                    trailingContent = {
                        if (enabled) Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                        else Button(onClick = { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }) { Text("Open") }
                    },
                )
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Step 2") },
                    headlineContent = { Text(if (current) "This keyboard is selected" else "Switch to this keyboard") },
                    trailingContent = {
                        if (current) Text("✓", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                        else FilledTonalButton(enabled = enabled, onClick = { context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker() }) { Text("Switch") }
                    },
                )
            }
        }
    }
}

@Composable
private fun TryCard(requireThisKeyboard: Boolean = false) {
    val context = LocalContext.current
    val (enabled, current) = if (requireThisKeyboard) rememberImeState() else true to true
    var text by rememberSaveable { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Try it", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (current) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, shape = RoundedCornerShape(20.dp),
                    placeholder = { Text("Type here") },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        platformImeOptions = if (requireThisKeyboard) PlatformImeOptions(APPEARANCE_TEST_IME_OPTION) else null,
                    ),
                )
            } else {
                val name = remember(context) { context.applicationInfo.loadLabel(context.packageManager) }
                Text("Select $name to type with this theme.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(onClick = {
                    if (enabled) context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
                    else context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                }) { Text(if (enabled) "Switch keyboard" else "Enable keyboard") }
            }
        }
    }
}

// ---------------------------------------------------------------- small building blocks

@Composable
internal fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(16.dp))
            Switch(checked = checked, onCheckedChange = null)
        }
        subtitle?.let { Note(it) }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
            content()
        }
    }
}

/** Keeps optional instructions available without hiding safety and privacy notices. */
@Composable
internal fun ExpandableHelp(label: String, summary: String, details: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Note(summary)
        SettingsLink(
            onClick = { expanded = !expanded },
            modifier = Modifier.semantics {
                contentDescription = "$label: ${if (expanded) "hide full instructions" else "show full instructions"}"
                stateDescription = if (expanded) "Expanded" else "Collapsed"
            },
        ) { Text(if (expanded) "Hide $label" else label) }
        if (expanded) Note(details)
    }
}

@Composable
internal fun <T> ChoiceFlow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val widestLabel = options.maxOfOrNull { (_, label) ->
        textMeasurer.measure(label, style = labelStyle, softWrap = false, maxLines = 1).size.width
    } ?: 0
    // Each equal-width segment needs its complete label plus Material's internal spacing.
    val minimumSegmentWidth = with(density) { widestLabel.toDp() } + 40.dp
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (options.size <= 6 && maxWidth >= 280.dp && density.fontScale <= 1.15f &&
            maxWidth / options.size.coerceAtLeast(1) >= minimumSegmentWidth) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, (value, label) ->
                    SegmentedButton(selected = selected == value, onClick = { onSelect(value) }, shape = SegmentedButtonDefaults.itemShape(index, options.size), icon = {}) { Text(label, maxLines = 1, softWrap = false) }
                }
            }
        } else FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, label) ->
                FilterChip(selected = selected == value, onClick = { onSelect(value) }, modifier = Modifier.heightIn(min = 48.dp).semantics { role = Role.RadioButton }, label = { Text(label, softWrap = true) })
            }
        }
    }
}

// ---------------------------------------------------------------- typing

private fun androidx.compose.foundation.lazy.LazyListScope.typingItems(context: Context) {
    item(key = "typing") {
        var correct by remember { mutableStateOf(Prefs.autocorrect(context)) }
        var suggest by remember { mutableStateOf(Prefs.suggestions(context)) }
        var caps by remember { mutableStateOf(Prefs.autoCapitals(context)) }
        var dbl by remember { mutableStateOf(Prefs.doubleSpace(context)) }
        var nextW by remember { mutableStateOf(Prefs.nextWord(context)) }
        var spelling by remember { mutableStateOf(Prefs.spelling(context)) }
        var layout by remember { mutableStateOf(Prefs.layout(context)) }
        var language by remember { mutableStateOf(Prefs.languageChoice(context)) }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("Layout") {
            ChoiceFlow(Layouts.LAYOUTS, layout) { key ->
                if (key != layout) {
                    layout = key; Prefs.put(context, "layout", key)
                    // an earlier version switched autocorrect off with AZERTY because the dictionary was English only: give it back
                    if (Prefs.bool(context, "acByLayout", false)) { correct = true; Prefs.put(context, "autocorrect", true); Prefs.put(context, "acByLayout", false) }
                    language = Prefs.languageChoice(context)
                }
            }
            ExpandableHelp("Layout and accents", "Choose the key order printed on your keyboard.", when (layout) {
                "azerty" -> "A, Z, Q and W swap places and M moves beside N. Hold a letter (A, E, I, O, U, C, Y, N, S) to pick an accented form."
                "qwertz" -> "Z and Y swap places, as on a German keyboard. Hold A, O, U or S for ä, ö, ü and ß; hold E, I or C for é, è, ï, ç and the rest."
                else -> "The order printed on the Bold. Hold a letter (A, E, I, O, U, C, Y, N, S) to pick an accented form. AZERTY and QWERTZ are available too."
            })
        }
        Section("Language") {
            ChoiceFlow(Layouts.LANGUAGES, language) { key -> language = key; Prefs.put(context, "language", key) }
            ExpandableHelp("Language behavior", "Sets the dictionary, suggestions and next-word hints.", "Automatic follows the layout: French with AZERTY, German with QWERTZ, English with QWERTY. In French, typing \"ete\" offers and corrects to \"été\", and l', j' and qu' are handled. Each language keeps its own personal dictionary.")
        }
        Section("Alt key") {
            ExpandableHelp("Alt key behavior", "Tap Alt then a key for its small symbol.", "For a run of numbers, double-tap Alt, or hold it for half a second and let go: it stays on until you tap Alt again. You can also hold Alt with one thumb and type with the other.")
        }
        Section("While you type") {
            if (Lang.isPortuguese(language)) {
                Note("Portuguese preview: tap a suggestion to use it. Space and punctuation won’t replace what you typed.")
            } else {
                SwitchRow("Autocorrect", "Fixes a misspelt word when you press space or punctuation. Backspace right after brings your word back.", correct) { correct = it; Prefs.put(context, "autocorrect", it) }
            }
            SwitchRow("Suggestions", "Shows the likely words beside the trackpad.", suggest) { suggest = it; Prefs.put(context, "suggestions", it) }
            SwitchRow("Next-word suggestions", "Offers the likely next word as soon as you finish one. A quick tap on the trackpad takes the first suggestion.", nextW) { nextW = it; Prefs.put(context, "nextWord", it) }
            SwitchRow("Capitalise sentences", "Starts the next letter in capitals after a full stop, and at the start of a field.", caps) { caps = it; Prefs.put(context, "autocaps", it) }
            SwitchRow("Double space for a full stop", "Pressing space twice after a word ends the sentence with a full stop.", dbl) { dbl = it; Prefs.put(context, "doubleSpace", it) }
        }
        Section("English spelling") {
            val options = listOf("us" to "American", "uk" to "British")
            ChoiceFlow(options, spelling) { key -> spelling = key; Prefs.put(context, "spelling", key) }
            Note("Words like colour/color, realise/realize and centre/center are corrected to the one you choose, and only that one is suggested.")
        }
        }
    }
    item(key = "typing-note") { Note("Password and email fields suppress correction and suggestions. Web addresses are never automatically rewritten, but suggestions may appear. These protections depend on the editor reporting its input type correctly.") }
}

// ---------------------------------------------------------------- appearance

private fun androidx.compose.foundation.lazy.LazyListScope.lookItems(context: Context) {
    item(key = "look") { AppearanceContent(context) }
}

/** The same trackpad and keys as the IME, with no editor or autofill session. */
private class AppearanceKeyboard(context: Context) : LinearLayout(context), KeyboardView.Listener, SuggestionBar.Listener {
    private val feedback = Feedback(context)
    private val keys = KeyboardView(context, feedback, this, preview = true).apply { personalizedLearningAllowed = false }
    private val bar = SuggestionBar(context, feedback, this, keys::isShiftHeld)

    init {
        orientation = VERTICAL
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(keys, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun applySettings() {
        keys.applySettings()
        bar.applyTheme(Prefs.keyTheme(context))
    }

    override fun onText(text: String) = Unit
    override fun onDelete() = Unit
    override fun onEnter() = Unit
    override fun onPick(index: Int) = false
    override fun onMove(dx: Int, dy: Int, select: Boolean) {
        if (keys.pickerOpen()) keys.pickerScroll(dx, dy)
    }
}

@Composable
private fun AppearanceContent(context: Context) {
    var theme by remember { mutableStateOf(Prefs.theme(context)) }
    var keySize by remember { mutableStateOf(Prefs.keySize(context)) }
    var mode by remember { mutableStateOf(Prefs.backlightMode(context)) }
    var level by remember { mutableStateOf(Prefs.backlightLevel(context)) }
    var version by remember { mutableIntStateOf(0) }
    // Observe the selected Compose state here, not only inside the colour card.
    // A preference-only read can leave the separate backlight card's guidance stale.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val systemDark = configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    val colour = KeyColour.resolve(theme, systemDark)
    val color = remember(colour, version) { Prefs.backlightColor(context, colour) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                factory = ::AppearanceKeyboard,
                update = { v -> version; v.applySettings() },
            )
        }
        Section("Key colour") {
            ChoiceFlow(KeyColour.choices, theme) { key ->
                theme = key
                Prefs.put(context, Prefs.THEME, key)
                version++
            }
            Note(if (theme == "auto") "Match phone follows the system's light or dark setting."
                else KeyColour.resolve(theme).inspiration)
            if (theme in setOf("red", "black_gold", "white_gold")) {
                Note("Independent colour tribute; not affiliated with or endorsed by BlackBerry.")
            }
        }
        TryCard(requireThisKeyboard = true)
        Section("Key size") {
            val options = listOf("small" to "Small", "normal" to "Normal", "large" to "Large", "xlarge" to "XL")
            ChoiceFlow(options, keySize) { key -> keySize = key; Prefs.put(context, "keySize", key); version++ }
            Note("How tall the keys are. Large and XL make bigger buttons for big thumbs; the keyboard takes more of the screen.")
        }
        Section("Backlight") {
            val options = listOf("off" to "Off", "on" to "On", "auto" to "Auto")
            ChoiceFlow(options, mode) { key -> mode = key; Prefs.put(context, Prefs.BACKLIGHT_MODE, key); version++ }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                for ((key, rgb) in Prefs.backlightColors(colour)) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Color(rgb))
                            .clickable { Prefs.setBacklightColor(context, colour, key); version++ }
                            .semantics {
                                contentDescription = "$key backlight color"
                                stateDescription = if (color == key) "Selected" else "Not selected"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (color == key) Box(Modifier.size(16.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)))
                    }
                }
            }
            Text("Brightness", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp))
            Slider(
                value = level,
                onValueChange = {
                    level = it
                    Prefs.put(context, Prefs.BACKLIGHT_LEVEL, it)
                    version++
                },
                enabled = mode != "off", modifier = Modifier.padding(horizontal = 16.dp),
            )
            Note(
                when {
                    !colour.dark -> "The backlight glows on dark keys. Choose a dark colour to see it."
                    mode == "auto" -> "Glows in the dark and fades in bright light, using the phone's light sensor."
                    mode == "on" -> "Glows all the time."
                    else -> "The letters and the gaps between keys stay unlit."
                },
            )
        }
    }
}

// ---------------------------------------------------------------- key feel

private fun androidx.compose.foundation.lazy.LazyListScope.feelItems(context: Context) {
    item(key = "feel") {
        val fb = remember { Feedback(context) }
        var pattern by remember { mutableStateOf(fb.pattern) }
        val amplitude = remember { fb.vibrator.hasAmplitudeControl() }
        Section("The click") {
            ExpandableHelp("Key feel", if (amplitude) "Choose how strong each key press feels." else "Choose how long each key press buzzes.", if (amplitude) "This phone's motor can change strength." else "This phone's motor is on or off only, so the feel comes from how long it buzzes.")
            FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((key, name) in Feedback.PATTERNS) ToggleButton(checked = pattern == key, onCheckedChange = { pattern = key; fb.pattern = key; fb.buzz(key) }) { Text(name) }
            }
            FilledTonalButton(onClick = { fb.key() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { Text("Try the click") }
        }
    }
}

// ---------------------------------------------------------------- symbols and emoji

private fun androidx.compose.foundation.lazy.LazyListScope.symbolItems(context: Context) {
    item(key = "symbols") {
        var emoji by remember { mutableStateOf(Prefs.emojiPages(context)) }
        var emoticons by remember { mutableStateOf(Prefs.emoticons(context)) }
        var tone by remember { mutableStateOf(Emoji.defaultTone(context)) }
        var currency by remember { mutableStateOf(Prefs.currencyChoice(context)) }
        var volume by remember { mutableStateOf(Prefs.volumeSlide(context)) }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("Emoji") {
            SwitchRow("Emoji key", "Tap the right-hand key (the grid of dots) for every emoji your phone can show, in groups. Hold it and tap a letter for a Speed key shortcut. Off, a tap on it is a Shift.", emoji) { emoji = it; Prefs.put(context, "emojiPages", it) }
            SwitchRow("Turn text faces into emoji", "Typing :) gives 🙂 and :D then a space gives 😀. Backspace gives your text back.", emoticons) { emoticons = it; Prefs.put(context, "emoticons", it) }
        }
        Section("Skin tone") {
            val options = listOf("👍", "👍🏻", "👍🏼", "👍🏽", "👍🏾", "👍🏿").mapIndexed { index, face -> index to face }
            ChoiceFlow(options, tone) { selected -> tone = selected; Prefs.put(context, "skinTone", selected.toString()) }
            ExpandableHelp("Emoji skin tones", "Sets the default tone for emoji that support one.", "Used for every emoji that comes in skin tones. In the emoji picker, hold one of those (they have a small dot) and slide to a tone to change just that emoji.")
        }
        Section("Currency key") {
            val signs = listOf("auto" to "Auto", "$" to "$", "£" to "£", "€" to "€", "¥" to "¥", "₹" to "₹", "₩" to "₩", "₽" to "₽", "₺" to "₺", "₦" to "₦", "₱" to "₱", "₫" to "₫", "฿" to "฿", "₪" to "₪")
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                signs.forEach { (key, name) ->
                    FilterChip(selected = currency == key, onClick = { currency = key; Prefs.put(context, "currency", key) }, label = { Text(name) })
                }
            }
            Note("The key beside M types this sign. Auto uses your phone's region (${Prefs.regionCurrency()} here).")
        }
        Section("Volume") {
            SwitchRow("Volume on the currency key", "Hold the currency key and scroll the trackpad to change volume.", volume) { volume = it; Prefs.put(context, "volumeSlide", it) }
            ExpandableHelp("Volume controls", "Up is louder; down is quieter. A quick tap still types the sign.", "Hold the currency key (the one with the small speaker) with one thumb and scroll the trackpad (the square above the keys) up or down with the other. No special permission is needed.")
        }
        Section("Sym key") {
            ExpandableHelp("Symbol picker behavior", "The Sym key opens three symbol pages.", "You can scroll with the trackpad or your finger. Both the Sym and emoji pickers stay open while you pick, and close with the close button. The emoji picker opens on a row of the emoji you use most.")
        }
        }
    }
}

// ---------------------------------------------------------------- personal dictionary

private fun androidx.compose.foundation.lazy.LazyListScope.dictionaryItems(context: Context) {
    item(key = "dict") { DictionaryContent(context) }
}

@Composable
private fun DictionaryContent(context: Context) {
    var words by remember { mutableStateOf(readDictionary(context)) }
    var field by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    fun refresh() { words = readDictionary(context) }
    val clean = field.trim().lowercase()
    val valid = clean.length in 2..24 && clean.all { it.isLetter() || it == '\'' }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("Add a word") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = field, onValueChange = { field = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                    placeholder = { Text("A name, a place, slang…") },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None),
                )
                FilledTonalButton(enabled = valid, onClick = { writeDictionary(context) { it[clean] = 5 }; field = ""; refresh() }) {
                    Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Add")
                }
            }
            ExpandableHelp("Learning and safety", "Words stay on this phone. Clear all learning removes words, preferences and word pairs for the selected language.", "Words you add are kept as typed. A local filter limits explicit sexual terms, strong profanity and slurs in suggestions and automatic corrections, including personal words. It cannot catch every form or meaning. Words you type twice are added on their own. Choosing a suggestion also teaches it. Word preferences and immediately adjacent word pairs are counted locally with bounded storage. Clear all learning removes all three for the selected language.")
        }
        Section(if (words.isEmpty()) "Your words" else "Your words (${words.size})") {
            if (words.isEmpty()) Note("Nothing yet. The keyboard learns words you type twice that it did not know.")
            else words.forEach { w ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(w) },
                    trailingContent = { IconButton(onClick = { writeDictionary(context) { it.keys.removeAll { key -> key.split(' ').contains(w) } }; refresh() }) { Icon(Icons.Default.Close, contentDescription = "Remove $w") } },
                )
            }
        }
        if (dictionaryData(context).isNotEmpty()) {
            if (!confirmClear) OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) { Text("Clear all learning") }
            else Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(16.dp)) {
                    SettingsDescription("Remove learned words, preferences and word pairs for this language?")
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { writeDictionary(context) { it.clear() }; confirmClear = false; refresh() }) { Text("Remove all") }
                        OutlinedButton(onClick = { confirmClear = false }) { Text("Keep them") }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- about

private fun androidx.compose.foundation.lazy.LazyListScope.aboutItems(context: Context, openLicenses: () -> Unit) {
    item(key = "about") {
        val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Section("Privacy") {
                ExpandableHelp("Privacy details", "Typed text, learning and context inference stay on this phone. Voice audio is discarded after use. Optional downloads contact Hugging Face and delivery providers with your IP address and requested model; no audio or typed text is attached.", "Experimental voice typing records only while activated and transcribes locally with Whisper or opt-in English Parakeet; audio is held in memory and discarded after transcription or cancellation, with no online fallback. Typing, learning and context-model inference happen on this phone; typed text is not sent to a server, and learned words stay in this app's private storage. Model downloads contact Hugging Face over HTTPS only when you tap Download. Android's emoji support may request a font from a system provider. Opening the privacy policy or a Speed-key link hands that link to another app, which may use the internet. Importing a model uses a document provider that may be cloud-backed. When an editor requests no personalized learning, the keyboard does not update learned words, word preferences, word pairs or emoji history/tone preferences; password, email and web-address fields also do not update these records.")
                SettingsLink(onClick = {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, "https://jay-mandava-dev.web.app/privacy.html".toUri())) }
                    catch (_: ActivityNotFoundException) { Toast.makeText(context, "No browser is available to open the privacy policy.", Toast.LENGTH_LONG).show() }
                }) { Text("Privacy policy (opens in browser)") }
            }
            Section("Version $version") { Note("Bold Keys works offline by default.") }
            Section("Credits") {
                SettingsLink(onClick = openLicenses) { Text("Licenses & credits (available offline)") }
                Note("Word frequencies come from FrequencyWords/OpenSubtitles (CC BY-SA 4.0). English, French and German next-word hints use Common Voice (CC0); Portuguese hints are written for each locale. Nunito uses the SIL Open Font License. The offline credits include source details and separate third-party terms.")
                Note("Inspired by the classic BlackBerry Bold 9900 keyboard. BlackBerry is a trademark of its owner; this app is independent and is not affiliated with or endorsed by BlackBerry.")
            }
        }
    }
}


private fun androidx.compose.foundation.lazy.LazyListScope.licenseItems(context: Context) {
    val files = listOf(
        "Notices and data sources" to "NOTICES.txt",
        "Apache License 2.0" to "Apache-2.0.txt",
        "Nunito — SIL Open Font License" to "Nunito-OFL-1.1.txt",
        "Unicode License V3" to "Unicode-V3.txt",
        "llama.cpp / ggml — MIT" to "llama-MIT.txt",
        "whisper.cpp / ggml — MIT" to "whisper-MIT.txt",
        "Whisper model — MIT" to "Whisper-model-MIT.txt",
        "Parakeet model — CC BY 4.0" to "Parakeet-CC-BY-4.0.txt",
        "sherpa-onnx — Apache 2.0" to "Sherpa-notices.txt",
        "ONNX Runtime — MIT" to "ONNX-Runtime-MIT.txt",
        "ONNX Runtime third-party notices" to "ONNX-Runtime-ThirdPartyNotices.txt",
        "AndroidX graphics path notices" to "graphics-path-NOTICE.txt",
        "Kotlin runtime third-party notices" to "Kotlin-runtime-NOTICES.txt",
        "Common Voice data — CC0" to "CommonVoice-CC0.txt",
        "Word dictionaries — CC BY-SA 4.0" to "CC-BY-SA-4.0.txt",
    )
    files.forEach { (title, file) ->
        if (file == "ONNX-Runtime-ThirdPartyNotices.txt") {
            val chunks = context.assets.open("licenses/$file").bufferedReader().useLines { lines ->
                lines.chunked(100).map { it.joinToString("\n") }.toList()
            }
            items(chunks.size, key = { "$file:$it" }) { index ->
                if (index == 0) Section(title) { SelectionContainer { Note(chunks[index]) } }
                else SelectionContainer { Note(chunks[index]) }
            }
        } else item(key = file) {
            val text = remember(file) { context.assets.open("licenses/$file").bufferedReader().use { it.readText() } }
            Section(title) { SelectionContainer { Note(text) } }
        }
    }
}

// ---------------------------------------------------------------- context model

private fun androidx.compose.foundation.lazy.LazyListScope.contextItems(context: Context) {
    item(key = "context") { ContextContent(context) }
}

internal fun human(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"

@Composable
private fun ModelDownloadNote() {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.tertiary,
        )
        SettingsDescription("This may take a few minutes. Keep this screen open until it finishes.", Modifier.weight(1f))
    }
}

@Composable
private fun ContextContent(context: Context) {
    ContextModels.init(context)
    var on by remember { mutableStateOf(Prefs.contextModel(context)) }
    var wifiOnly by remember { mutableStateOf(Prefs.bool(context, "modelWifiOnly", true)) }
    var tick by remember { mutableStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null } ?: "model.gguf"
            importing = true
            Thread {
                note = if (name.endsWith(".gguf", true)) runCatching { ContextModels.import(uri, name); null }.getOrElse { "Could not import that file: ${it.message}" } else "Pick a .gguf model file."
                importing = false; tick++
            }.start()
        }
    }
    @Suppress("UNUSED_EXPRESSION") tick
    val chosen = ContextModels.selected()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("Smarter corrections") {
            SwitchRow("Use a context model", "Checks each word against the sentence around it: picks the right fix for a misspelling, and catches real words used for another (their/there, your/you're).", on) {
                on = it; Prefs.put(context, "contextModel", it)
            }
            Note("Local scoring is English-only; it stays off in other languages. QAT has limited smoke testing, not a quality or speed benchmark.")
            ExpandableHelp("How context scoring works", "Uses a local model to score dictionary suggestions; it never writes text or sends it away.", "Switch it off any time to go back to dictionary-only correction. The context feature has only been measured on English; it stays off in other languages. QAT has only had limited smoke testing, not a quality or speed benchmark.")
            if (on && chosen == null) Note("Download or import a model below to start using it.")
        }
        Section("Models") {
            val entries = ContextModels.entries()
            if (entries.any { !it.custom && !ContextModels.installed(it) }) ModelDownloadNote()
            Column(Modifier.selectableGroup()) {
                entries.forEach { e ->
                    val installed = ContextModels.installed(e)
                    val st = ContextModels.status[e.id]
                    ModelOptionRow(
                        entry = e, installed = installed, effective = chosen?.id == e.id,
                        savedId = ContextModels.savedSelectionId(), busy = ContextModels.active(e),
                        onSelect = { ContextModels.selectInstalled(e); tick++ },
                        onDownload = { ContextModels.download(e, wifiOnly) { tick++ } },
                        onCancel = { ContextModels.cancel(e) },
                        onDelete = { ContextModels.delete(e); tick++ },
                        details = {
                            SettingsDescription(human(e.bytes))
                            SettingsDescription(if (e.custom) "Imported from a file." else e.note)
                            if (entries.count { it.file == e.file } > 1) SettingsDescription("Shares its local file with another entry. Removing either entry removes that file.")
                            when (st) {
                                is Transfer.Downloading -> {
                                    androidx.compose.material3.LinearProgressIndicator(progress = { if (st.total > 0) st.done.toFloat() / st.total else 0f }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                                    SettingsDescription("${human(st.done)} of ${human(st.total)}")
                                }
                                Transfer.Verifying -> SettingsDescription("Checking the download…")
                                is Transfer.Failed -> SettingsDescription(st.reason, color = MaterialTheme.colorScheme.error)
                                null -> Unit
                            }
                        },
                    )
                }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                OutlinedButton(enabled = !importing, onClick = { picker.launch(arrayOf("*/*")) }) { Text(if (importing) "Importing…" else "Import a .gguf file") }
            }
            note?.let { Note(it) }
        }
        Section("Downloads") {
            Note("Optional Gemma models have their own terms and use restrictions; they are not licensed under the app's Apache license.")
            SettingsLink(onClick = {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, "https://ai.google.dev/gemma/terms".toUri())) }
                catch (_: ActivityNotFoundException) { Toast.makeText(context, "No browser is available to open the model terms.", Toast.LENGTH_LONG).show() }
            }) { Text("Gemma terms and use restrictions (opens in browser)") }
            SwitchRow("Wi-Fi only", "Models are a few hundred megabytes. Downloads are checked against a fixed checksum, and a file that does not match is thrown away.", wifiOnly) { wifiOnly = it; Prefs.put(context, "modelWifiOnly", it) }
            Note("A model download sends an HTTPS request to Hugging Face and potentially its delivery providers; they can see normal request metadata such as IP address and the model requested. No typed text is attached. Wi-Fi only checks whether Android marks the connection as metered. Android emoji font providers, opened links and cloud-backed document providers can also use the network.")
        }
    }
}


// ---------------------------------------------------------------- speed key

@Composable
private fun ShortcutsContent(context: Context) {
    var version by remember { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf<Char?>(null) }
    val assigned = remember(version) { Shortcuts.all(context) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("How it works") {
            ExpandableHelp("Speed key behavior", "Hold the right-hand key and tap a letter to run its shortcut.", "The right-hand key is the grid of dots at bottom right. The keys show nothing: it is there for you to remember. Tapping that key on its own opens the emoji picker (or acts as Shift when the emoji key is off in Symbols & emoji).")
            ExpandableHelp("Shortcut types", "Shortcuts can open an app, link, contact, call a chosen number, or type text.", "Links and actions can be a web page, tel:, mailto:, or geo:. Contact opens the selected card; deleted or unavailable cards may need re-selection. Direct Call uses a saved number, which does not follow contact edits. Re-select to update it. Calls require Phone permission and may show a SIM choice. A shortcut only runs while this keyboard is on screen.")
        }
        Section("Letters") {
            ('A'..'Z').forEach { ch ->
                val sc = assigned[ch]
                ShortcutSettingRow(ch, sc, onEdit = { editing = ch }, onClear = {
                    Shortcuts.set(context, ch, null); version++
                })
            }
        }
    }
    editing?.let { ch ->
        ShortcutDialog(context, ch, assigned[ch], onDismiss = { editing = null }) { Shortcuts.set(context, ch, it); version++; editing = null }
    }
}

@Composable
internal fun ShortcutSettingRow(letter: Char, shortcut: Shortcut?, onEdit: () -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Text(letter.toString(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) },
            headlineContent = { Text(shortcut?.label?.ifBlank { shortcut.value } ?: "Not set", color = if (shortcut == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface) },
            trailingContent = if (shortcut != null) {{ IconButton(onClick = onClear) { Icon(Icons.Default.Close, contentDescription = "Clear $letter") } }} else null,
        )
        shortcut?.let { Note(when (it.type) { Shortcut.APP -> "App"; Shortcut.LINK -> "Link: ${it.value}"; Shortcut.CONTACT -> "Contact"; Shortcut.DIRECT_CALL -> "Direct Call: ${it.value}"; else -> "Text" }) }
    }
}

@Composable
internal fun ShortcutDialog(context: Context, letter: Char, current: Shortcut?, onDismiss: () -> Unit, onSave: (Shortcut) -> Unit) {
    var type by rememberSaveable { mutableStateOf(current?.type ?: Shortcut.APP) }
    var query by remember { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf(if (current?.type == Shortcut.LINK) current.value else "") }
    var text by rememberSaveable { mutableStateOf(if (current?.type == Shortcut.TEXT) current.value else "") }
    var chosenValue by rememberSaveable { mutableStateOf(if (current?.type == Shortcut.CONTACT || current?.type == Shortcut.DIRECT_CALL) current.value else "") }
    var chosenLabel by rememberSaveable { mutableStateOf(current?.label ?: "") }
    var chosenType by rememberSaveable { mutableStateOf(current?.type ?: "") }
    var pickerType by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneAllowed by remember { mutableStateOf(DirectCalls.hasPermission(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) phoneAllowed = DirectCalls.hasPermission(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        phoneAllowed = granted
        message = if (granted) "Phone permission enabled. Review the number and tap Save. No call has been made."
            else "Phone permission denied. Direct Call will do nothing. You can enable Phone in Android app permissions and return here."
    }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val selected = result.data?.data?.let { SelectedContacts.read(context, it, pickerType == Shortcut.DIRECT_CALL) }
            if (selected == null) message = "Selection unavailable or number unsafe for Direct Call. Choose again."
            else { chosenValue = selected.value; chosenLabel = selected.label; chosenType = selected.type; message = null }
        }
    }
    val apps = remember { Shortcuts.launchableApps(context) }
    val shown = apps.filter { query.isBlank() || it.first.contains(query, ignoreCase = true) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Speed key + $letter") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Shortcut.APP to "App", Shortcut.LINK to "Link", Shortcut.TEXT to "Text", Shortcut.CONTACT to "Contact", Shortcut.DIRECT_CALL to "Direct Call").forEach { (t, l) ->
                        FilterChip(selected = type == t, onClick = { type = t; message = null }, label = { Text(l) })
                    }
                }
                when (type) {
                    Shortcut.APP -> {
                        OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search apps") }, modifier = Modifier.fillMaxWidth())
                        LazyColumn(Modifier.height(260.dp)) {
                            items(shown, key = { it.second }) { (label, pkg) ->
                                ListItem(
                                    modifier = Modifier.clickable { onSave(Shortcut(Shortcut.APP, pkg, label)) },
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                    headlineContent = { Text(label) },
                                )
                            }
                        }
                    }
                    Shortcut.LINK -> {
                        OutlinedTextField(value = link, onValueChange = { link = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text("Link or action") }, placeholder = { Text("example.com, tel:+1555…, mailto:me@…") },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None))
                    }
                    Shortcut.CONTACT, Shortcut.DIRECT_CALL -> {
                        val call = type == Shortcut.DIRECT_CALL
                        Text(if (call) "Calls this exact saved number when you use Speed key + $letter. Contact edits do not update it. Re-select to change it. SIM selection may still appear. Emergency and service codes are blocked."
                            else "Opens the selected contact card. If it is deleted or unavailable, choose it again. No address-book permission is requested.")
                        if (chosenType == type && chosenValue.isNotEmpty()) {
                            Text(chosenLabel)
                            if (call) Text(chosenValue)
                        }
                        OutlinedButton(onClick = {
                            pickerType = type
                            try { picker.launch(SelectedContacts.picker(call)) }
                            catch (_: ActivityNotFoundException) { message = "No contact picker is available on this device." }
                            catch (_: SecurityException) { message = "Contact selection is unavailable on this device." }
                        }) { Text(if (call) "Choose phone number" else "Choose contact") }
                        if (call && !phoneAllowed) {
                            Text("Allow Phone permission only if you want direct calling. Denying or revoking it makes Direct Call do nothing. Granting permission never places a call.")
                            OutlinedButton(enabled = chosenType == Shortcut.DIRECT_CALL && chosenValue.isNotEmpty(), onClick = { permission.launch(android.Manifest.permission.CALL_PHONE) }) { Text("Enable Direct Call permission") }
                        }
                    }
                    else -> {
                        OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Text to type") },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                    }
                }
                message?.let { Text(it) }
            }
        },
        confirmButton = {
            if (type == Shortcut.CONTACT || type == Shortcut.DIRECT_CALL) TextButton(
                enabled = chosenType == type && chosenValue.isNotEmpty() && (type != Shortcut.DIRECT_CALL || phoneAllowed),
                onClick = {
                    if (type != Shortcut.DIRECT_CALL || (DirectCalls.hasPermission(context) && DirectCalls.safeNumber(context, chosenValue) != null))
                        onSave(Shortcut(type, chosenValue, chosenLabel))
                    else { phoneAllowed = DirectCalls.hasPermission(context); message = "Direct Call unavailable. Review permission and choose the number again." }
                },
            ) { Text("Save") }
            else if (type != Shortcut.APP) TextButton(
                enabled = if (type == Shortcut.LINK) link.isNotBlank() else text.isNotEmpty(),
                onClick = { onSave(if (type == Shortcut.LINK) Shortcut(Shortcut.LINK, link.trim(), link.trim().removePrefix("https://").take(12)) else Shortcut(Shortcut.TEXT, text, text.take(12))) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


@Composable
internal fun VoiceDownloadProgress(transfer: Transfer, verifying: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val downloading = transfer as? Transfer.Downloading
        val fraction = downloading?.let { downloadFraction(it.done, it.total) }
        if (fraction == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        if (downloading != null) {
            SettingsDescription(if (fraction == null) "${human(downloading.done)} downloaded" else "${human(downloading.done)} of ${human(downloading.total)}")
        } else SettingsDescription(verifying)
    }
}

@Composable
private fun VoiceSettings(context: Context) {
    var enabled by remember { mutableStateOf(Prefs.voiceTyping(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    val transfer by VoiceModel.transfer.collectAsState()
    val busy = transfer != null
    var installed by remember { mutableStateOf(VoiceModel.installed(context)) }
    androidx.compose.runtime.LaunchedEffect(busy) {
        if (!busy) installed = VoiceModel.installed(context)
    }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        enabled = granted; Prefs.put(context, "voiceTyping", granted)
        message = if (granted) "Microphone permission granted. Download the optional model below." else "Microphone permission denied. Voice typing stays off; you can enable it again here."
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Section("Enable experimental voice typing") {
            SwitchRow("Enable voice typing", "Off by default. Whisper Tiny is the default; Parakeet is optional for English.", enabled) { want ->
                if (!want) { enabled = false; Prefs.put(context, "voiceTyping", false) }
                else permission.launch(android.Manifest.permission.RECORD_AUDIO)
            }
            Note("Audio stays in memory on this device and is discarded after transcription or cancellation. There is no online recognition fallback. Voice is disabled in password fields.")
        }
        Section("Voice model") {
            if (!installed) ModelDownloadNote()
            Note("Optional 32.2 MB multilingual Whisper Tiny Q5 model. Recordings are limited to 30 seconds.")
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = enabled && !busy && !installed, onClick = {
                    message = null
                    VoiceModel.download(context) { message = it; installed = VoiceModel.installed(context) }
                }) { Text(if (installed) "Model installed" else "Download model") }
                if (busy) TextButton(onClick = { VoiceModel.cancel() }) { Text("Cancel download") }
                if (installed && !busy) TextButton(onClick = { VoiceModel.delete(context); installed = false }) { Text("Delete model") }
            }
            transfer?.let { VoiceDownloadProgress(it, "Checking the Whisper download…") }
            message?.let { Note(it) }
        }
        ParakeetSettings(context, enabled)
        Section("Privacy") {
            Note("Only the model download contacts Hugging Face and its delivery providers over HTTPS. They can see your IP address and the requested model. No audio or typed text is included.")
        }
        Section("Optional instructions") {
            ExpandableHelp("Voice controls", "Hold Space to speak; release to transcribe and insert.", "The spacebar glows green while recording and slowly flashes while transcribing. Slide off Space to discard before releasing; typing or leaving the editor discards unfinished voice input. Nothing is sent automatically. The keyboard language selects English, French or German recognition.")
            ExpandableHelp("Screen reader controls", "Screen readers can start and stop voice typing with Space.", "Screen readers can use Space's Start voice typing action, then activate Space to stop. Processing state is exposed on Space without reading out recognized text. With system animations disabled, the transcription light stays dim and steady.")
        }
        if (message?.contains("denied") == true) Section("Microphone permission") {
            Note("If Android no longer shows a permission prompt, allow Microphone in the app's Android settings.")
            SettingsLink(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }) { Text("Open Android app settings") }
        }
    }
}

@Composable
private fun ParakeetSettings(context: Context, voiceEnabled: Boolean) {
    fun ready() = ParakeetRuntime.installed(context) && ParakeetModel.installed(context)

    var installed by remember { mutableStateOf(ready()) }
    val modelTransfer by ParakeetModel.transfer.collectAsState()
    var engineTransfer by remember { mutableStateOf<Transfer?>(null) }
    var runtimeJob by remember { mutableStateOf<Job?>(null) }
    var enabled by remember { mutableStateOf(Parakeet.enabled(context, "en")) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val confirmation = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) {
            runtimeJob?.cancel()
            message = "Parakeet download canceled."
        }
    }
    val modelBusy = modelTransfer != null
    androidx.compose.runtime.LaunchedEffect(modelBusy) {
        if (!modelBusy) {
            installed = ready()
            enabled = Parakeet.enabled(context, "en")
        }
    }
    val busy = runtimeJob != null || modelBusy
    Section("Parakeet for English") {
        if (!installed || busy) ModelDownloadNote()
        Note("${ParakeetRuntime.details} Parakeet stays ready until the keyboard closes. French and German still use Whisper.")
        if (installed) SwitchRow("Use Parakeet for English", "Off by default. Uses only this device.", enabled) { want ->
            enabled = want
            Prefs.put(context, Parakeet.PREF, want)
        }
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = voiceEnabled && !busy && !installed, onClick = {
                runtimeJob = scope.launch(start = CoroutineStart.LAZY) {
                    message = null
                    try {
                        if (!ParakeetRuntime.installed(context)) {
                            engineTransfer = Transfer.Downloading(0, 0)
                            if (!ParakeetRuntime.install(context, confirmation) { engineTransfer = it }) {
                                message = "Could not install the Parakeet engine. Please try again."
                                return@launch
                            }
                        }
                        if (ParakeetModel.installed(context)) {
                            installed = ready()
                            enabled = Parakeet.enabled(context, "en")
                            message = "Parakeet is ready."
                        } else {
                            message = null
                            ParakeetModel.download(context) { result ->
                                message = result
                                installed = ready()
                                enabled = Parakeet.enabled(context, "en")
                            }
                        }
                    } catch (canceled: CancellationException) {
                        throw canceled
                    } catch (_: RuntimeException) {
                        message = "Could not start the Parakeet download. Please try again."
                    } finally {
                        engineTransfer = null
                        runtimeJob = null
                    }
                }
                runtimeJob?.start()
            }) { Text(if (installed) "Parakeet installed" else "Download Parakeet") }
            if (busy) TextButton(onClick = {
                runtimeJob?.cancel()
                if (modelBusy) ParakeetModel.cancel()
                message = "Parakeet download canceled."
            }) { Text("Cancel Parakeet download") }
            if (ParakeetModel.installed(context) && !busy) TextButton(onClick = {
                val removed = ParakeetModel.delete(context)
                installed = ready()
                enabled = false
                message = if (removed) "Parakeet model removed." else "Could not remove the Parakeet model."
            }) { Text("Delete Parakeet model") }
        }
        engineTransfer?.let {
            if (it is Transfer.Downloading) Note("Downloading the Parakeet engine from Google Play…")
            VoiceDownloadProgress(it, "Installing the Parakeet engine…")
        }
        modelTransfer?.let { VoiceDownloadProgress(it, "Checking the Parakeet download…") }
        message?.let { Note(it) }
    }
}
