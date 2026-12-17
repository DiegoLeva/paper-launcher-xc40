package com.matteolobello.launcher.volvo.api

/**
 * Comandi remoti. [apiPath] è il segmento di POST /commands/{…}, [listName] il nome che compare
 * in GET /commands. [needsDeviceAuth]: chiedono anche impronta o PIN prima dell'invio.
 */
enum class VolvoCommand(
    val apiPath: String,
    val listName: String,
    val needsDeviceAuth: Boolean = false,
) {
    LOCK("lock", "LOCK"),
    LOCK_REDUCED_GUARD("lock-reduced-guard", "LOCK_REDUCED_GUARD", needsDeviceAuth = true),
    UNLOCK("unlock", "UNLOCK", needsDeviceAuth = true),
    HONK("honk", "HONK"),
    FLASH("flash", "FLASH"),
    HONK_AND_FLASH("honk-flash", "HONK_AND_FLASH"),
    ENGINE_START("engine-start", "ENGINE_START", needsDeviceAuth = true),
    ENGINE_STOP("engine-stop", "ENGINE_STOP"),
    CLIMATIZATION_START("climatization-start", "CLIMATIZATION_START"),
    CLIMATIZATION_STOP("climatization-stop", "CLIMATIZATION_STOP");

    companion object {
        fun fromListName(name: String): VolvoCommand? =
            entries.firstOrNull { it.listName.equals(name, ignoreCase = true) }
                ?: entries.firstOrNull { it.apiPath.equals(name.replace('_', '-'), ignoreCase = true) }
    }
}

enum class CommandOutcome { DONE, PENDING, FAILED }

/** Mappatura di `invokeStatus` nei messaggi mostrati sul pulsante. */
object InvokeStatusMapper {

    private val DONE = setOf("COMPLETED", "SUCCESS")
    private val PENDING = setOf("WAITING", "RUNNING", "SENT", "DELIVERED")

    fun outcome(invokeStatus: String?): CommandOutcome {
        val s = invokeStatus?.uppercase()
        return when {
            s in DONE -> CommandOutcome.DONE
            s in PENDING -> CommandOutcome.PENDING
            else -> CommandOutcome.FAILED
        }
    }

    fun message(invokeStatus: String?): String = when (invokeStatus?.uppercase()) {
        "COMPLETED", "SUCCESS" -> "Fatto"
        "WAITING", "RUNNING", "SENT", "DELIVERED" -> "Inviato all'auto…"
        "TIMEOUT", "CAR_TIMEOUT", "DELIVERY_TIMEOUT" -> "L'auto non ha risposto"
        "VEHICLE_IN_SLEEP", "CAR_IN_SLEEP_MODE" -> "Auto in sleep"
        "CONNECTION_FAILURE" -> "Auto non raggiungibile"
        "REJECTED" -> "Rifiutato dall'auto"
        "UNABLE_TO_LOCK_DOOR_OPEN" -> "Una porta è aperta"
        "UNLOCK_TIME_FRAME_PASSED" -> "Tempo scaduto: l'auto si è richiusa"
        "NOT_SUPPORTED" -> "Non supportato"
        "NOT_ALLOWED_PRIVACY_ENABLED" -> "Modalità privacy attiva in auto"
        "NOT_ALLOWED_WRONG_USAGE_MODE" -> "Non consentito in questo stato dell'auto"
        else -> "Errore dall'auto"
    }

    /** Motivo per cui l'auto non accetta comandi (command-accessibility). */
    fun unavailableReason(reason: String?): String = when (reason?.uppercase()) {
        "NO_INTERNET" -> "Auto senza rete"
        "POWER_SAVING_MODE" -> "Auto in risparmio energetico"
        "CAR_IN_USE" -> "Auto in uso"
        else -> "Auto non disponibile"
    }
}

/** Esito di un comando, pronto per l'interfaccia. */
data class CommandResult(
    val command: VolvoCommand,
    val outcome: CommandOutcome,
    val invokeStatus: String?,
    /** Testo breve per il pulsante. */
    val text: String,
    /** Dettaglio dall'auto o dall'API (per gli errori). */
    val detail: String? = null,
    /** Sblocco: aprire entro questo momento (epoch ms), se l'auto lo indica. */
    val readyToUnlockUntilMillis: Long? = null,
    /** Limite di 10 comandi al minuto: secondi da aspettare. */
    val waitSeconds: Int? = null,
)
