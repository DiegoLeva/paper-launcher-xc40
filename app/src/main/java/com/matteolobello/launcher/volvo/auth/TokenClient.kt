package com.matteolobello.launcher.volvo.auth

import com.matteolobello.launcher.volvo.VolvoConstants
import com.matteolobello.launcher.volvo.data.KeyValueStore
import com.matteolobello.launcher.volvo.data.VolvoConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

/** Come inviare client ID e secret all'endpoint token. */
enum class ClientAuthMode { BASIC, BODY }

/**
 * Chiamate all'endpoint token di Keycloak: scambio del codice e refresh.
 *
 * Si parte con l'header `Authorization: Basic`. Se Keycloak risponde `401 invalid_client`
 * si riprova una volta con `client_id` e `client_secret` nel corpo, e si ricorda la variante
 * che funziona in [modeStore].
 */
class TokenClient(
    private val http: OkHttpClient,
    private val modeStore: KeyValueStore,
    private val tokenUrl: String = VolvoConstants.TOKEN_URL,
) {

    suspend fun exchangeCode(config: VolvoConfig, code: String, codeVerifier: String): TokenResponse =
        post(
            config,
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to config.redirectUri,
                "code_verifier" to codeVerifier,
            )
        )

    /** Il refresh non richiede code_verifier. La rotazione è attiva: arriva sempre un nuovo refresh token. */
    suspend fun refresh(config: VolvoConfig, refreshToken: String): TokenResponse =
        post(
            config,
            mapOf(
                "grant_type" to "refresh_token",
                "refresh_token" to refreshToken,
            )
        )

    val currentMode: ClientAuthMode
        get() = modeStore.get(KEY_MODE)?.let { runCatching { ClientAuthMode.valueOf(it) }.getOrNull() }
            ?: ClientAuthMode.BASIC

    private suspend fun post(config: VolvoConfig, params: Map<String, String>): TokenResponse =
        withContext(Dispatchers.IO) {
            val preferred = currentMode
            try {
                execute(config, params, preferred)
            } catch (e: AuthException.InvalidClient) {
                val other = if (preferred == ClientAuthMode.BASIC) ClientAuthMode.BODY else ClientAuthMode.BASIC
                val response = execute(config, params, other)
                modeStore.put(KEY_MODE, other.name)
                response
            }
        }

    private fun execute(config: VolvoConfig, params: Map<String, String>, mode: ClientAuthMode): TokenResponse {
        val form = FormBody.Builder().apply {
            params.forEach { (k, v) -> add(k, v) }
            if (mode == ClientAuthMode.BODY) {
                add("client_id", config.clientId)
                add("client_secret", config.clientSecret)
            }
        }.build()

        val request = Request.Builder()
            .url(tokenUrl)
            .header("accept", "application/json")
            .apply {
                if (mode == ClientAuthMode.BASIC) {
                    header("Authorization", Credentials.basic(config.clientId, config.clientSecret))
                }
            }
            .post(form)
            .build()

        try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    return try {
                        TokenResponse.parse(body)
                    } catch (e: Exception) {
                        throw AuthException.Network(e)
                    }
                }
                val (error, description) = parseError(body)
                throw when {
                    error == "invalid_client" || (response.code == 401 && error == null) ->
                        AuthException.InvalidClient(description)
                    error == "invalid_grant" -> AuthException.SessionExpired(description)
                    else -> AuthException.OAuth(error ?: "http_${response.code}", description, response.code)
                }
            }
        } catch (e: IOException) {
            throw AuthException.Network(e)
        }
    }

    private fun parseError(body: String): Pair<String?, String?> = try {
        val o = JSONObject(body)
        o.optStringOrNull("error") to o.optStringOrNull("error_description")
    } catch (e: Exception) {
        null to null
    }

    private companion object {
        const val KEY_MODE = "token_client_auth_mode"
    }
}
