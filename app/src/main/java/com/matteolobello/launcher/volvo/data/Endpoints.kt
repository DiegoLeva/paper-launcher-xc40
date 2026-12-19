package com.matteolobello.launcher.volvo.data

/** Livelli di aggiornamento: dopo quanto tempo un dato è da richiedere di nuovo. */
enum class Tier(val maxAgeMillis: Long) {
    FAST(3 * 60 * 1000L),
    SLOW(30 * 60 * 1000L),
    DAILY(24 * 60 * 60 * 1000L),
}

private const val CV = "/connected-vehicle/v2/vehicles/{vin}"

/** Endpoint per veicolo. La chiave è usata nel file di cache. */
enum class Endpoint(val key: String, val tier: Tier, private val template: String) {
    DOORS("doors", Tier.FAST, "$CV/doors"),
    WINDOWS("windows", Tier.FAST, "$CV/windows"),
    FUEL("fuel", Tier.FAST, "$CV/fuel"),
    STATISTICS("statistics", Tier.FAST, "$CV/statistics"),
    ENGINE_STATUS("engine_status", Tier.FAST, "$CV/engine-status"),
    ODOMETER("odometer", Tier.FAST, "$CV/odometer"),
    COMMAND_ACCESSIBILITY("command_accessibility", Tier.FAST, "$CV/command-accessibility"),
    LOCATION("location", Tier.FAST, "/location/v1/vehicles/{vin}/location"),
    /** Solo se /capabilities lo dà come supportato (Classic: serve l'abbonamento Premium). */
    ENERGY_STATE("energy_state", Tier.FAST, "/energy/v2/vehicles/{vin}/state"),

    TYRES("tyres", Tier.SLOW, "$CV/tyres"),
    WARNINGS("warnings", Tier.SLOW, "$CV/warnings"),
    DIAGNOSTICS("diagnostics", Tier.SLOW, "$CV/diagnostics"),
    ENGINE("engine", Tier.SLOW, "$CV/engine"),
    BRAKES("brakes", Tier.SLOW, "$CV/brakes"),
    /** L'elenco cambia con lo stato dell'auto (per esempio Avvia/Spegni motore): non basta una volta al giorno. */
    COMMANDS("commands", Tier.SLOW, "$CV/commands"),

    DETAILS("details", Tier.DAILY, CV),
    ENERGY_CAPABILITIES("energy_capabilities", Tier.DAILY, "/energy/v2/vehicles/{vin}/capabilities"),
    VOC_SUBSCRIPTION("voc_subscription", Tier.DAILY, "/energy/v2/vehicles/{vin}/voc-subscription");

    fun path(vin: String): String = template.replace("{vin}", vin)

    companion object {
        const val VEHICLES_PATH = "/connected-vehicle/v2/vehicles"

        fun byKey(key: String): Endpoint? = entries.firstOrNull { it.key == key }
    }
}
