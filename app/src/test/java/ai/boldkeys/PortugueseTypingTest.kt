package ai.boldkeys

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class PortugueseTypingTest {
    private fun engine(language: String): SpellEngine {
        val a = RuntimeEnvironment.getApplication().assets
        fun read(name: String) = a.open(name).bufferedReader().use { it.readText() }
        return SpellEngine.fromTsv(read(Lang.wordsAsset(language)), Lang.hasAccents(language), Lang.extraAccentFold(language))
            .apply { loadFollowers(read(Lang.pairsAsset(language))) }
    }

    @Test fun eachVarietyUsesItsOwnWordTablesAndStarters() {
        val br = engine("pt-BR")
        val pt = engine("pt-PT")
        assertEquals(16000, br.size)
        assertEquals(16000, pt.size)
        assertEquals("ônibus", br.nextWords("pegar", 2).first())
        assertEquals("autocarro", pt.nextWords("apanhar", 2).first())
        assertFalse(pt.isWord("ônibus"))
        assertFalse(br.isWord("autocarro"))
        assertEquals(listOf("Eu", "Oi"), Lang.starters("pt-BR"))
        assertEquals(listOf("Eu", "Olá"), Lang.starters("pt-PT"))
    }

    @Test fun accentsAreSuggestedWithoutTreatingDistinctWordsAsIdentical() {
        for (lang in listOf("pt-BR", "pt-PT")) {
            val e = engine(lang)
            for ((raw, marked) in mapOf("voce" to "você", "aviao" to "avião", "acao" to "ação", "otimo" to "ótimo", "facil" to "fácil")) {
                assertFalse("$lang $raw", e.isWord(raw))
                assertTrue("$lang $marked", e.suggest(raw, 2).any { it.word == marked })
            }
            for (typo in listOf("nâo", "voçê", "voçês")) assertFalse("$lang $typo", e.isWord(typo))
            assertTrue(e.suggest("voce", 2).none { it.word == "voçê" })
            for (form in listOf("pais", "país", "pode", "pôde", "avó", "avô", "por", "pôr")) assertTrue("$lang $form", e.isWord(form))
            for ((key, marks) in mapOf('a' to "ãáâà", 'e' to "éê", 'i' to "í", 'o' to "õóô", 'u' to "ú", 'c' to "ç")) {
                assertTrue(Layouts.accentsFor(lang).getValue(key).startsWith(marks))
            }
            assertFalse(Lang.autoReplaces(lang))
            assertEquals("pt", Lang.whisperLanguage(lang))
        }
        assertTrue(Lang.autoReplaces("en"))
        assertTrue(Lang.autoReplaces("fr"))
        assertTrue(Lang.autoReplaces("de"))
        assertEquals("fr", Lang.whisperLanguage("fr"))
        assertFalse(SuggestionSafety.allows("CARALHO"))
        assertFalse(SuggestionSafety.allows("PORNÔ"))
    }

    @Test fun loadedLocaleTablesDoNotOfferKnownAbusiveForms() {
        val probes = mapOf("pt-BR" to listOf("viad", "viadi", "cu", "vadi", "maric"), "pt-PT" to listOf("panelei", "paneleir", "merdo", "cu", "vadi", "maric"))
        val blocked = setOf("viado", "viados", "viadinho", "viadinhos", "paneleiro", "paneleiros",
            "merdoso", "merdosos", "merdosa", "merdosas", "maricas", "vadia", "vadias", "cu", "cú", "cus", "cús", "cuzão", "cuzinho")
        for ((locale, inputs) in probes) {
            val e = engine(locale)
            for (input in inputs) {
                val offered = e.suggest(input, 2) + e.complete(input, 20)
                assertTrue("$locale/$input", offered.none { it.word in blocked })
            }
            // Matching is on whole words, not a ban on ordinary words with a similar prefix.
            assertTrue(e.complete("vid", 20).any { it.word == "vida" })
            assertTrue(e.complete("cui", 20).any { it.word == "cuidado" })
        }
    }

    @Test fun learnedEntriesAreStoredUnderDistinctLocaleIds() {
        val br = engine("pt-BR")
        val pt = engine("pt-PT")
        br.noteTyped("jardimteste", "meu", selected = true)
        assertTrue(br.isWord("jardimteste"))
        assertFalse(pt.isWord("jardimteste"))
        assertNotEquals(Lang.learnedName("pt-BR"), Lang.learnedName("pt-PT"))
        assertEquals("learned.tsv", Lang.learnedName("en"))
        assertEquals("learned_fr.tsv", Lang.learnedName("fr"))
    }
}
