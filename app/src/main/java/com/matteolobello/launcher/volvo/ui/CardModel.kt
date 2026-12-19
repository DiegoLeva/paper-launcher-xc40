package com.matteolobello.launcher.volvo.ui

import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.data.RefreshOutcome
import com.matteolobello.launcher.volvo.data.VehicleSnapshot
import java.time.ZoneId

/** Gravità di uno stato: decide il colore (verde, ambra, rosso, grigio). */
enum class Level { OK, WARN, ERROR, UNKNOWN }

enum class CardMode {
    /** Solo intestazione e avviso (non configurato, nessun dato, disconnesso senza dati). */
    MESSAGE,
    /** Primo caricamento: blocchi grigi al posto dei dati. */
    SKELETON,
    /** Dati dell'auto. */
    CONTENT,
}

enum class AuthKind { NOT_CONFIGURED, LOGGED_OUT, SESSION_EXPIRED, LOGGED_IN }

enum class NoticeAction { NONE, OPEN_SETTINGS, LOGIN, REFRESH }

data class Notice(
    val text: String,
    val level: Level,
    val action: NoticeAction = NoticeAction.NONE,
    val actionLabel: String? = null,
)

data class HeaderUi(
    val title: String,
    /** true: auto raggiungibile (pallino verde); false: non raggiungibile; null: non si sa. */
    val reachable: Boolean?,
    val subtitle: String?,
    val updatedText: String?,
    /** Dati veloci più vecchi di un'ora: orario in ambra. */
    val updatedStale: Boolean,
)

data class BatteryUi(
    val percent: Int?,
    val valueText: String,
    /** Righe sotto la barra: km elettrici, stato di ricarica, orario del dato. */
    val lines: List<String>,
    // Le stesse informazioni separate, per il widget.
    val electricKm: String? = null,
    val chargingText: String? = null,
    val timeText: String? = null,
)

data class FuelUi(
    val valueText: String,
    val lines: List<String>,
    // Per il widget: litri e km di autonomia senza unità.
    val litres: String? = null,
    val rangeKm: String? = null,
)

enum class StatusKind { DOORS, WINDOWS, TYRES, LIGHTS, SERVICE, FLUIDS }

data class StatusItemUi(
    val kind: StatusKind,
    val label: String,
    val value: String,
    val level: Level,
    val detailTitle: String,
    val detailLines: List<String>,
)

data class LocationUi(
    val latitude: Double,
    val longitude: Double,
    /** Coordinate leggibili, finché il Geocoder non restituisce l'indirizzo. */
    val coordinatesText: String,
    val timeText: String?,
)

data class CommandsUi(
    /** Blocca, Sblocca, Clima (avvia o ferma), Luci: solo quelli elencati da GET /commands. */
    val primary: List<VolvoCommand>,
    /** Menu «…»: clacson, clacson + luci, allarme ridotto, motore. */
    val overflow: List<VolvoCommand>,
    /** «Clima avviato alle HH:MM» per 30 minuti dopo l'avvio (non è uno stato reale). */
    val climateText: String?,
    val enabled: Boolean,
    /** Limite di 10 comandi al minuto: secondi da attendere. */
    val waitSeconds: Int,
)

data class CardUi(
    val mode: CardMode,
    val header: HeaderUi,
    val locked: Boolean?,
    val imageUrl: String?,
    val battery: BatteryUi?,
    val fuel: FuelUi?,
    val statuses: List<StatusItemUi>,
    val location: LocationUi?,
    val detailsText: String?,
    val notice: Notice?,
    val commands: CommandsUi,
)

/** Tutto ciò che serve per disegnare il riquadro. */
data class CardInput(
    val configComplete: Boolean,
    val auth: AuthKind,
    val snapshot: VehicleSnapshot,
    val refreshing: Boolean,
    val lastOutcome: RefreshOutcome?,
    val nowMillis: Long,
    val climateStartedAtMillis: Long? = null,
    /** Avvio del motore inviato da questa app e accettato: quando, e fino a quando dovrebbe girare. */
    val engineStartedAtMillis: Long? = null,
    val engineRunningUntilMillis: Long? = null,
    val commandWaitSeconds: Int = 0,
    val dailyLimitReached: Boolean = false,
    val cooldownUntilMillis: Long? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
)
