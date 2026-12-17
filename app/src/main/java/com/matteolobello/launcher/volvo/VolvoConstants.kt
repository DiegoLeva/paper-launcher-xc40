package com.matteolobello.launcher.volvo

/** Indirizzi e valori fissi delle API Volvo (Appendice B della specifica). */
object VolvoConstants {
    const val AUTH_BASE = "https://auth.volvocars.com/realms/volvocars"
    const val DISCOVERY_URL = "$AUTH_BASE/.well-known/openid-configuration"
    const val AUTHORIZATION_URL = "$AUTH_BASE/protocol/openid-connect/auth"
    const val TOKEN_URL = "$AUTH_BASE/protocol/openid-connect/token"

    const val API_BASE_URL = "https://api.volvocars.com"

    /** Deve coincidere esattamente con quello registrato sul portale, barra finale compresa. */
    const val DEFAULT_REDIRECT_URI = "https://diegoleva.github.io/paper-launcher-xc40/callback/"

    /** Schema con cui la pagina di ritorno riapre l'app: paperxc40://oauth?code=…&state=… */
    const val APP_REDIRECT_SCHEME = "paperxc40"
    const val APP_REDIRECT_HOST = "oauth"

    val DEFAULT_SCOPES: List<String> = listOf(
        "openid",
        "conve:battery_charge_level",
        "conve:brake_status",
        "conve:climatization_start_stop",
        "conve:command_accessibility",
        "conve:commands",
        "conve:connectivity_status",
        "conve:diagnostics_engine_status",
        "conve:diagnostics_workshop",
        "conve:doors_status",
        "conve:engine_start_stop",
        "conve:engine_status",
        "conve:environment",
        "conve:fuel_status",
        "conve:honk_flash",
        "conve:lock",
        "conve:lock_status",
        "conve:odometer_status",
        "conve:trip_statistics",
        "conve:tyre_status",
        "conve:unlock",
        "conve:vehicle_relation",
        "conve:warnings",
        "conve:windows_status",
        "energy:capability:read",
        "energy:state:read",
        "location:read",
    )

    val DEFAULT_SCOPE_STRING: String = DEFAULT_SCOPES.joinToString(" ")

    /** Limiti Volvo: 10.000 chiamate al giorno per API key; ci fermiamo prima. */
    const val DAILY_CALL_SOFT_LIMIT = 8_000

    /** Limite Volvo: 10 comandi al minuto. */
    const val COMMANDS_PER_MINUTE = 10
}
