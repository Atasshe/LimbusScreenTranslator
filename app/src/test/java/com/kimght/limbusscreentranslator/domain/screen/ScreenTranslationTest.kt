package com.kimght.limbusscreentranslator.domain.screen

import com.kimght.limbusscreentranslator.testutil.TestZip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipFile

class ScreenTranslationTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun pairsReorderedSkillLevelsAndExpandsKeywords() {
        val english = files.newFile("english.zip")
        val portuguese = files.newFile("pt.zip")
        TestZip.write(english, listOf(
            "EN/Skills.json" to """
                {"dataList":[{"id":42,"levelList":[
                  {"level":1,"desc":"On use, gain 2 [TestBuff]."},
                  {"level":4,"desc":"On use, gain 4 [TestBuff]."}
                ]}]}
            """.trimIndent(),
            "EN/Bufs.json" to """{"dataList":[{"id":"TestBuff","name":"Resolve"}]}""",
        ))
        TestZip.write(portuguese, listOf(
            "Lang/pt/Skills.json" to """
                {"dataList":[{"id":"42","levelList":[
                  {"level":"4","desc":"Ao usar, recebe 4 de [TestBuff]."},
                  {"level":"1","desc":"Ao usar, recebe 2 de [TestBuff]."}
                ]}]}
            """.trimIndent(),
            "Lang/pt/Bufs.json" to """{"dataList":[{"id":"TestBuff","name":"Determinação"}]}""",
        ))
        val pairs = ZipFile(english).use { en ->
            ZipFile(portuguese).use { pt -> ScreenTextPacks.read(en, "EN/", pt, "Lang/pt/") }
        }
        val index = ScreenTextIndex(pairs)

        assertEquals("Ao usar, recebe 4 de Determinação.", index.match("On use, gain 4 Resolve.", emptySet())?.translation)
        assertNull(index.match("On use, gain 3 Resolve.", emptySet()))
    }

    @Test
    fun keepsWrappedBoundsAndVisibleNumber() {
        val index = ScreenTextIndex(listOf(
            ScreenTextPair("Collect {0} tokens to advance.", "Colete {0} fichas para avançar.", "task"),
        ))
        val first = ScreenOcrLine("Collect 14 tokens", ScreenRect(90, 180, 240, 197))
        val second = ScreenOcrLine("to advance.", ScreenRect(90, 204, 190, 221))
        val button = ScreenOcrLine("Unrelated Button", ScreenRect(80, 330, 255, 350))

        val labels = ScreenTextLayout.translate(listOf(first, second, button), index)

        assertEquals(1, labels.size)
        assertEquals("Colete 14 fichas para avançar.", labels.single().text)
        assertEquals(ScreenRect(90, 180, 240, 221), labels.single().bounds)
    }

    @Test
    fun disambiguatesExactPhraseWithNearbyTitle() {
        val index = ScreenTextIndex(listOf(
            ScreenTextPair("Use the charge.", "Use a carga.", "device"),
            ScreenTextPair("Use the charge.", "Use a investida.", "skill"),
            ScreenTextPair("Heavy tackle", "Encontrão forte", "skill"),
        ))
        assertNull(index.match("Use the charge.", emptySet()))

        val lines = listOf(
            ScreenOcrLine("Heavy tackle", ScreenRect(80, 30, 190, 48)),
            ScreenOcrLine("Use the charge.", ScreenRect(80, 85, 207, 103)),
        )
        val labels = ScreenTextLayout.translate(lines, index)
        assertEquals(setOf("Encontrão forte", "Use a investida."), labels.map { it.text }.toSet())
    }

    @Test
    fun readsJoinedWordsAndDistinguishesHeadingFromBullet() {
        val index = ScreenTextIndex(listOf(
            ScreenTextPair("Try the lower route", "Tente a rota inferior", "directions"),
            ScreenTextPair("Supplies", "Suprimentos", "menu"),
            ScreenTextPair("- Supplies", "- Estoque", "tooltip"),
        ))

        assertEquals("Tente a rota inferior", index.match("Trythelowerroutc", emptySet())?.translation)
        assertEquals("Suprimentos", index.match("Supplies", emptySet())?.translation)
    }

    @Test
    fun storyPanelDoesNotJumpWhenBlinkingIndicatorChangesOcrBounds() {
        val original = "Thank you kindly. Starting now, you all will be given a maximum of 12 hours to partake in sleep and rest; the duration is subject to change. Have a good night."
        val translation = "Muito obrigada. A partir de agora, vocês terão até 12 horas para dormir e descansar. Boa noite."
        val index = ScreenTextIndex(listOf(
            ScreenTextPair(original, translation, "storydata/test.json", true),
            ScreenTextPair("Good morning, everyone.", "Bom dia a todos.", "storydata/test.json", true),
        ))
        val first = ScreenOcrLine("Thank you kindly. Starting now, you all will be given a maximum of 12 hours to partake in sleep and", ScreenRect(300, 579, 1220, 600))
        val second = ScreenOcrLine("rest; the duration is subject to change. Have a good night.", ScreenRect(300, 607, 844, 628))
        val blink = second.copy(text = second.text + " 1", bounds = ScreenRect(300, 601, 875, 635))

        val hidden = ScreenTextLayout.translate(listOf(first, second), index, 1536, 709).single()
        val shown = ScreenTextLayout.translate(listOf(first, blink), index, 1536, 709).single()
        assertEquals(hidden, shown)
        assertEquals(translation, shown.text)
        assertEquals(true, shown.story)
        assertEquals(false, shown.centered)

        val next = ScreenOcrLine("Good morning, everyone.", ScreenRect(300, 579, 560, 600))
        assertEquals("Bom dia a todos.", ScreenTextLayout.translate(listOf(next), index, 1536, 709).single().text)
        assertEquals(emptyList<ScreenReplacement>(), ScreenTextLayout.translate(emptyList(), index, 1536, 709))
    }

    @Test
    fun rightAlignedTutorialAndLeftAlignedSkillKeepTheirAlignment() {
        val index = ScreenTextIndex(listOf(
            ScreenTextPair("Select an identity to change the current team configuration.", "Selecione uma identidade para mudar a configuração da equipe.", "tutorial"),
            ScreenTextPair("On Use gain 4 Resolve.", "Ao usar, ganha 4 de Determinação.", "skill"),
        ))
        val tutorial = listOf(
            ScreenOcrLine("Select an identity to", ScreenRect(805, 129, 1167, 150)),
            ScreenOcrLine("change the current", ScreenRect(830, 158, 1167, 179)),
            ScreenOcrLine("team configuration.", ScreenRect(820, 188, 1167, 209)),
        )
        val result = ScreenTextLayout.translate(tutorial, index, 1536, 709).single()
        assertEquals(true, result.rightAligned)
        assertEquals(ScreenRect(805, 129, 1167, 209), result.bounds)

        // Right fragment sits slightly higher, just as when a coloured status icon divides a skill row.
        val skill = listOf(
            ScreenOcrLine("Resolve.", ScreenRect(995, 480, 1075, 501)),
            ScreenOcrLine("On Use gain 4", ScreenRect(794, 483, 971, 504)),
        )
        val joined = ScreenTextLayout.translate(skill, index, 1536, 709).single()
        assertEquals("Ao usar, ganha 4 de Determinação.", joined.text)
        assertEquals(ScreenRect(794, 480, 1075, 504), joined.bounds)
    }

    @Test
    fun doesNotStripNumericTailOutsideStory() {
        val index = ScreenTextIndex(listOf(
            ScreenTextPair("Damage. 2", "Dano. 2", "skill"),
            ScreenTextPair("Damage.", "Dano.", "storydata/test.json", true),
        ))
        val source = ScreenOcrLine("Damage. 2", ScreenRect(794, 480, 980, 500))
        assertEquals("Dano. 2", ScreenTextLayout.translate(listOf(source), index, 1536, 709).single().text)
    }
}
