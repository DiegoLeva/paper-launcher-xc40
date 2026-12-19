package com.matteolobello.launcher.volvo.ui

import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.data.Endpoint
import com.matteolobello.launcher.volvo.data.RefreshOutcome
import com.matteolobello.launcher.volvo.data.SectionEntry
import com.matteolobello.launcher.volvo.data.SectionStatus
import com.matteolobello.launcher.volvo.data.VehicleSnapshot
import com.matteolobello.launcher.volvo.fixtureJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class CardStateMapperTest {

    private val now = Instant.parse("2026-12-17T08:33:00Z").toEpochMilli()
    private val utc = ZoneOffset.UTC

    private val allFixtures = listOf(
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

    private fun snapshot(
        fixtures: List<Pair<Endpoint, String>> = allFixtures,
        fetchedAt: Long = now - 3 * 60_000L,
    ): VehicleSnapshot = fixtures.fold(VehicleSnapshot()) { s, (endpoint, file) ->
        s.with(endpoint, SectionEntry(SectionStatus.OK, fixtureJson(file), fetchedAt, fetchedAt))
    }

    private fun input(
        snapshot: VehicleSnapshot = snapshot(),
        auth: AuthKind = AuthKind.LOGGED_IN,
        configComplete: Boolean = true,
        refreshing: Boolean = false,
        outcome: RefreshOutcome? = RefreshOutcome.Updated,
        climateStartedAt: Long? = null,
        waitSeconds: Int = 0,
        dailyLimit: Boolean = false,
        cooldownUntil: Long? = null,
        nowMillis: Long = now,
        engineStartedAt: Long? = null,
        engineUntil: Long? = null,
    ) = CardInput(
        configComplete = configComplete,
        auth = auth,
        snapshot = snapshot,
        refreshing = refreshing,
        lastOutcome = outcome,
        nowMillis = nowMillis,
        climateStartedAtMillis = climateStartedAt,
        engineStartedAtMillis = engineStartedAt,
        engineRunningUntilMillis = engineUntil,
        commandWaitSeconds = waitSeconds,
        dailyLimitReached = dailyLimit,
        cooldownUntilMillis = cooldownUntil,
        zone = utc,
    )

    private fun CardUi.status(kind: StatusKind) = statuses.first { it.kind == kind }

    // --- stati del riquadro ---

    @Test
    fun notConfigured_showsConnectYourVolvo() {
        val ui = CardStateMapper.map(input(configComplete = false, auth = AuthKind.NOT_CONFIGURED))
        assertEquals(CardMode.MESSAGE, ui.mode)
        assertEquals("Collega la tua Volvo", ui.notice?.text)
        assertEquals(NoticeAction.OPEN_SETTINGS, ui.notice?.action)
        assertTrue(ui.commands.primary.isEmpty())
        assertNull(ui.header.updatedText)
    }

    @Test
    fun firstLoad_showsSkeleton() {
        val ui = CardStateMapper.map(input(snapshot = VehicleSnapshot(), refreshing = true, outcome = null))
        assertEquals(CardMode.SKELETON, ui.mode)
        assertNull(ui.notice)
    }

    @Test
    fun loggedOutWithoutData_asksToLogIn() {
        val ui = CardStateMapper.map(input(snapshot = VehicleSnapshot(), auth = AuthKind.LOGGED_OUT, outcome = null))
        assertEquals(CardMode.MESSAGE, ui.mode)
        assertEquals(NoticeAction.LOGIN, ui.notice?.action)
    }

    @Test
    fun sessionExpiredWithData_keepsDataAndAsksToLogInAgain() {
        val ui = CardStateMapper.map(input(auth = AuthKind.SESSION_EXPIRED))
        assertEquals(CardMode.CONTENT, ui.mode)
        assertEquals("Accedi di nuovo", ui.notice?.actionLabel)
        assertFalse(ui.commands.enabled)
    }

    @Test
    fun failedRefresh_keepsDataWithShortError() {
        val ui = CardStateMapper.map(input(outcome = RefreshOutcome.Failed("Rete non disponibile")))
        assertEquals(CardMode.CONTENT, ui.mode)
        assertEquals("Dati non aggiornati: Rete non disponibile", ui.notice?.text)
        assertEquals(Level.ERROR, ui.notice?.level)
        assertEquals(NoticeAction.REFRESH, ui.notice?.action)
    }

    @Test
    fun dailyLimitAndCooldown_showWarnings() {
        val limit = CardStateMapper.map(input(dailyLimit = true))
        assertTrue(limit.notice!!.text.startsWith("Limite giornaliero"))
        val cooldown = CardStateMapper.map(input(cooldownUntil = now + 60_000L))
        assertEquals("Troppe richieste a Volvo: riprovo dopo le 08:34", cooldown.notice?.text)
    }

    @Test
    fun multipleVehicles_asksToChoose() {
        val ui = CardStateMapper.map(input(snapshot = VehicleSnapshot(), outcome = RefreshOutcome.NeedsVehicleSelection(2)))
        assertEquals("2 auto collegate: scegli quale mostrare", ui.notice?.text)
        assertEquals(NoticeAction.OPEN_SETTINGS, ui.notice?.action)
    }

    // --- intestazione ---

    @Test
    fun header_showsModelReachabilityAndAge() {
        val ui = CardStateMapper.map(input())
        assertEquals("XC40", ui.header.title)
        assertEquals(false, ui.header.reachable)
        assertEquals("Auto in risparmio energetico", ui.header.subtitle)
        assertEquals("aggiornato 3 min fa", ui.header.updatedText)
        assertFalse(ui.header.updatedStale)
        assertEquals(true, ui.locked)
        assertEquals("https://images.example.test/exterior.png?sig=abc", ui.imageUrl)
    }

    @Test
    fun header_dataOlderThanOneHourIsStale() {
        val old = now - 2 * 60 * 60_000L
        val ui = CardStateMapper.map(input(snapshot = snapshot(fetchedAt = old)))
        assertTrue(ui.header.updatedStale)
        assertEquals("aggiornato alle 06:33", ui.header.updatedText)
    }

    // --- energia ---

    @Test
    fun plugInHybrid_showsBatteryFromEnergyApiAndFuel() {
        val ui = CardStateMapper.map(input())
        val battery = ui.battery!!
        assertEquals(86, battery.percent)
        assertEquals("86%", battery.valueText)
        assertEquals(listOf("37 km elettrici", "Cavo collegato", "dato delle 07:55"), battery.lines)
        val fuel = ui.fuel!!
        assertEquals("31 l", fuel.valueText)
        assertEquals(listOf("520 km di autonomia"), fuel.lines)
    }

    @Test
    fun withoutEnergyApi_usesConnectedVehicleBattery() {
        val fixtures = allFixtures.filter { it.first != Endpoint.ENERGY_STATE }
        val battery = CardStateMapper.map(input(snapshot = snapshot(fixtures))).battery!!
        assertEquals("88%", battery.valueText)
        assertEquals(listOf("38 km elettrici", "dato delle 07:55"), battery.lines)
    }

    @Test
    fun electricOnly_hidesFuel() {
        val details = JSONObject().put("data", JSONObject().put("fuelType", "ELECTRIC")
            .put("descriptions", JSONObject().put("model", "EX40")))
        val snap = snapshot(listOf(Endpoint.FUEL to "fuel.json"))
            .with(Endpoint.DETAILS, SectionEntry(SectionStatus.OK, details, now, now))
        val ui = CardStateMapper.map(input(snapshot = snap))
        assertNotNull(ui.battery)
        assertNull(ui.fuel)
        assertEquals("EX40", ui.header.title)
    }

    @Test
    fun petrolOnly_hidesBattery() {
        val details = JSONObject().put("data", JSONObject().put("fuelType", "PETROL"))
        val snap = snapshot(listOf(Endpoint.FUEL to "fuel.json"))
            .with(Endpoint.DETAILS, SectionEntry(SectionStatus.OK, details, now, now))
        val ui = CardStateMapper.map(input(snapshot = snap))
        assertNull(ui.battery)
        assertNotNull(ui.fuel)
    }

    // --- stati ---

    @Test
    fun statuses_fromFixtures() {
        val ui = CardStateMapper.map(input())
        assertEquals(6, ui.statuses.size)

        val doors = ui.status(StatusKind.DOORS)
        assertEquals("2 aperte", doors.value)
        assertEquals(Level.WARN, doors.level)
        assertTrue(doors.detailLines.contains("Portellone: aperto"))
        assertTrue(doors.detailLines.contains("Portiera posteriore destra: socchiusa"))
        assertTrue(doors.detailLines.contains("Auto bloccata"))
        assertFalse(doors.detailLines.any { it.startsWith("Sportello") })

        assertEquals("1 aperto", ui.status(StatusKind.WINDOWS).value)

        val tyres = ui.status(StatusKind.TYRES)
        assertEquals(Level.WARN, tyres.level)
        assertEquals("bassa", tyres.value)
        assertTrue(tyres.detailLines.contains("Anteriore destra: pressione bassa"))

        val lights = ui.status(StatusKind.LIGHTS)
        assertEquals("1 guasto", lights.value)
        assertTrue(lights.detailLines.contains("Anabbagliante sinistro: guasto"))

        val service = ui.status(StatusKind.SERVICE)
        assertEquals(Level.WARN, service.level)
        assertEquals("21 gg", service.value)
        assertTrue(service.detailLines.contains("Mancano 1.850 km"))
        assertTrue(service.detailLines.contains("Mancano 21 giorni"))

        val fluids = ui.status(StatusKind.FLUIDS)
        assertEquals(Level.ERROR, fluids.level)
        assertEquals("refrig.", fluids.value)
        assertTrue(fluids.detailLines.contains("Olio motore: ok"))
        assertTrue(fluids.detailLines.contains("Liquido di raffreddamento: basso"))
    }

    @Test
    fun unsupportedSection_isGreyWithReason() {
        val snap = snapshot().with(Endpoint.TYRES, SectionEntry(SectionStatus.UNSUPPORTED, null, null, now))
        val tyres = CardStateMapper.map(input(snapshot = snap)).status(StatusKind.TYRES)
        assertEquals(Level.UNKNOWN, tyres.level)
        assertEquals("n.d.", tyres.value)
        assertEquals(listOf("Non disponibile per quest'auto"), tyres.detailLines)
    }

    // --- posizione e dettagli ---

    @Test
    fun locationAndDetails() {
        val ui = CardStateMapper.map(input())
        val loc = ui.location!!
        assertEquals(41.9028, loc.latitude, 1e-9)
        assertEquals(12.4964, loc.longitude, 1e-9)
        assertEquals("41.90280, 12.49640", loc.coordinatesText)
        assertEquals("posizione delle 08:29", loc.timeText)
        assertEquals("48.213 km · trip 312 km · 2,1 l/100 km · 17,4 kWh/100 km", ui.detailsText)
    }

    // --- comandi ---

    @Test
    fun commands_onlyThoseListedByTheCar() {
        val ui = CardStateMapper.map(input())
        assertEquals(
            listOf(VolvoCommand.LOCK, VolvoCommand.UNLOCK, VolvoCommand.CLIMATIZATION_START, VolvoCommand.FLASH),
            ui.commands.primary,
        )
        assertEquals(listOf(VolvoCommand.HONK_AND_FLASH, VolvoCommand.LOCK_REDUCED_GUARD), ui.commands.overflow)
        assertTrue(ui.commands.enabled)
        assertNull(ui.commands.climateText)
    }

    private fun withEngine(status: String): VehicleSnapshot = snapshot(
        allFixtures.map { (e, f) ->
            when (e) {
                Endpoint.COMMANDS -> e to "commands_engine.json"
                Endpoint.ENGINE_STATUS -> e to status
                else -> e to f
            }
        }
    )

    @Test
    fun engineStopped_hidesStopEngine_butKeepsStart() {
        val c = CardStateMapper.map(input(snapshot = withEngine("engine_status.json"))).commands
        assertTrue(VolvoCommand.ENGINE_START in c.overflow)
        assertFalse(VolvoCommand.ENGINE_STOP in c.overflow)
    }

    @Test
    fun engineRunning_showsStopEngine_andHidesStart() {
        val c = CardStateMapper.map(input(snapshot = withEngine("engine_status_running.json"))).commands
        assertTrue(VolvoCommand.ENGINE_STOP in c.overflow)
        assertFalse(VolvoCommand.ENGINE_START in c.overflow)
    }

    private fun engineCommands(c: CommandsUi) =
        c.overflow.filter { it == VolvoCommand.ENGINE_START || it == VolvoCommand.ENGINE_STOP }

    @Test
    fun engineStatusUnknown_showsOnlyStart() {
        val noStatus = snapshot(allFixtures.mapNotNull { (e, f) ->
            when (e) {
                Endpoint.ENGINE_STATUS -> null
                Endpoint.COMMANDS -> e to "commands_engine.json"
                else -> e to f
            }
        })
        assertEquals(listOf(VolvoCommand.ENGINE_START), engineCommands(CardStateMapper.map(input(snapshot = noStatus)).commands))
    }

    @Test
    fun oldRunningStatus_isIgnored() {
        // «Acceso» delle 08:30 letto due ore dopo: l'avvio a distanza si è già spento da solo.
        val c = CardStateMapper.map(input(snapshot = withEngine("engine_status_running.json"), nowMillis = now + 2 * 3_600_000L)).commands
        assertEquals(listOf(VolvoCommand.ENGINE_START), engineCommands(c))
    }

    @Test
    fun startSentFromApp_showsStop_untilItsTimeEnds() {
        // Stato del motore vecchio (spento alle 08:30), avvio inviato alle 08:32 per 10 minuti.
        val started = now - 60_000L
        val during = input(snapshot = withEngine("engine_status.json"), engineStartedAt = started, engineUntil = started + 11 * 60_000L)
        assertEquals(listOf(VolvoCommand.ENGINE_STOP), engineCommands(CardStateMapper.map(during).commands))
    }

    @Test
    fun stoppedReportedAfterStart_showsStartAgain() {
        // Avvio alle 08:20, l'auto dice «spento» alle 08:30: il motore si è fermato prima del tempo.
        val started = now - 13 * 60_000L
        val c = input(snapshot = withEngine("engine_status.json"), engineStartedAt = started, engineUntil = started + 16 * 60_000L)
        assertEquals(listOf(VolvoCommand.ENGINE_START), engineCommands(CardStateMapper.map(c).commands))
    }

    @Test
    fun climateStarted_showsStopAndTime() {
        val ui = CardStateMapper.map(input(climateStartedAt = Instant.parse("2026-12-17T08:20:00Z").toEpochMilli()))
        assertTrue(VolvoCommand.CLIMATIZATION_STOP in ui.commands.primary)
        assertFalse(VolvoCommand.CLIMATIZATION_START in ui.commands.primary)
        assertEquals("Clima avviato alle 08:20", ui.commands.climateText)
    }

    @Test
    fun commandLimit_passesWaitSeconds() {
        assertEquals(42, CardStateMapper.map(input(waitSeconds = 42)).commands.waitSeconds)
    }

    // --- formati ---

    @Test
    fun formats() {
        assertEquals("40 min", Formats.duration(40))
        assertEquals("1 h 10", Formats.duration(70))
        assertEquals("2 h", Formats.duration(120))
        assertEquals("48.213", Formats.integer(48213.0))
        assertEquals("6,1", Formats.decimal1(6.08))
        assertEquals("aggiornato ora", Formats.updated(now, now - 30_000L, utc))
        assertEquals("aggiornato ieri alle 20:00", Formats.updated(now, Instant.parse("2026-12-16T20:00:00Z").toEpochMilli(), utc))
        assertEquals("del 10/12, 09:00", Formats.of(Instant.parse("2026-12-10T09:00:00Z").toEpochMilli(), now, utc))
    }
}
