package com.matteolobello.launcher.volvo.widget

import android.graphics.Bitmap
import android.graphics.RectF
import com.matteolobello.launcher.volvo.data.Endpoint
import com.matteolobello.launcher.volvo.data.RefreshOutcome
import com.matteolobello.launcher.volvo.data.SectionEntry
import com.matteolobello.launcher.volvo.data.SectionStatus
import com.matteolobello.launcher.volvo.data.VehicleSnapshot
import com.matteolobello.launcher.volvo.fixtureJson
import com.matteolobello.launcher.volvo.ui.AuthKind
import com.matteolobello.launcher.volvo.ui.CardInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * Disegna i tre stili a varie misure e salva i PNG in `app/build/volvo-widget/` per
 * controllarli a occhio (con il carattere di ripiego: Bebas e Oswald arrivano sul telefono).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WidgetRenderTest {

    private val density = 2.8125f // Galaxy S25 Ultra di Diego, 450 dpi
    private val outDir = File("build/volvo-widget").apply { mkdirs() }
    private val renderer = WidgetRenderer(WidgetFonts.fallback())
    private val now = Instant.parse("2026-12-17T08:33:00Z").toEpochMilli()

    private val fixtures = listOf(
        Endpoint.DETAILS to "details.json",
        Endpoint.DOORS to "doors.json",
        Endpoint.WINDOWS to "windows.json",
        Endpoint.FUEL to "fuel.json",
        Endpoint.STATISTICS to "statistics.json",
        Endpoint.ODOMETER to "odometer.json",
        Endpoint.ENGINE_STATUS to "engine_status.json",
        Endpoint.COMMAND_ACCESSIBILITY to "command_accessibility.json",
        Endpoint.LOCATION to "location.json",
        Endpoint.TYRES to "tyres.json",
        Endpoint.WARNINGS to "warnings.json",
        Endpoint.DIAGNOSTICS to "diagnostics.json",
        Endpoint.ENGINE to "engine.json",
        Endpoint.BRAKES to "brakes.json",
        Endpoint.COMMANDS to "commands.json",
        Endpoint.ENERGY_CAPABILITIES to "energy_capabilities.json",
        Endpoint.ENERGY_STATE to "energy_state.json",
    )

    private fun fixtureContent(): WidgetContent {
        val fetched = now - 3 * 60_000L
        val snap = fixtures.fold(VehicleSnapshot()) { s, (e, f) -> s.with(e, SectionEntry(SectionStatus.OK, fixtureJson(f), fetched, fetched)) }
        val input = CardInput(true, AuthKind.LOGGED_IN, snap, false, RefreshOutcome.Updated, now, zone = ZoneOffset.UTC)
        return WidgetContentMapper.map(input, "Piazza Venezia, Roma")
    }

    private fun messageContent(): WidgetContent {
        val input = CardInput(false, AuthKind.NOT_CONFIGURED, VehicleSnapshot(), false, null, now, zone = ZoneOffset.UTC)
        return WidgetContentMapper.map(input)
    }

    private fun render(name: String, content: WidgetContent, appearance: WidgetAppearance, wDp: Int, hDp: Int): WidgetRender {
        val w = (wDp * density).roundToInt()
        val h = (hDp * density).roundToInt()
        val result = renderer.render(content, appearance, w, h, density)
        File(outDir, "$name.png").outputStream().use { result.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        checkHits(name, content, result, w, h)
        return result
    }

    private fun inside(name: String, r: RectF, w: Int, h: Int) {
        assertTrue("$name: $r fuori da ${w}x$h", r.left >= -0.5f && r.top >= -0.5f && r.right <= w + 0.5f && r.bottom <= h + 0.5f)
    }

    private fun checkHits(name: String, content: WidgetContent, r: WidgetRender, w: Int, h: Int) {
        val hits = r.hits
        if (content.notice != null) {
            assertEquals(name, content.notice!!.actionLabel != null, hits.whole)
            return
        }
        val header = hits.header
        assertNotNull("$name: intestazione", header)
        inside(name, header!!, w, h)
        assertEquals("$name: pulsanti", content.commands.size, hits.commands.size)
        hits.commands.forEach { inside(name, it, w, h) }
        val cmdTop = hits.commands.minOf { it.top }
        assertTrue("$name: intestazione sopra i comandi", header.bottom <= cmdTop + 0.5f)
        hits.location?.let { loc ->
            inside(name, loc, w, h)
            assertTrue("$name: posizione tra intestazione e comandi", loc.top >= header.bottom - 0.5f && loc.bottom <= cmdTop + 0.5f)
        }
    }

    @Test
    fun `tre stili con i dati di esempio`() {
        val sample = WidgetContentMapper.sample()
        WidgetStyle.entries.forEach { style ->
            val a = WidgetAppearance(style)
            render("${style.number}_esempio_364x470", sample, a, 364, 470)
            render("${style.number}_esempio_364x380", sample, a, 364, 380)
            render("${style.number}_esempio_364x250", sample, a, 364, 250)
            render("${style.number}_esempio_270x400", sample, a, 270, 400)
            // Riquadro 3x3 di Paper Launcher sul telefono di Diego.
            render("${style.number}_esempio_190x256", sample, a, 190, 256)
        }
    }

    @Test
    fun `tre stili con i dati di prova e i messaggi`() {
        val data = fixtureContent()
        val message = messageContent()
        WidgetStyle.entries.forEach { style ->
            val a = WidgetAppearance(style)
            render("${style.number}_prova_364x470", data, a, 364, 470)
            render("${style.number}_messaggio_364x300", message, a, 364, 300)
            render("${style.number}_messaggio_190x256", message, a, 190, 256)
        }
    }

    @Test
    fun `altezza piccola tiene i comandi interi`() {
        val sample = WidgetContentMapper.sample()
        WidgetStyle.entries.forEach { style ->
            val r = render("${style.number}_esempio_364x180", sample, WidgetAppearance(style), 364, 180)
            val bottom = r.hits.commands.maxOf { it.bottom }
            assertTrue("stile ${style.number}: comandi tagliati", bottom <= 180 * density + 0.5f)
        }
    }

    /** Immagine per l'elenco dei widget del launcher (res/drawable-nodpi/volvo_widget_preview.png). */
    @Test
    fun `anteprima per il selettore dei widget`() {
        val r = renderer.render(WidgetContentMapper.sample(), WidgetAppearance(), 600, 700, 2f)
        File(outDir, "anteprima_selettore.png").outputStream().use { r.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `temi chiaro e ardesia`() {
        val sample = WidgetContentMapper.sample()
        val carta = WidgetPresets.all.first { it.name == "Carta" }.palette
        val ardesia = WidgetPresets.all.first { it.name == "Ardesia" }.palette
        render("1_carta_364x470", sample, WidgetAppearance(WidgetStyle.MANIFESTO, carta), 364, 470)
        render("2_ardesia_364x470", sample, WidgetAppearance(WidgetStyle.TESSERE, ardesia), 364, 470)
        render("3_carta_364x470", sample, WidgetAppearance(WidgetStyle.STRUMENTI, carta), 364, 470)
    }
}
