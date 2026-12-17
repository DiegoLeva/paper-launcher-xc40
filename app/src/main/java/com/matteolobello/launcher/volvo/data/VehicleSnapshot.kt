package com.matteolobello.launcher.volvo.data

import org.json.JSONObject

enum class SectionStatus {
    /** Ultima richiesta riuscita. */
    OK,
    /** 404: quest'auto non lo supporta. */
    UNSUPPORTED,
    /** 403: scope mancante o funzione non disponibile. */
    FORBIDDEN,
    /** Rete o server: restano gli ultimi dati, mostrati come «non aggiornati». */
    ERROR,
}

/** Ultima risposta di un endpoint, così com'è arrivata (VIN tolto). */
data class SectionEntry(
    val status: SectionStatus,
    val body: JSONObject?,
    val fetchedAtMillis: Long?,
    val lastAttemptMillis: Long,
    val errorMessage: String? = null,
) {
    val hasData: Boolean get() = body != null
}

/** Fotografia dell'auto: le risposte grezze per endpoint, lette con [VolvoParsers] quando servono. */
data class VehicleSnapshot(
    val sections: Map<Endpoint, SectionEntry> = emptyMap(),
) {
    private fun body(endpoint: Endpoint): JSONObject? = sections[endpoint]?.body

    private inline fun <T> parse(endpoint: Endpoint, parser: (JSONObject) -> T): T? =
        body(endpoint)?.let { runCatching { parser(it) }.getOrNull() }

    val isEmpty: Boolean get() = sections.values.none { it.hasData }

    val details: VehicleDetails? get() = parse(Endpoint.DETAILS, VolvoParsers::details)
    val doors: Doors? get() = parse(Endpoint.DOORS, VolvoParsers::doors)
    val windows: StatusGroup? get() = parse(Endpoint.WINDOWS, VolvoParsers::windows)
    val fuel: Fuel? get() = parse(Endpoint.FUEL, VolvoParsers::fuel)
    val odometer: Measured<Double>? get() = parse(Endpoint.ODOMETER, VolvoParsers::odometer)
    val statistics: Statistics? get() = parse(Endpoint.STATISTICS, VolvoParsers::statistics)
    val engineStatus: Measured<String>? get() = parse(Endpoint.ENGINE_STATUS, VolvoParsers::engineStatus)
    val engineDiagnostics: StatusGroup? get() = parse(Endpoint.ENGINE, VolvoParsers::engineDiagnostics)
    val brakes: StatusGroup? get() = parse(Endpoint.BRAKES, VolvoParsers::brakes)
    val diagnostics: Diagnostics? get() = parse(Endpoint.DIAGNOSTICS, VolvoParsers::diagnostics)
    val tyres: StatusGroup? get() = parse(Endpoint.TYRES, VolvoParsers::tyres)
    val warnings: StatusGroup? get() = parse(Endpoint.WARNINGS, VolvoParsers::warnings)
    val commandNames: List<String>? get() = parse(Endpoint.COMMANDS, VolvoParsers::commands)
    val commandAccessibility: CommandAccessibility?
        get() = parse(Endpoint.COMMAND_ACCESSIBILITY, VolvoParsers::commandAccessibility)
    val location: VehicleLocation? get() = parse(Endpoint.LOCATION, VolvoParsers::location)
    val energyCapabilities: EnergyCapabilities?
        get() = parse(Endpoint.ENERGY_CAPABILITIES, VolvoParsers::energyCapabilities)
    val energyState: EnergyState? get() = parse(Endpoint.ENERGY_STATE, VolvoParsers::energyState)

    /** Momento dell'ultimo aggiornamento riuscito dei dati veloci. */
    val lastFastUpdateMillis: Long?
        get() = sections.filterKeys { it.tier == Tier.FAST }.values.mapNotNull { it.fetchedAtMillis }.maxOrNull()

    /** Almeno un endpoint veloce ha fallito all'ultimo tentativo (si mostrano dati vecchi). */
    val hasErrors: Boolean
        get() = sections.filterKeys { it.tier == Tier.FAST }.values.any { it.status == SectionStatus.ERROR }

    val lastErrorMessage: String?
        get() = sections.values.filter { it.status == SectionStatus.ERROR }
            .maxByOrNull { it.lastAttemptMillis }?.errorMessage

    fun with(endpoint: Endpoint, entry: SectionEntry): VehicleSnapshot =
        copy(sections = sections + (endpoint to entry))

    fun toJson(): JSONObject {
        val s = JSONObject()
        sections.forEach { (endpoint, entry) ->
            s.put(endpoint.key, JSONObject().apply {
                put("status", entry.status.name)
                put("body", entry.body ?: JSONObject.NULL)
                put("fetchedAt", entry.fetchedAtMillis ?: JSONObject.NULL)
                put("lastAttempt", entry.lastAttemptMillis)
                put("error", entry.errorMessage ?: JSONObject.NULL)
            })
        }
        return JSONObject().put("version", 1).put("sections", s)
    }

    companion object {
        fun fromJson(root: JSONObject): VehicleSnapshot {
            val s = root.optJSONObject("sections") ?: return VehicleSnapshot()
            val map = LinkedHashMap<Endpoint, SectionEntry>()
            s.keys().forEach { key ->
                val endpoint = Endpoint.byKey(key) ?: return@forEach
                val o = s.optJSONObject(key) ?: return@forEach
                val status = runCatching { SectionStatus.valueOf(o.optString("status")) }.getOrNull()
                    ?: return@forEach
                map[endpoint] = SectionEntry(
                    status = status,
                    body = o.optJSONObject("body"),
                    fetchedAtMillis = if (o.isNull("fetchedAt")) null else o.optLong("fetchedAt"),
                    lastAttemptMillis = o.optLong("lastAttempt"),
                    errorMessage = if (o.isNull("error")) null else o.optString("error"),
                )
            }
            return VehicleSnapshot(map)
        }

        /**
         * Toglie il VIN da una risposta prima di salvarla: campi `vin` rimossi e ogni altra
         * occorrenza (per esempio negli `href` di /commands) sostituita da `***`.
         */
        fun sanitize(json: JSONObject, vin: String): JSONObject {
            stripVin(json)
            if (vin.isBlank()) return json
            val text = json.toString()
            return if (text.contains(vin)) JSONObject(text.replace(vin, "***")) else json
        }

        /** Toglie ricorsivamente i campi `vin`. */
        fun stripVin(json: JSONObject): JSONObject {
            json.remove("vin")
            json.keys().forEach { key ->
                when (val v = json.opt(key)) {
                    is JSONObject -> stripVin(v)
                    is org.json.JSONArray -> for (i in 0 until v.length()) v.optJSONObject(i)?.let { stripVin(it) }
                }
            }
            return json
        }
    }
}
