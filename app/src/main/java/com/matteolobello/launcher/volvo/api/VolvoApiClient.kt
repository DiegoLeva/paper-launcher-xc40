package com.matteolobello.launcher.volvo.api

import com.matteolobello.launcher.volvo.auth.AccessTokenProvider
import com.matteolobello.launcher.volvo.data.CallCounter
import com.matteolobello.launcher.volvo.data.RateLimitGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Client delle API Volvo (Connected Vehicle, Energy, Location).
 *
 * - header `accept`, `authorization: Bearer`, `vcc-api-key` su ogni richiesta;
 * - 401: un refresh e un solo nuovo tentativo;
 * - 429: pausa (Retry-After oppure 60 s) registrata in [gate];
 * - ogni richiesta inviata incrementa [counter].
 */
class VolvoApiClient(
    http: OkHttpClient,
    baseUrl: String,
    private val tokens: AccessTokenProvider,
    private val apiKey: () -> String,
    private val counter: CallCounter,
    private val gate: RateLimitGate,
) {
    private val baseUrl = baseUrl.trimEnd('/')
    private val readHttp = http
    private val commandHttp = http.newBuilder().readTimeout(COMMAND_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()

    suspend fun get(path: String): JSONObject = call("GET", path, null)

    /** Comandi: corpo vuoto, tranne engine-start. */
    suspend fun post(path: String, body: JSONObject? = null): JSONObject = call("POST", path, body)

    private suspend fun call(method: String, path: String, body: JSONObject?): JSONObject {
        gate.cooldownUntil()?.let { throw ApiException.CoolingDown(it) }

        var token = tokens.accessToken()
        var result = execute(method, path, body, token)
        if (result.code == 401) {
            token = tokens.refreshAfterUnauthorized(token)
            result = execute(method, path, body, token)
        }
        return handle(result)
    }

    private class RawResponse(val code: Int, val body: String, val retryAfter: String?)

    private suspend fun execute(method: String, path: String, body: JSONObject?, token: String): RawResponse =
        withContext(Dispatchers.IO) {
            val url = (baseUrl + path).toHttpUrl()
            val builder = Request.Builder()
                .url(url)
                .header("accept", "application/json")
                .header("authorization", "Bearer $token")
                .header("vcc-api-key", apiKey())

            if (method == "POST") {
                val bytes = body?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                builder.post(bytes.toRequestBody(JSON))
                builder.header("content-type", "application/json")
            } else {
                builder.get()
            }

            val client = if (method == "POST") commandHttp else readHttp
            counter.increment()
            try {
                client.newCall(builder.build()).execute().use { response ->
                    RawResponse(response.code, response.body?.string().orEmpty(), response.header("Retry-After"))
                }
            } catch (e: IOException) {
                throw ApiException.Network(e)
            }
        }

    private fun handle(r: RawResponse): JSONObject {
        if (r.code in 200..299) {
            return try {
                if (r.body.isBlank()) JSONObject() else JSONObject(r.body)
            } catch (e: Exception) {
                throw ApiException.Parse(e)
            }
        }
        val message = errorMessage(r.body)
        throw when (r.code) {
            400 -> ApiException.BadRequest(message)
            401 -> ApiException.Unauthorized(message)
            403 -> ApiException.Forbidden(message)
            404 -> ApiException.NotFound(message)
            429 -> {
                gate.startCooldown(r.retryAfter?.trim()?.toLongOrNull())
                ApiException.RateLimited(gate.cooldownUntil() ?: 0L)
            }
            in 500..599 -> ApiException.Server(r.code, message)
            else -> ApiException.Server(r.code, message)
        }
    }

    /** Il corpo degli errori Volvo è `{ "error": { "message", "description" } }`. */
    private fun errorMessage(body: String): String? = try {
        val error = JSONObject(body).optJSONObject("error")
        val description = error?.optString("description").orEmpty()
        val message = error?.optString("message").orEmpty()
        description.ifBlank { message }.ifBlank { null }
    } catch (e: Exception) {
        null
    }

    companion object {
        const val CONNECT_TIMEOUT_SECONDS = 15L
        const val READ_TIMEOUT_SECONDS = 30L
        const val COMMAND_READ_TIMEOUT_SECONDS = 60L
        private val JSON = "application/json".toMediaType()

        fun defaultHttpClient(debugLog: ((String) -> Unit)? = null): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .apply { if (debugLog != null) addInterceptor(RedactingLogInterceptor(debugLog)) }
                .build()
    }
}
