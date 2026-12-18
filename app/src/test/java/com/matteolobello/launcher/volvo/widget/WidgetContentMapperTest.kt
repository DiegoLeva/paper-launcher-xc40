package com.matteolobello.launcher.volvo.widget

import com.matteolobello.launcher.volvo.data.Endpoint
import com.matteolobello.launcher.volvo.data.RefreshOutcome
import com.matteolobello.launcher.volvo.data.SectionEntry
import com.matteolobello.launcher.volvo.data.SectionStatus
import com.matteolobello.launcher.volvo.data.VehicleSnapshot
import com.matteolobello.launcher.volvo.fixtureJson
import com.matteolobello.launcher.volvo.ui.AuthKind
import com.matteolobello.launcher.volvo.ui.CardInput
import com.matteolobello.launcher.volvo.ui.CardMode
import com.matteolobello.launcher.volvo.ui.Level
import com.matteolobello.launcher.volvo.ui.NoticeAction
import com.matteolobello.launcher.volvo.ui.StatusKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class WidgetContentMapperTest {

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

    private fun snapshot(fetchedAt: Long = now - 3 * 60_000L): VehicleSnapshot =
        fixtures.fold(VehicleSnapshot()) { s, (endpoint, file) ->
            s.with(endpoint, SectionEntry(SectionStatus.OK, fixtureJson(file), fetchedAt, fetchedAt))
        }

    private fun input(
        snapshot: VehicleSnapshot = snapshot(),
        auth: AuthKind = AuthKind.LOGGED_IN,
        configComplete: Boolean = true,
        refreshing: Boolean = false,
        outcome: RefreshOutcome? = RefreshOutcome.Updated,
    ) = CardInput(
        configComplete = configComplete,
        auth = auth,
        snapshot = snapshot,
        refreshing = refreshing,
        lastOutcome = outcome,
        nowMillis = now,
        zone = ZoneOffset.UTC,
    )

    @Test
    fun `dati dell'auto in maiuscolo`() {
        val c = WidgetContentMapper.map(input(), address = "Piazza Venezia, Roma")
        assertEquals(CardMode.CONTENT, c.mode)
        assertEquals("XC40", c.model)
        assertEquals("BLOCCATA", c.lockText)
        assertEquals("AGG. 08:30", c.updatedText)
        assertNull(c.notice)
        assertEquals("AUTO IN RISPARMIO ENERGETICO", c.alert)
        assertFalse(c.alertIsWarning)

        val battery = c.battery!!
        assertEquals("86", battery.value)
        assertEquals("%", battery.unit)
        assertEquals(86, battery.percent)
        assertEquals("37 KM ELETTRICI", battery.caption)
        assertEquals("CAVO COLLEGATO", battery.status)
        assertEquals("DATO DELLE 07:55", battery.time)
        assertEquals("37 KM", battery.rangeShort)

        val fuel = c.fuel!!
        assertEquals("31", fuel.value)
        assertEquals("L", fuel.unit)
        assertEquals("520 KM AUTONOMIA", fuel.caption)

        assertEquals("PIAZZA VENEZIA, ROMA", c.location?.title)
        assertTrue(c.location?.subtitle.orEmpty().startsWith("POSIZIONE"))
    }

    @Test
    fun `stati con icone e livelli`() {
        val c = WidgetContentMapper.map(input())
        assertEquals(6, c.statuses.size)
        val service = c.statuses.first { it.kind == StatusKind.SERVICE }
        assertEquals("TAGLIANDO", service.label)
        assertEquals("21 GG", service.value)
        assertEquals(Level.WARN, service.level)
        assertEquals(WidgetIcon.WRENCH, service.icon)
        assertEquals("2 APERTE", c.statuses.first { it.kind == StatusKind.DOORS }.value)
    }

    @Test
    fun `comandi con ALTRO in fondo`() {
        val c = WidgetContentMapper.map(input())
        assertTrue(c.commands.size in 1..5)
        val last = c.commands.last()
        assertNull(last.command)
        assertEquals("ALTRO", last.label)
        assertTrue(c.commands.dropLast(1).all { it.command != null && it.label == it.label.uppercase() })
        assertTrue(c.commandsEnabled)
    }

    @Test
    fun `senza indirizzo mostra le coordinate`() {
        val c = WidgetContentMapper.map(input(), address = null)
        assertTrue(c.location!!.title.contains(","))
    }

    @Test
    fun `non configurato porta alle impostazioni`() {
        val c = WidgetContentMapper.map(input(snapshot = VehicleSnapshot(), configComplete = false, auth = AuthKind.NOT_CONFIGURED))
        assertEquals(CardMode.MESSAGE, c.mode)
        assertEquals("COLLEGA LA TUA VOLVO", c.notice?.text)
        assertEquals("CONFIGURA", c.notice?.actionLabel)
        assertEquals(NoticeAction.OPEN_SETTINGS, c.notice?.action)
        assertTrue(c.commands.isEmpty())
    }

    @Test
    fun `primo caricamento`() {
        val c = WidgetContentMapper.map(input(snapshot = VehicleSnapshot(), refreshing = true, outcome = null))
        assertEquals(CardMode.SKELETON, c.mode)
        assertEquals("AGGIORNO…", c.updatedText)
        assertEquals(NoticeAction.NONE, c.notice?.action)
    }

    @Test
    fun `errore di aggiornamento resta sopra i dati`() {
        val c = WidgetContentMapper.map(input(outcome = RefreshOutcome.Failed("Rete non disponibile")))
        assertEquals(CardMode.CONTENT, c.mode)
        assertEquals("DATI NON AGGIORNATI: RETE NON DISPONIBILE", c.alert)
        assertTrue(c.alertIsWarning)
    }

    @Test
    fun `dati di ieri con la data`() {
        val c = WidgetContentMapper.map(input(snapshot = snapshot(fetchedAt = now - 20 * 3_600_000L)))
        assertEquals("AGG. IERI 12:33", c.updatedText)
        assertTrue(c.updatedStale)
    }

    @Test
    fun `descrizione per TalkBack`() {
        val summary = WidgetContentMapper.map(input()).accessibilitySummary
        assertTrue(summary, summary.startsWith("Volvo XC40"))
        assertTrue(summary, summary.contains("batteria 86%"))
        assertFalse(summary, summary.contains("porte chiuse"))
    }
}
