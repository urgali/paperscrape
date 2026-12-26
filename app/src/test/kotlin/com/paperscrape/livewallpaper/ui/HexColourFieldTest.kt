package com.paperscrape.livewallpaper.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The colour picker's *Hex* field moves the colour on six hexadecimal digits and on nothing else (decision 159). */
class HexColourFieldTest {
    @Test
    fun `six hexadecimal digits are a colour, with or without the hash`() {
        assertEquals(0xFF00FF7F.toInt(), parseHexColor("#00ff7F"))
        assertEquals(0xFFABCDEF.toInt(), parseHexColor(" ABCDEF "))
        assertEquals(0xFF000000.toInt(), parseHexColor("#000000"))
        assertEquals(0xFFFFFFFF.toInt(), parseHexColor("#FFFFFF"))
        assertEquals("#12AB9F", colorToHex(parseHexColor("#12ab9f")!!))
    }

    @Test
    fun `a sign, a missing or a seventh digit, or a letter past F is no colour`() {
        for (text in listOf("#-00001", "#+FFFFF", "-FFFFF", "#FFFFF", "#FFFFFFF", "#GGGGGG", "#12 456", "", "#")) {
            assertNull(text, parseHexColor(text))
        }
    }
}
