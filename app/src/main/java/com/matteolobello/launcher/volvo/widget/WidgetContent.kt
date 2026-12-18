package com.matteolobello.launcher.volvo.widget

import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.ui.CardInput
import com.matteolobello.launcher.volvo.ui.CardMode
import com.matteolobello.launcher.volvo.ui.CardStateMapper
import com.matteolobello.launcher.volvo.ui.CommandLabels
import com.matteolobello.launcher.volvo.ui.Formats
import com.matteolobello.launcher.volvo.ui.Level
import com.matteolobello.launcher.volvo.ui.NoticeAction
import com.matteolobello.launcher.volvo.ui.StatusKind
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Icone «bare» del widget: tratti bianchi, nessun cerchio o sfondo. */
enum class WidgetIcon {
    LOCK, UNLOCK, CLIMA, STOP, LUCI, ALTRO, HORN, SHIELD, ENGINE,
    DOOR, WINDOW, TYRE, BULB, WRENCH, DROP, PIN, REFRESH,
}

data class WidgetEnergy(
    val label: String,
    val value: String,
    val unit: String,
    /** «37 KM ELETTRICI», «520 KM AUTONOMIA». */
    val caption: String?,
    /** Solo batteria: per la barra a blocchetti. */
    val percent: Int? = null,
    /** «CAVO COLLEGATO», «IN CARICA · 1 H 10». */
    val status: String? = null,
    /** «DATO DELLE 07:55». */
    val time: String? = null,
    /** Valore breve per lo stile 3: «37 KM», «520 KM». */
    val rangeShort: String? = null,
)

data class WidgetStatus(
    val kind: StatusKind,
    val label: String,
    val value: String,
    val level: Level,
    val icon: WidgetIcon,
)

data class WidgetLocation(
    val title: String,
    val subtitle: String?,
    val latitude: Double,
    val longitude: Double,
)

/** Un pulsante del widget: [command] null è «ALTRO» (tutti i comandi, aggiorna, aspetto). */
data class WidgetCommand(
    val command: VolvoCommand?,
    val label: String,
    val description: String,
    val icon: WidgetIcon,
)

data class WidgetNotice(
    val text: String,
    val actionLabel: String?,
    val action: NoticeAction,
    val level: Level,
)

data class WidgetContent(
    val mode: CardMode,
    /** «XC40»; null se Volvo non ha dato il modello. */
    val model: String?,
    val lockText: String?,
    val locked: Boolean?,
    /** «AGG. 08:30», «AGG. IERI 18:40», «AGGIORNO…». */
    val updatedText: String?,
    val updatedStale: Boolean,
    val battery: WidgetEnergy?,
    val fuel: WidgetEnergy?,
    val statuses: List<WidgetStatus>,
    val location: WidgetLocation?,
    /** «48.213 KM · TRIP 312 KM · 2,1 L/100 KM». */
    val details: String?,
    val odometer: String?,
    /** Messaggio al posto dei dati (non configurato, disconnesso, caricamento). */
    val notice: WidgetNotice?,
    /** Riga sotto l'intestazione con i dati: errore di aggiornamento, clima avviato… */
    val alert: String?,
    val alertIsWarning: Boolean,
    val commands: List<WidgetCommand>,
    val commandsEnabled: Boolean,
) {
    /** Testo per TalkBack sull'immagine del widget. */
    val accessibilitySummary: String
        get() = buildList {
            add("Volvo" + (model?.let { " $it" } ?: ""))
            lockText?.let { add(it.lowercase(IT)) }
            notice?.let { add(it.text.lowercase(IT)) }
            battery?.let { add("batteria ${it.value}${it.unit}") }
            fuel?.let { add("carburante ${it.value} ${it.unit}".trim()) }
            statuses.filter { it.level == Level.WARN || it.level == Level.ERROR }
                .forEach { add("${it.label.lowercase(IT)} ${it.value.lowercase(IT)}") }
            updatedText?.let { add(it.lowercase(IT)) }
        }.joinToString(", ")

    companion object {
        internal val IT: Locale = Locale.ITALIAN
    }
}

/** Dai dati dell'auto al contenuto del widget: tutto maiuscolo, come la home di Diego. */
object WidgetContentMapper {

    private val IT = WidgetContent.IT
    private val DAY = DateTimeFormatter.ofPattern("d/M", IT)

    private fun up(text: String?): String? = text?.uppercase(IT)

    fun map(input: CardInput, address: String? = null): WidgetContent {
        val card = CardStateMapper.map(input)
        val snap = input.snapshot

        val model = card.header.title.takeIf { !it.equals("Volvo", ignoreCase = true) }?.uppercase(IT)
        val last = snap.lastFastUpdateMillis
        val updated = when {
            input.refreshing -> "AGGIORNO…"
            last != null -> "AGG. " + shortTime(last, input)
            else -> null
        }

        val battery = card.battery?.let { b ->
            WidgetEnergy(
                label = "BATTERIA",
                value = b.percent?.toString() ?: "—",
                unit = if (b.percent != null) "%" else "",
                caption = b.electricKm?.let { "$it KM ELETTRICI" },
                percent = b.percent,
                status = up(b.chargingText),
                time = up(b.timeText),
                rangeShort = b.electricKm?.let { "$it KM" },
            )
        }
        val fuel = card.fuel?.let { f ->
            WidgetEnergy(
                label = "CARBURANTE",
                value = f.litres ?: "—",
                unit = if (f.litres != null) "L" else "",
                caption = f.rangeKm?.let { "$it KM AUTONOMIA" },
                rangeShort = f.rangeKm?.let { "$it KM" },
            )
        }

        val statuses = card.statuses.map { s ->
            WidgetStatus(s.kind, s.label.uppercase(IT), s.value.uppercase(IT), s.level, iconFor(s.kind))
        }

        val location = card.location?.let { l ->
            WidgetLocation(
                title = (address ?: l.coordinatesText).uppercase(IT),
                subtitle = up(l.timeText),
                latitude = l.latitude,
                longitude = l.longitude,
            )
        }

        val notice = when (card.mode) {
            CardMode.MESSAGE -> card.notice?.let {
                WidgetNotice(it.text.uppercase(IT), up(it.actionLabel), it.action, it.level)
            } ?: WidgetNotice("NESSUN DATO DELL'AUTO", "AGGIORNA", NoticeAction.REFRESH, Level.UNKNOWN)
            CardMode.SKELETON -> WidgetNotice("CARICAMENTO DEI DATI…", null, NoticeAction.NONE, Level.UNKNOWN)
            CardMode.CONTENT -> null
        }

        val contentNotice = if (card.mode == CardMode.CONTENT) card.notice else null
        val c = card.commands
        val (alert, alertWarning) = when {
            contentNotice != null -> contentNotice.text.uppercase(IT) to (contentNotice.level != Level.UNKNOWN)
            c.waitSeconds > 0 -> "LIMITE DI 10 COMANDI AL MINUTO: ATTENDI ${c.waitSeconds} S" to true
            c.climateText != null -> c.climateText.uppercase(IT) to false
            card.header.subtitle != null -> card.header.subtitle.uppercase(IT) to false
            else -> null to false
        }

        val commands = if (card.mode == CardMode.CONTENT) {
            c.primary.map { command(it) } + WidgetCommand(null, "ALTRO", "Altri comandi", WidgetIcon.ALTRO)
        } else emptyList()

        return WidgetContent(
            mode = card.mode,
            model = model,
            lockText = card.locked?.let { if (it) "BLOCCATA" else "SBLOCCATA" },
            locked = card.locked,
            updatedText = updated,
            updatedStale = card.header.updatedStale,
            battery = battery,
            fuel = fuel,
            statuses = statuses,
            location = location,
            details = up(card.detailsText),
            odometer = snap.odometer?.value?.let { "${Formats.integer(it)} KM" },
            notice = notice,
            alert = alert,
            alertIsWarning = alertWarning,
            commands = commands,
            commandsEnabled = c.enabled && c.waitSeconds == 0,
        )
    }

    fun command(command: VolvoCommand): WidgetCommand = WidgetCommand(
        command = command,
        label = CommandLabels.label(command).uppercase(IT),
        description = CommandLabels.description(command),
        icon = iconFor(command),
    )

    fun iconFor(command: VolvoCommand): WidgetIcon = when (command) {
        VolvoCommand.LOCK -> WidgetIcon.LOCK
        VolvoCommand.UNLOCK -> WidgetIcon.UNLOCK
        VolvoCommand.CLIMATIZATION_START -> WidgetIcon.CLIMA
        VolvoCommand.CLIMATIZATION_STOP -> WidgetIcon.STOP
        VolvoCommand.FLASH -> WidgetIcon.LUCI
        VolvoCommand.HONK, VolvoCommand.HONK_AND_FLASH -> WidgetIcon.HORN
        VolvoCommand.LOCK_REDUCED_GUARD -> WidgetIcon.SHIELD
        VolvoCommand.ENGINE_START -> WidgetIcon.ENGINE
        VolvoCommand.ENGINE_STOP -> WidgetIcon.STOP
    }

    private fun iconFor(kind: StatusKind): WidgetIcon = when (kind) {
        StatusKind.DOORS -> WidgetIcon.DOOR
        StatusKind.WINDOWS -> WidgetIcon.WINDOW
        StatusKind.TYRES -> WidgetIcon.TYRE
        StatusKind.LIGHTS -> WidgetIcon.BULB
        StatusKind.SERVICE -> WidgetIcon.WRENCH
        StatusKind.FLUIDS -> WidgetIcon.DROP
    }

    /** Il widget non si ridisegna ogni minuto: orario assoluto, non «3 min fa». */
    private fun shortTime(millis: Long, input: CardInput): String {
        val then = Instant.ofEpochMilli(millis).atZone(input.zone)
        val today = Instant.ofEpochMilli(input.nowMillis).atZone(input.zone).toLocalDate()
        val time = Formats.time(millis, input.zone)
        return when (then.toLocalDate()) {
            today -> time
            today.minusDays(1) -> "IERI $time"
            else -> "${DAY.format(then)} $time"
        }
    }

    /** Dati di esempio per l'anteprima, quando l'auto non è ancora collegata. */
    fun sample(): WidgetContent = WidgetContent(
        mode = CardMode.CONTENT,
        model = "XC40",
        lockText = "BLOCCATA",
        locked = true,
        updatedText = "AGG. 08:30",
        updatedStale = false,
        battery = WidgetEnergy("BATTERIA", "86", "%", "37 KM ELETTRICI", 86, "CAVO COLLEGATO", "DATO DELLE 07:55", "37 KM"),
        fuel = WidgetEnergy("CARBURANTE", "31", "L", "520 KM AUTONOMIA", rangeShort = "520 KM"),
        statuses = listOf(
            WidgetStatus(StatusKind.DOORS, "PORTE", "CHIUSE", Level.OK, WidgetIcon.DOOR),
            WidgetStatus(StatusKind.WINDOWS, "FINESTRINI", "CHIUSI", Level.OK, WidgetIcon.WINDOW),
            WidgetStatus(StatusKind.TYRES, "GOMME", "OK", Level.OK, WidgetIcon.TYRE),
            WidgetStatus(StatusKind.LIGHTS, "LUCI", "OK", Level.OK, WidgetIcon.BULB),
            WidgetStatus(StatusKind.SERVICE, "TAGLIANDO", "21 GG", Level.WARN, WidgetIcon.WRENCH),
            WidgetStatus(StatusKind.FLUIDS, "LIQUIDI", "OK", Level.OK, WidgetIcon.DROP),
        ),
        location = WidgetLocation("PIAZZA VENEZIA, ROMA", "POSIZIONE DELLE 08:29", 41.8959, 12.4823),
        details = "48.213 KM · TRIP 312 KM · 2,1 L/100 KM",
        odometer = "48.213 KM",
        notice = null,
        alert = null,
        alertIsWarning = false,
        commands = listOf(VolvoCommand.LOCK, VolvoCommand.UNLOCK, VolvoCommand.CLIMATIZATION_START, VolvoCommand.FLASH)
            .map { command(it) } + WidgetCommand(null, "ALTRO", "Altri comandi", WidgetIcon.ALTRO),
        commandsEnabled = true,
    )
}
