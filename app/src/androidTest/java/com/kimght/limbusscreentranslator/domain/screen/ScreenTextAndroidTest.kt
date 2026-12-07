package com.kimght.limbusscreentranslator.domain.screen

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

// Run on an Android device/emulator: JVM tests use a different regex engine.
@RunWith(AndroidJUnit4::class)
class ScreenTextAndroidTest {
    @Test
    fun initializesIndexAndMatchesNumericPlaceholders() {
        val index = ScreenTextIndex(listOf(
            ScreenTextPair("Supplies", "Suprimentos", "menu"),
            ScreenTextPair("Collect {0} tokens to advance.", "Colete {0} fichas para avançar.", "task"),
            ScreenTextPair("Increase power by {12}%.", "Aumenta o poder em {12}%.", "skill"),
        ))

        assertEquals("Suprimentos", index.match("Supplies", emptySet())?.translation)
        assertEquals("Colete 14 fichas para avançar.", index.match("Collect 14 tokens to advance.", emptySet())?.translation)
        assertEquals("Aumenta o poder em 25%.", index.match("Increase power by 25%.", emptySet())?.translation)
        assertNull(index.match("Collect tokens to advance.", emptySet()))
    }
}
