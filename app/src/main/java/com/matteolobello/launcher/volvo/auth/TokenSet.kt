package com.matteolobello.launcher.volvo.auth

import org.json.JSONObject

/**
 * Token di Volvo ID con le scadenze già calcolate (epoch in millisecondi).
 * [refreshExpiresInSeconds] è la durata della sessione indicata da Keycloak all'ultimo rilascio:
 * sotto le 24 ore vuol dire che «Ricordami» non era spuntato.
 */
data class TokenSet(
    val accessToken: String,
    val refreshToken: String?,
    val accessExpiresAtMillis: Long,
    val refreshExpiresAtMillis: Long?,
    val refreshExpiresInSeconds: Long?,
    val loginAtMillis: Long,
) {

    /** L'access token si considera scaduto 60 secondi prima. */
    fun isAccessTokenValid(nowMillis: Long): Boolean =
        nowMillis < accessExpiresAtMillis - ACCESS_TOKEN_MARGIN_MILLIS

    /** Keycloak usa 0 per «nessuna scadenza»: in quel caso non c'è niente da segnalare. */
    val isRememberMeMissing: Boolean
        get() = refreshExpiresInSeconds != null && refreshExpiresInSeconds in 1 until ONE_DAY_SECONDS

    /** Dal giorno 170 dal login avvisiamo che a breve servirà un nuovo accesso (limite 180). */
    fun isReloginSoon(nowMillis: Long): Boolean =
        nowMillis - loginAtMillis >= RELOGIN_WARNING_DAYS * ONE_DAY_SECONDS * 1000

    fun toJson(): String = JSONObject()
        .put("access_token", accessToken)
        .put("refresh_token", refreshToken ?: JSONObject.NULL)
        .put("access_expires_at", accessExpiresAtMillis)
        .put("refresh_expires_at", refreshExpiresAtMillis ?: JSONObject.NULL)
        .put("refresh_expires_in", refreshExpiresInSeconds ?: JSONObject.NULL)
        .put("login_at", loginAtMillis)
        .toString()

    companion object {
        const val ACCESS_TOKEN_MARGIN_MILLIS = 60_000L
        const val ONE_DAY_SECONDS = 24L * 60 * 60
        const val RELOGIN_WARNING_DAYS = 170L

        fun fromJson(json: String): TokenSet? = try {
            val o = JSONObject(json)
            TokenSet(
                accessToken = o.getString("access_token"),
                refreshToken = o.optStringOrNull("refresh_token"),
                accessExpiresAtMillis = o.getLong("access_expires_at"),
                refreshExpiresAtMillis = o.optLongOrNull("refresh_expires_at"),
                refreshExpiresInSeconds = o.optLongOrNull("refresh_expires_in"),
                loginAtMillis = o.getLong("login_at"),
            )
        } catch (e: Exception) {
            null
        }

        /** Costruisce i token da una risposta dell'endpoint token. */
        fun from(response: TokenResponse, nowMillis: Long, loginAtMillis: Long): TokenSet =
            TokenSet(
                accessToken = response.accessToken,
                refreshToken = response.refreshToken,
                accessExpiresAtMillis = nowMillis + response.expiresInSeconds * 1000,
                refreshExpiresAtMillis = response.refreshExpiresInSeconds
                    ?.takeIf { it > 0 }
                    ?.let { nowMillis + it * 1000 },
                refreshExpiresInSeconds = response.refreshExpiresInSeconds,
                loginAtMillis = loginAtMillis,
            )
    }
}

/** Risposta dell'endpoint token di Keycloak. */
data class TokenResponse(
    val accessToken: String,
    val refreshToken: String?,
    val expiresInSeconds: Long,
    val refreshExpiresInSeconds: Long?,
) {
    companion object {
        fun parse(body: String): TokenResponse {
            val o = JSONObject(body)
            return TokenResponse(
                accessToken = o.getString("access_token"),
                refreshToken = o.optStringOrNull("refresh_token"),
                expiresInSeconds = o.optLong("expires_in", 300),
                refreshExpiresInSeconds = o.optLongOrNull("refresh_expires_in"),
            )
        }
    }
}

internal fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name) && !isNull(name)) optString(name).takeIf { it.isNotEmpty() } else null

internal fun JSONObject.optLongOrNull(name: String): Long? =
    if (has(name) && !isNull(name)) {
        when (val v = opt(name)) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull()
            else -> null
        }
    } else null
