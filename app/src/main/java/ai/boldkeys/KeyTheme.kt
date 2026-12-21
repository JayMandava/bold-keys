package ai.boldkeys

/** Stable preference IDs: existing Black, White and Match phone selections keep their meaning. */
enum class KeyColour(val id: String, val label: String, val dark: Boolean, val inspiration: String) {
    BLACK("dark", "Black", true, "The original black keys and silver trim."),
    WHITE("light", "White", false, "The original white keys and silver trim."),
    RED("red", "Red", true, "Black keys and crimson trim, inspired by the BlackBerry KEY2 Red Edition."),
    BLACK_GOLD("black_gold", "Black & Gold", true, "Black keys and gold trim, inspired by the limited black-and-gold BlackBerry Passport."),
    WHITE_GOLD("white_gold", "White & Gold", false, "Ivory keys and gold trim, inspired by the white-and-gold BlackBerry Q10 Special Edition."),
    OCEAN_DRIVE("ocean_drive", "Ocean Drive", true, "Plum keys, neon trim and a flamingo on the Symbols key. A tribute to Vice City's nights."),
    CHRISTMAS("christmas", "Christmas", true, "Evergreen keys, cranberry trim, a reindeer on Symbols and a Christmas tree on the 6 key."),
    ;

    companion object {
        fun resolve(id: String, systemDark: Boolean = true): KeyColour =
            if (id == "auto") { if (systemDark) BLACK else WHITE }
            else entries.firstOrNull { it.id == id } ?: BLACK
        val choices: List<Pair<String, String>> = listOf(
            BLACK.id to BLACK.label, WHITE.id to WHITE.label, "auto" to "Match phone",
            RED.id to RED.label, BLACK_GOLD.id to BLACK_GOLD.label, WHITE_GOLD.id to WHITE_GOLD.label,
            OCEAN_DRIVE.id to OCEAN_DRIVE.label, CHRISTMAS.id to CHRISTMAS.label,
        )
    }
}

/** Every keyboard surface belongs to one palette. Heritage colours are interpretations, not official colour specifications. */
class KeyTheme(val colour: KeyColour) {
    constructor(dark: Boolean) : this(if (dark) KeyColour.BLACK else KeyColour.WHITE)
    val dark = colour.dark
    private val oceanDrive = colour == KeyColour.OCEAN_DRIVE
    private val christmas = colour == KeyColour.CHRISTMAS
    val hasEditionLegends = oceanDrive || christmas
    val classic = colour == KeyColour.BLACK || colour == KeyColour.WHITE
    val hasBottomRidge = colour == KeyColour.BLACK || colour == KeyColour.BLACK_GOLD || hasEditionLegends
    private val accentedPalette = !classic
    private val red = colour == KeyColour.RED
    private val gold = colour == KeyColour.BLACK_GOLD || colour == KeyColour.WHITE_GOLD
    private val ivory = colour == KeyColour.WHITE_GOLD

    val bg = when (colour) {
        KeyColour.RED -> 0xFF6E101B.toInt()
        KeyColour.BLACK_GOLD -> 0xFF14120F.toInt()
        KeyColour.WHITE_GOLD -> 0xFFE5DFD1.toInt()
        KeyColour.OCEAN_DRIVE -> 0xFF302544.toInt()
        KeyColour.CHRISTMAS -> 0xFF302019.toInt()
        else -> if (dark) 0xFF000000.toInt() else 0xFFe6e8ec.toInt()
    }
    val base = when {
        ivory -> floatArrayOf(250f, 247f, 238f)
        colour == KeyColour.BLACK_GOLD -> floatArrayOf(24f, 24f, 24f)
        oceanDrive -> floatArrayOf(43f, 35f, 66f)
        christmas -> floatArrayOf(25f, 52f, 42f)
        accentedPalette -> floatArrayOf(32f, 33f, 36f)
        dark -> floatArrayOf(36f, 44f, 54f)
        else -> floatArrayOf(254f, 254f, 255f)
    }
    val baseSpecial = when {
        ivory -> floatArrayOf(238f, 233f, 220f)
        colour == KeyColour.BLACK_GOLD -> floatArrayOf(22f, 22f, 22f)
        oceanDrive -> floatArrayOf(49f, 37f, 70f)
        christmas -> floatArrayOf(55f, 37f, 28f)
        accentedPalette -> floatArrayOf(27f, 28f, 30f)
        dark -> floatArrayOf(31f, 38f, 47f)
        else -> floatArrayOf(238f, 241f, 246f)
    }
    val ambient = if (dark) 0.24f else 0.72f
    val diffuse = if (dark) 1.30f else 0.38f
    val specular = if (dark) 0.5f else 0.12f
    val wallTop = when { oceanDrive -> 0xFF3C3054.toInt(); christmas -> 0xFF3D5848.toInt(); ivory -> 0xFFC9C1AF.toInt(); accentedPalette -> 0xFF303033.toInt(); dark -> 0xFF2d343d.toInt(); else -> 0xFFc9ced5.toInt() }
    val wallBottom = when { oceanDrive -> 0xFF0D0918.toInt(); christmas -> 0xFF141610.toInt(); ivory -> 0xFF89806D.toInt(); accentedPalette -> 0xFF060608.toInt(); dark -> 0xFF040608.toInt(); else -> 0xFF7e848d.toInt() }
    val cast = if (dark) 0x99000000.toInt() else 0x33000000
    val legend = when {
        oceanDrive -> 0xFFFFF3EC.toInt()
        christmas -> 0xFFFFF8EB.toInt()
        colour == KeyColour.BLACK_GOLD -> 0xFFF6F0E1.toInt()
        ivory -> 0xFF28251E.toInt()
        dark -> 0xFFF4F6F8.toInt()
        else -> 0xFF1b1f24.toInt()
    }
    val legendShadow = if (dark) 0xAA000000.toInt() else 0x66FFFFFF
    val panel = when { oceanDrive -> 0xF4161129.toInt(); christmas -> 0xF4211914.toInt(); ivory -> 0xF8F3EFE5.toInt(); accentedPalette -> 0xF4101012.toInt(); dark -> 0xF4090a0c.toInt(); else -> 0xF8eef0f3.toInt() }
    val padTop = when { oceanDrive -> 0xFF382D54.toInt(); christmas -> 0xFF2A4B3B.toInt(); ivory -> 0xFFFFFCF4.toInt(); accentedPalette -> 0xFF37373A.toInt(); dark -> 0xFF343c46.toInt(); else -> 0xFFfbfcfd.toInt() }
    val padBottom = when { oceanDrive -> 0xFF1B1531.toInt(); christmas -> 0xFF142620.toInt(); ivory -> 0xFFE6DFCF.toInt(); accentedPalette -> 0xFF19191C.toInt(); dark -> 0xFF171c22.toInt(); else -> 0xFFe3e6ea.toInt() }
    val pillTop = when { oceanDrive -> 0xFF302544.toInt(); christmas -> 0xFF3B2A21.toInt(); ivory -> 0xFFF8F4EA.toInt(); accentedPalette -> 0xFF303033.toInt(); dark -> 0xFF2b323b.toInt(); else -> 0xFFf6f7f9.toInt() }
    val pillBottom = when { oceanDrive -> 0xFF1A132B.toInt(); christmas -> 0xFF241915.toInt(); ivory -> 0xFFE4DDCC.toInt(); accentedPalette -> 0xFF141416.toInt(); dark -> 0xFF12161b.toInt(); else -> 0xFFdde0e5.toInt() }
    val barText = legend
    val barText2 = when { oceanDrive -> 0xFFD0BBD9.toInt(); christmas -> 0xFFE8DAC4.toInt(); ivory -> 0xFF5E5748.toInt(); dark -> 0xFFB4B8BE.toInt(); else -> 0xFF565c64.toInt() }
    val divider = when {
        hasEditionLegends -> 0
        dark -> 0x22FFFFFF
        else -> 0x26000000
    }

    // The row separators and trackpad ring carry the edition colour.
    private val trimShadow = when { oceanDrive -> 0xFF762956.toInt(); christmas -> 0xFF712B32.toInt(); red -> 0xFF6E101B.toInt(); colour == KeyColour.BLACK_GOLD -> 0xFF8B6B2E.toInt(); gold -> 0xFF786020.toInt(); else -> 0xFF8D9197.toInt() }
    val trimHighlight = when { oceanDrive -> 0xFFF24BA8.toInt(); christmas -> 0xFFE76466.toInt(); red -> 0xFFDF4553.toInt(); colour == KeyColour.BLACK_GOLD -> 0xFFF0DCA6.toInt(); gold -> 0xFFE9D58D.toInt(); else -> 0xFFF2F4F6.toInt() }
    private val trimMid = when { oceanDrive -> 0xFFAD367F.toInt(); christmas -> 0xFFB83948.toInt(); red -> 0xFFB62532.toInt(); colour == KeyColour.BLACK_GOLD -> 0xFFD6B66A.toInt(); gold -> 0xFFBE9A47.toInt(); else -> 0xFFA9ADB3.toInt() }
    val ridgeColours = intArrayOf(trimShadow, trimHighlight, trimMid, trimHighlight, trimShadow)
    val ringTop = when { oceanDrive -> 0xFF50E6DD.toInt(); christmas -> 0xFFAFDFB9.toInt(); else -> trimHighlight }
    val ringBottom = when { oceanDrive -> 0xFF247D85.toInt(); christmas -> 0xFF49785B.toInt(); accentedPalette -> trimShadow; else -> 0xFF70747B.toInt() }
    val indicator = when { hasEditionLegends -> ringTop; red -> trimHighlight; colour == KeyColour.BLACK_GOLD -> trimMid; ivory -> 0xFF786020.toInt(); else -> 0xFF2F8FE8.toInt() }
    val selection = when { oceanDrive -> 0xFF73366D.toInt(); christmas -> 0xFF8B2738.toInt(); red -> 0xFF9D1C2C.toInt(); gold -> 0xFF786020.toInt(); else -> 0xFF2F8FE8.toInt() }
    val voiceGlow = when { oceanDrive -> 0xFFFF8A65.toInt(); christmas -> trimHighlight; else -> 0xFF5CF29A.toInt() }
}
