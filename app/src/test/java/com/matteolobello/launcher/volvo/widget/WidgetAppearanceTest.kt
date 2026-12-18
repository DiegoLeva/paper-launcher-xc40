package com.matteolobello.launcher.volvo.widget

import com.matteolobello.launcher.volvo.InMemoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WidgetAppearanceTest {

    private fun assertClose(expectedHex: String, actual: Int, tolerance: Int = 4) {
        val expected = WidgetPalette.parseHex(expectedHex)!!
        for (shift in listOf(16, 8, 0)) {
            val e = (expected shr shift) and 0xFF
            val a = (actual shr shift) and 0xFF
            assertTrue("$expectedHex vs ${WidgetPalette.toHex(actual)}", abs(e - a) <= tolerance)
        }
    }

    @Test
    fun `codici esadecimali`() {
        assertEquals(0xFFC73833.toInt(), WidgetPalette.parseHex("#C73833"))
        assertEquals(0xFFC73833.toInt(), WidgetPalette.parseHex("c73833"))
        assertEquals(0xFFC73833.toInt(), WidgetPalette.parseHex("  #c73833 "))
        assertNull(WidgetPalette.parseHex("#C7383"))
        assertNull(WidgetPalette.parseHex("#C7383Z"))
        assertNull(WidgetPalette.parseHex(""))
        assertEquals("#191816", WidgetPalette.toHex(0xFF191816.toInt()))
    }

    @Test
    fun `colori derivati uguali a quelli misurati sulla home`() {
        val p = WidgetPalette.DEFAULT
        assertTrue(p.isDark)
        assertEquals(WidgetPalette.WHITE, p.ink)
        assertClose("#94866D", p.muted)
        assertClose("#E6DECD", p.strong, tolerance = 6)
        assertClose("#373532", p.empty)
    }

    @Test
    fun `fondo chiaro usa icone scure`() {
        val carta = WidgetPresets.all.first { it.name == "Carta" }.palette
        assertFalse(carta.isDark)
        assertEquals(WidgetPalette.NEAR_BLACK, carta.ink)
    }

    @Test
    fun `stile e colori si salvano e si rileggono`() {
        val store = WidgetAppearanceStore(InMemoryStore())
        assertEquals(WidgetAppearance(), store.load())

        val custom = WidgetAppearance(
            WidgetStyle.STRUMENTI,
            WidgetPalette.DEFAULT.with(ColorRole.ACCENT, 0xFF4FA3D9.toInt()).with(ColorRole.BACKGROUND, 0xFF000000.toInt()),
        )
        store.save(custom)
        assertEquals(custom, store.load())
    }

    @Test
    fun `valori rovinati tornano a quelli di base`() {
        val mem = InMemoryStore()
        mem.put(WidgetAppearanceStore.K_STYLE, "9")
        mem.put(WidgetAppearanceStore.K_TEXT, "rosso")
        val loaded = WidgetAppearanceStore(mem).load()
        assertEquals(WidgetStyle.MANIFESTO, loaded.style)
        assertEquals(WidgetPalette.DEFAULT.text, loaded.palette.text)
    }

    @Test
    fun `numeri degli stili`() {
        assertEquals(WidgetStyle.TESSERE, WidgetStyle.fromNumber(2))
        assertEquals(WidgetStyle.MANIFESTO, WidgetStyle.fromNumber(null))
        assertEquals(listOf(1, 2, 3), WidgetStyle.entries.map { it.number })
    }
}
