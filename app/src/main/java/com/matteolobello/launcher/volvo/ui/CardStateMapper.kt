package com.matteolobello.launcher.volvo.ui

import com.matteolobello.launcher.volvo.api.InvokeStatusMapper
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.data.Endpoint
import com.matteolobello.launcher.volvo.data.EnergyState
import com.matteolobello.launcher.volvo.data.Measured
import com.matteolobello.launcher.volvo.data.RefreshOutcome
import com.matteolobello.launcher.volvo.data.SectionStatus
import com.matteolobello.launcher.volvo.data.StatusGroup
import com.matteolobello.launcher.volvo.data.VehicleSnapshot
import kotlin.math.roundToInt

/**
 * Dai dati dell'auto a ciò che mostra il riquadro. Nessuna dipendenza da Android: si prova
 * con test JVM.
 */
object CardStateMapper {

    /** Oltre un'ora l'orario dell'ultimo aggiornamento diventa ambra. */
    const val STALE_AFTER_MILLIS = 60 * 60 * 1000L

    fun map(input: CardInput): CardUi {
        val snap = input.snapshot
        val commands = commands(input)

        if (!input.configComplete) {
            return messageCard(
                HeaderUi("Volvo", null, null, null, false),
                Notice("Collega la tua Volvo", Level.UNKNOWN, NoticeAction.OPEN_SETTINGS, "Configura"),
                commands,
            )
        }

        val header = header(input)
        val notice = notice(input)

        if (snap.isEmpty) {
            val loading = input.auth == AuthKind.LOGGED_IN &&
                (input.refreshing || input.lastOutcome == null || input.lastOutcome is RefreshOutcome.AlreadyRunning)
            if (loading && notice == null) {
                return messageCard(header, null, commands).copy(mode = CardMode.SKELETON)
            }
            val empty = notice ?: if (input.lastOutcome is RefreshOutcome.Updated) {
                Notice("Volvo non ha restituito dati: controlla API key e scope", Level.WARN,
                    NoticeAction.OPEN_SETTINGS, "Impostazioni")
            } else {
                Notice("Nessun dato dell'auto", Level.UNKNOWN, NoticeAction.REFRESH, "Aggiorna")
            }
            return messageCard(header, empty, commands)
        }

        val (battery, fuel) = energy(input)
        return CardUi(
            mode = CardMode.CONTENT,
            header = header,
            locked = snap.doors?.isLocked,
            imageUrl = snap.details?.exteriorImageUrl,
            battery = battery,
            fuel = fuel,
            statuses = listOf(doors(input), windows(input), tyres(input), lights(input), service(input), fluids(input)),
            location = location(input),
            detailsText = details(snap),
            notice = notice,
            commands = commands,
        )
    }

    private fun messageCard(header: HeaderUi, notice: Notice?, commands: CommandsUi) = CardUi(
        mode = CardMode.MESSAGE,
        header = header,
        locked = null,
        imageUrl = null,
        battery = null,
        fuel = null,
        statuses = emptyList(),
        location = null,
        detailsText = null,
        notice = notice,
        commands = commands.copy(primary = emptyList(), overflow = emptyList()),
    )

    // --- intestazione e avvisi ---

    private fun header(input: CardInput): HeaderUi {
        val snap = input.snapshot
        val access = snap.commandAccessibility
        val reachable = when (access?.availabilityStatus?.uppercase()) {
            "AVAILABLE" -> true
            "UNAVAILABLE" -> false
            else -> null
        }
        val subtitle = when {
            reachable == false -> InvokeStatusMapper.unavailableReason(access?.unavailableReason)
            snap.engineStatus?.value.equals("RUNNING", ignoreCase = true) -> "Motore acceso"
            else -> null
        }
        val last = snap.lastFastUpdateMillis
        val updated = when {
            last != null -> Formats.updated(input.nowMillis, last, input.zone)
            input.refreshing -> "aggiornamento…"
            else -> null
        }
        return HeaderUi(
            title = snap.details?.model?.takeIf { it.isNotBlank() } ?: "Volvo",
            reachable = reachable,
            subtitle = subtitle,
            updatedText = updated,
            updatedStale = last != null && input.nowMillis - last > STALE_AFTER_MILLIS,
        )
    }

    private fun notice(input: CardInput): Notice? {
        val outcome = input.lastOutcome
        return when {
            input.auth == AuthKind.SESSION_EXPIRED || outcome is RefreshOutcome.AuthRequired ->
                Notice("Sessione Volvo scaduta", Level.WARN, NoticeAction.LOGIN, "Accedi di nuovo")
            input.auth == AuthKind.LOGGED_OUT ->
                Notice("Non collegato a Volvo ID", Level.WARN, NoticeAction.LOGIN, "Accedi")
            input.auth == AuthKind.NOT_CONFIGURED ->
                Notice("Collega la tua Volvo", Level.UNKNOWN, NoticeAction.OPEN_SETTINGS, "Configura")
            outcome is RefreshOutcome.NeedsVehicleSelection ->
                Notice("${outcome.count} auto collegate: scegli quale mostrare", Level.WARN,
                    NoticeAction.OPEN_SETTINGS, "Scegli")
            outcome is RefreshOutcome.NoVehicles ->
                Notice("Nessuna auto collegata a questo Volvo ID", Level.WARN,
                    NoticeAction.OPEN_SETTINGS, "Impostazioni")
            input.cooldownUntilMillis != null && input.cooldownUntilMillis > input.nowMillis ->
                Notice("Troppe richieste a Volvo: riprovo dopo le ${Formats.time(input.cooldownUntilMillis, input.zone)}",
                    Level.WARN)
            input.dailyLimitReached ->
                Notice("Limite giornaliero di chiamate raggiunto: aggiornamento automatico in pausa",
                    Level.WARN, NoticeAction.REFRESH, "Aggiorna")
            outcome is RefreshOutcome.Failed ->
                Notice(notUpdated(outcome.message), Level.ERROR, NoticeAction.REFRESH, "Riprova")
            input.snapshot.hasErrors ->
                Notice(notUpdated(input.snapshot.lastErrorMessage), Level.ERROR, NoticeAction.REFRESH, "Riprova")
            else -> null
        }
    }

    private fun notUpdated(message: String?): String =
        if (message.isNullOrBlank() || message.length > 60) "Dati non aggiornati" else "Dati non aggiornati: $message"

    // --- energia ---

    private fun energy(input: CardInput): Pair<BatteryUi?, FuelUi?> {
        val snap = input.snapshot
        val details = snap.details
        val fuelType = details?.fuelType?.uppercase()
        val electricOnly = fuelType == "ELECTRIC"
        val thermalOnly = fuelType == "PETROL" || fuelType == "DIESEL"

        // Energy API solo se l'auto la supporta; altrimenti Connected Vehicle (/fuel, /statistics).
        val energy = snap.energyState
        val fuel = snap.fuel
        val stats = snap.statistics

        val energyPct = energy?.batteryChargeLevel?.takeIf { it.doubleValue != null }
        val pct = energyPct?.doubleValue ?: fuel?.batteryChargeLevel?.value
        val pctTime = if (energyPct != null) energyPct.timestampMillis else fuel?.batteryChargeLevel?.timestampMillis
        val electricKm = energy?.electricRange?.doubleValue ?: stats?.distanceToEmptyBattery?.value

        val battery = if (!thermalOnly && (pct != null || electricKm != null || details?.hasBattery == true)) {
            val chargingText = charging(energy)
            val timeText = pctTime?.let { "dato ${Formats.of(it, input.nowMillis, input.zone)}" }
            val lines = listOfNotNull(
                electricKm?.let { "${Formats.integer(it)} km elettrici" },
                chargingText,
                timeText,
            )
            BatteryUi(
                percent = pct?.roundToInt()?.coerceIn(0, 100),
                valueText = pct?.let { "${it.roundToInt()}%" } ?: "—",
                lines = lines,
                electricKm = electricKm?.let { Formats.integer(it) },
                chargingText = chargingText,
                timeText = timeText,
            )
        } else null

        val litres = fuel?.fuelAmount?.value
        val tankKm = stats?.distanceToEmptyTank?.value
        val hasTankType = fuelType != null && (fuelType.contains("PETROL") || fuelType.contains("DIESEL"))
        val fuelUi = if (!electricOnly && (litres != null || tankKm != null || hasTankType)) {
            FuelUi(
                valueText = litres?.let { "${Formats.integer(it)} l" } ?: "—",
                lines = listOfNotNull(tankKm?.let { "${Formats.integer(it)} km di autonomia" }),
                litres = litres?.let { Formats.integer(it) },
                rangeKm = tankKm?.let { Formats.integer(it) },
            )
        } else null

        return battery to fuelUi
    }

    private fun charging(energy: EnergyState?): String? {
        energy ?: return null
        val status = energy.chargingStatus?.stringValue?.uppercase()
        val connection = energy.chargerConnectionStatus?.stringValue?.uppercase()
        return when (status) {
            "CHARGING" -> {
                val minutes = energy.estimatedChargingTimeToTarget?.doubleValue?.toLong()
                if (minutes != null && minutes > 0) "In carica · ${Formats.duration(minutes)}" else "In carica"
            }
            "DONE" -> "Carica completata"
            "SCHEDULED" -> "Ricarica programmata"
            "ERROR" -> "Errore di ricarica"
            else -> when (connection) {
                "CONNECTED" -> "Cavo collegato"
                "DISCONNECTED" -> "Scollegata"
                "FAULT" -> "Errore del cavo"
                else -> null
            }
        }
    }

    // --- stati ---

    private fun isKnown(value: String?) = value != null && !value.equals("UNSPECIFIED", ignoreCase = true)

    private fun dataLine(group: StatusGroup?, input: CardInput): String? =
        group?.latestTimestampMillis?.let { "Dato ${Formats.of(it, input.nowMillis, input.zone)}" }

    private fun unknown(kind: StatusKind, label: String, title: String, input: CardInput, vararg endpoints: Endpoint) =
        StatusItemUi(kind, label, "n.d.", Level.UNKNOWN, title, listOf(missingReason(input.snapshot, *endpoints)))

    private fun missingReason(snap: VehicleSnapshot, vararg endpoints: Endpoint): String {
        val statuses = endpoints.mapNotNull { snap.sections[it]?.status }
        return when {
            statuses.isNotEmpty() && statuses.all { it == SectionStatus.UNSUPPORTED } -> "Non disponibile per quest'auto"
            statuses.any { it == SectionStatus.FORBIDDEN } -> "Permesso mancante: controlla gli scope nelle impostazioni"
            statuses.any { it == SectionStatus.ERROR } -> "Dato non letto: riprova più tardi"
            else -> "Nessun dato dall'auto"
        }
    }

    private fun openWord(value: String, feminine: Boolean): String = when (value.uppercase()) {
        "OPEN" -> if (feminine) "aperta" else "aperto"
        "AJAR" -> if (feminine) "socchiusa" else "socchiuso"
        "CLOSED" -> if (feminine) "chiusa" else "chiuso"
        else -> "n.d."
    }

    private fun isOpen(value: String) = value.equals("OPEN", true) || value.equals("AJAR", true)

    private fun doors(input: CardInput): StatusItemUi {
        val label = "Porte"
        val title = "Porte e portellone"
        val doors = input.snapshot.doors ?: return unknown(StatusKind.DOORS, label, title, input, Endpoint.DOORS)
        val known = doors.openings.items.filterValues { isKnown(it.value) }
        if (known.isEmpty()) return unknown(StatusKind.DOORS, label, title, input, Endpoint.DOORS)

        val open = known.filterValues { isOpen(it.value) }
        val lines = buildList {
            doors.isLocked?.let { add(if (it) "Auto bloccata" else "Auto sbloccata") }
            known.forEach { (key, m) ->
                val (name, feminine) = DOOR_NAMES[key] ?: (key to false)
                add("$name: ${openWord(m.value, feminine)}")
            }
            dataLine(doors.openings, input)?.let { add(it) }
        }
        val value = when (open.size) {
            0 -> "chiuse"
            1 -> "1 aperta"
            else -> "${open.size} aperte"
        }
        return StatusItemUi(StatusKind.DOORS, label, value, if (open.isEmpty()) Level.OK else Level.WARN, title, lines)
    }

    private fun windows(input: CardInput): StatusItemUi {
        val label = "Finestrini"
        val title = "Finestrini e tetto"
        val group = input.snapshot.windows ?: return unknown(StatusKind.WINDOWS, label, title, input, Endpoint.WINDOWS)
        val known = group.items.filterValues { isKnown(it.value) }
        if (known.isEmpty()) return unknown(StatusKind.WINDOWS, label, title, input, Endpoint.WINDOWS)

        val open = known.filterValues { isOpen(it.value) }
        val lines = buildList {
            known.forEach { (key, m) -> add("${WINDOW_NAMES[key] ?: key}: ${openWord(m.value, feminine = false)}") }
            dataLine(group, input)?.let { add(it) }
        }
        val value = when (open.size) {
            0 -> "chiusi"
            1 -> "1 aperto"
            else -> "${open.size} aperti"
        }
        return StatusItemUi(StatusKind.WINDOWS, label, value, if (open.isEmpty()) Level.OK else Level.WARN, title, lines)
    }

    private fun tyres(input: CardInput): StatusItemUi {
        val label = "Gomme"
        val title = "Gomme"
        val group = input.snapshot.tyres ?: return unknown(StatusKind.TYRES, label, title, input, Endpoint.TYRES)
        val known = group.items.filterValues { isKnown(it.value) }
        if (known.isEmpty()) return unknown(StatusKind.TYRES, label, title, input, Endpoint.TYRES)

        fun word(v: String) = when (v.uppercase()) {
            "NO_WARNING" -> "ok"
            "VERY_LOW_PRESSURE" -> "pressione molto bassa"
            "LOW_PRESSURE" -> "pressione bassa"
            "HIGH_PRESSURE" -> "pressione alta"
            else -> "avviso"
        }
        val values = known.values.map { it.value.uppercase() }
        val (level, value) = when {
            "VERY_LOW_PRESSURE" in values -> Level.ERROR to "molto bassa"
            "LOW_PRESSURE" in values -> Level.WARN to "bassa"
            "HIGH_PRESSURE" in values -> Level.WARN to "alta"
            values.all { it == "NO_WARNING" } -> Level.OK to "ok"
            else -> Level.WARN to "avviso"
        }
        val lines = buildList {
            known.forEach { (key, m) -> add("${TYRE_NAMES[key] ?: key}: ${word(m.value)}") }
            add("Volvo segnala solo gli avvisi, non la pressione in bar")
            dataLine(group, input)?.let { add(it) }
        }
        return StatusItemUi(StatusKind.TYRES, label, value, level, title, lines)
    }

    private fun lights(input: CardInput): StatusItemUi {
        val label = "Luci"
        val title = "Luci"
        val group = input.snapshot.warnings ?: return unknown(StatusKind.LIGHTS, label, title, input, Endpoint.WARNINGS)
        val known = group.items.filterValues { isKnown(it.value) }
        if (known.isEmpty()) return unknown(StatusKind.LIGHTS, label, title, input, Endpoint.WARNINGS)

        val failures = known.filterValues { it.value.equals("FAILURE", ignoreCase = true) }
        val lines = buildList {
            if (failures.isEmpty()) {
                add("Nessuna lampadina guasta")
            } else {
                failures.keys.forEach { add("${LIGHT_NAMES[it] ?: it}: guasto") }
            }
            dataLine(group, input)?.let { add(it) }
        }
        val value = when (failures.size) {
            0 -> "ok"
            1 -> "1 guasto"
            else -> "${failures.size} guasti"
        }
        return StatusItemUi(StatusKind.LIGHTS, label, value, if (failures.isEmpty()) Level.OK else Level.WARN, title, lines)
    }

    private fun service(input: CardInput): StatusItemUi {
        val label = "Tagliando"
        val title = "Tagliando"
        val d = input.snapshot.diagnostics
            ?: return unknown(StatusKind.SERVICE, label, title, input, Endpoint.DIAGNOSTICS)
        val warning = d.serviceWarning?.value?.uppercase()
        val km = d.distanceToService?.value
        val time = d.timeToService
        val hours = d.engineHoursToService?.value
        if (!isKnown(warning) && km == null && time == null && hours == null) {
            return unknown(StatusKind.SERVICE, label, title, input, Endpoint.DIAGNOSTICS)
        }

        val level = when {
            warning == null || warning == "UNSPECIFIED" || warning == "NO_WARNING" -> Level.OK
            warning.contains("OVERDUE") -> Level.ERROR
            else -> Level.WARN
        }
        val statusLine = when {
            warning == null || warning == "UNSPECIFIED" -> null
            warning == "NO_WARNING" -> "Nessun tagliando in scadenza"
            warning.contains("OVERDUE") -> "Tagliando scaduto"
            warning.contains("ALMOST_TIME") -> "Tagliando in avvicinamento"
            warning.contains("TIME_FOR_SERVICE") -> "È ora del tagliando"
            else -> "Avviso tagliando"
        }

        val kmText = km?.let { if (it >= 0) "${Formats.integer(it)} km" else null }
        val timeText = time?.let { timeToService(it) }
        val hoursText = hours?.let { "${Formats.integer(it)} h motore" }
        val trigger = d.serviceTrigger?.value?.uppercase()
        val value = when {
            level == Level.ERROR -> "scaduto"
            trigger == "DISTANCE" && kmText != null -> kmText
            trigger == "ENGINE_HOURS" && hoursText != null -> hoursText
            else -> timeText ?: kmText ?: hoursText ?: if (level == Level.OK) "ok" else "presto"
        }
        val lines = listOfNotNull(
            statusLine,
            kmText?.let { "Mancano $it" },
            timeText?.let { "Mancano ${timeLong(time)}" },
            hoursText?.let { "Mancano $it" },
            d.serviceWarning?.timestampMillis?.let { "Dato ${Formats.of(it, input.nowMillis, input.zone)}" },
        )
        return StatusItemUi(StatusKind.SERVICE, label, value, level, title, lines)
    }

    private fun timeToService(m: Measured<Double>): String? {
        if (m.value < 0) return null
        val n = m.value.roundToInt()
        return when (m.unit?.lowercase()) {
            "months", "month" -> if (n == 1) "1 mese" else "$n mesi"
            else -> "$n gg"
        }
    }

    private fun timeLong(m: Measured<Double>): String {
        val n = m.value.roundToInt()
        return when (m.unit?.lowercase()) {
            "months", "month" -> if (n == 1) "1 mese" else "$n mesi"
            else -> if (n == 1) "1 giorno" else "$n giorni"
        }
    }

    private data class Fluid(val name: String, val short: String, val value: String)

    private fun fluids(input: CardInput): StatusItemUi {
        val label = "Liquidi"
        val title = "Liquidi"
        val snap = input.snapshot
        val engine = snap.engineDiagnostics?.items.orEmpty()
        val brakes = snap.brakes?.items.orEmpty()
        val washer = snap.diagnostics?.washerFluidLevelWarning

        // Nomi brevi: la colonna è larga circa 60dp.
        val fluids = listOfNotNull(
            engine["oilLevelWarning"]?.let { Fluid("Olio motore", "olio", it.value) },
            engine["engineCoolantLevelWarning"]?.let { Fluid("Liquido di raffreddamento", "refrig.", it.value) },
            brakes["brakeFluidLevelWarning"]?.let { Fluid("Liquido freni", "freni", it.value) },
            washer?.let { Fluid("Lavavetri", "lavavetri", it.value) },
        ).filter { isKnown(it.value) }
        if (fluids.isEmpty()) {
            return unknown(StatusKind.FLUIDS, label, title, input, Endpoint.ENGINE, Endpoint.BRAKES, Endpoint.DIAGNOSTICS)
        }

        fun levelOf(f: Fluid): Level = when (f.value.uppercase()) {
            "NO_WARNING" -> Level.OK
            "TOO_LOW" -> if (f.short == "lavavetri") Level.WARN else Level.ERROR
            else -> Level.WARN
        }
        fun wordOf(f: Fluid): String = when (f.value.uppercase()) {
            "NO_WARNING" -> "ok"
            "TOO_LOW" -> "basso"
            "TOO_HIGH" -> "troppo alto"
            "SERVICE_REQUIRED" -> "da controllare"
            else -> "avviso"
        }

        val worst = fluids.maxByOrNull { levelOf(it).ordinal }!!
        val level = levelOf(worst)
        val problems = fluids.count { levelOf(it) != Level.OK }
        val value = when {
            problems == 0 -> "ok"
            problems > 1 -> "$problems avvisi"
            else -> worst.short
        }
        val lines = fluids.map { "${it.name}: ${wordOf(it)}" }
        return StatusItemUi(StatusKind.FLUIDS, label, value, level, title, lines)
    }

    // --- posizione e dettagli ---

    private fun location(input: CardInput): LocationUi? {
        val loc = input.snapshot.location ?: return null
        return LocationUi(
            latitude = loc.latitude,
            longitude = loc.longitude,
            coordinatesText = Formats.coordinates(loc.latitude, loc.longitude),
            timeText = loc.timestampMillis?.let { "posizione ${Formats.of(it, input.nowMillis, input.zone)}" },
        )
    }

    private fun details(snap: VehicleSnapshot): String? {
        val stats = snap.statistics
        val parts = listOfNotNull(
            snap.odometer?.value?.let { "${Formats.integer(it)} km" },
            stats?.tripMeter?.value?.let { "trip ${Formats.integer(it)} km" },
            stats?.averageFuelConsumption?.value?.let { "${Formats.decimal1(it)} l/100 km" },
            stats?.averageEnergyConsumption?.value?.let { "${Formats.decimal1(it)} kWh/100 km" },
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    // --- comandi ---

    private fun commands(input: CardInput): CommandsUi {
        // Volvo elenca sempre sia avvio sia spegnimento: se ne mostra uno solo, secondo lo stato.
        val running = engineRunning(input)
        val available = input.snapshot.commandNames.orEmpty()
            .mapNotNull { VolvoCommand.fromListName(it) }
            .filterNot { (it == VolvoCommand.ENGINE_STOP && !running) || (it == VolvoCommand.ENGINE_START && running) }
            .toSet()
        val climateActive = input.climateStartedAtMillis != null
        val primary = buildList {
            if (VolvoCommand.LOCK in available) add(VolvoCommand.LOCK)
            if (VolvoCommand.UNLOCK in available) add(VolvoCommand.UNLOCK)
            when {
                climateActive && VolvoCommand.CLIMATIZATION_STOP in available -> add(VolvoCommand.CLIMATIZATION_STOP)
                VolvoCommand.CLIMATIZATION_START in available -> add(VolvoCommand.CLIMATIZATION_START)
            }
            if (VolvoCommand.FLASH in available) add(VolvoCommand.FLASH)
        }
        val overflow = OVERFLOW_ORDER.filter { it in available }
        return CommandsUi(
            primary = primary,
            overflow = overflow,
            climateText = input.climateStartedAtMillis?.let { "Clima avviato alle ${Formats.time(it, input.zone)}" },
            enabled = input.auth == AuthKind.LOGGED_IN,
            waitSeconds = input.commandWaitSeconds,
        )
    }

    /**
     * Il motore gira se l'auto lo dice con un dato recente, oppure se l'avvio è partito da qui e
     * la durata scelta non è finita (e l'auto non ha detto «spento» dopo l'avvio). Uno stato
     * «acceso» vecchio non conta: l'avvio a distanza si spegne da solo dopo al massimo 15 minuti.
     */
    internal fun engineRunning(input: CardInput): Boolean {
        val status = input.snapshot.engineStatus
        val value = status?.value?.uppercase()
        val at = status?.timestampMillis
        val started = input.engineStartedAtMillis
        val until = input.engineRunningUntilMillis
        if (started != null && until != null && until > input.nowMillis) {
            val stoppedAfterStart = value == "STOPPED" && at != null && at > started + ENGINE_REPORT_GRACE_MILLIS
            return !stoppedAfterStart
        }
        return value == "RUNNING" && (at == null || input.nowMillis - at < ENGINE_RUNNING_TRUST_MILLIS)
    }

    private const val ENGINE_RUNNING_TRUST_MILLIS = 20 * 60 * 1000L
    private const val ENGINE_REPORT_GRACE_MILLIS = 30 * 1000L

    private val OVERFLOW_ORDER = listOf(
        VolvoCommand.HONK,
        VolvoCommand.HONK_AND_FLASH,
        VolvoCommand.LOCK_REDUCED_GUARD,
        VolvoCommand.ENGINE_START,
        VolvoCommand.ENGINE_STOP,
    )

    // --- nomi in italiano ---

    /** Nome e genere (true = femminile) per «aperta/aperto». */
    private val DOOR_NAMES = mapOf(
        "frontLeftDoor" to ("Portiera anteriore sinistra" to true),
        "frontRightDoor" to ("Portiera anteriore destra" to true),
        "rearLeftDoor" to ("Portiera posteriore sinistra" to true),
        "rearRightDoor" to ("Portiera posteriore destra" to true),
        "hood" to ("Cofano" to false),
        "tailgate" to ("Portellone" to false),
        "tankLid" to ("Sportello carburante" to false),
    )

    private val WINDOW_NAMES = mapOf(
        "frontLeftWindow" to "Finestrino anteriore sinistro",
        "frontRightWindow" to "Finestrino anteriore destro",
        "rearLeftWindow" to "Finestrino posteriore sinistro",
        "rearRightWindow" to "Finestrino posteriore destro",
        "sunroof" to "Tetto apribile",
    )

    private val TYRE_NAMES = mapOf(
        "frontLeft" to "Anteriore sinistra",
        "frontRight" to "Anteriore destra",
        "rearLeft" to "Posteriore sinistra",
        "rearRight" to "Posteriore destra",
    )

    private val LIGHT_NAMES = mapOf(
        "brakeLightCenterWarning" to "Luce stop centrale",
        "brakeLightLeftWarning" to "Luce stop sinistra",
        "brakeLightRightWarning" to "Luce stop destra",
        "fogLightFrontWarning" to "Fendinebbia",
        "fogLightRearWarning" to "Retronebbia",
        "positionLightFrontLeftWarning" to "Luce di posizione anteriore sinistra",
        "positionLightFrontRightWarning" to "Luce di posizione anteriore destra",
        "positionLightRearLeftWarning" to "Luce di posizione posteriore sinistra",
        "positionLightRearRightWarning" to "Luce di posizione posteriore destra",
        "highBeamLeftWarning" to "Abbagliante sinistro",
        "highBeamRightWarning" to "Abbagliante destro",
        "lowBeamLeftWarning" to "Anabbagliante sinistro",
        "lowBeamRightWarning" to "Anabbagliante destro",
        "daytimeRunningLightLeftWarning" to "Luce diurna sinistra",
        "daytimeRunningLightRightWarning" to "Luce diurna destra",
        "turnIndicationFrontLeftWarning" to "Freccia anteriore sinistra",
        "turnIndicationFrontRightWarning" to "Freccia anteriore destra",
        "turnIndicationRearLeftWarning" to "Freccia posteriore sinistra",
        "turnIndicationRearRightWarning" to "Freccia posteriore destra",
        "registrationPlateLightWarning" to "Luce targa",
        "sideMarkLightsWarning" to "Luci di ingombro laterali",
        "hazardLightsWarning" to "Luci di emergenza",
        "reverseLightsWarning" to "Luci di retromarcia",
    )
}
