package com.matteolobello.launcher.volvo.data

import com.matteolobello.launcher.volvo.VolvoConstants

enum class LoginMode { BROWSER, WEBVIEW }

/** Configurazione inserita da Diego sul telefono. Tutto cifrato nel [SecureStore]. */
data class VolvoConfig(
    val apiKey: String = "",
    val clientId: String = "",
    val clientSecret: String = "",
    val redirectUri: String = VolvoConstants.DEFAULT_REDIRECT_URI,
    val scopes: String = VolvoConstants.DEFAULT_SCOPE_STRING,
    val vin: String? = null,
    val loginMode: LoginMode = LoginMode.BROWSER,
    val backgroundRefresh: Boolean = false,
) {
    val isComplete: Boolean
        get() = apiKey.isNotBlank() && clientId.isNotBlank() && clientSecret.isNotBlank() &&
            redirectUri.isNotBlank()
}

class VolvoConfigStore(private val store: KeyValueStore) {

    fun load(): VolvoConfig = VolvoConfig(
        apiKey = store.get(K_API_KEY).orEmpty(),
        clientId = store.get(K_CLIENT_ID).orEmpty(),
        clientSecret = store.get(K_CLIENT_SECRET).orEmpty(),
        redirectUri = store.get(K_REDIRECT_URI) ?: VolvoConstants.DEFAULT_REDIRECT_URI,
        scopes = store.get(K_SCOPES) ?: VolvoConstants.DEFAULT_SCOPE_STRING,
        vin = store.get(K_VIN),
        loginMode = store.get(K_LOGIN_MODE)
            ?.let { runCatching { LoginMode.valueOf(it) }.getOrNull() } ?: LoginMode.BROWSER,
        backgroundRefresh = store.get(K_BACKGROUND) == "true",
    )

    fun save(config: VolvoConfig) {
        store.put(K_API_KEY, config.apiKey.trim())
        store.put(K_CLIENT_ID, config.clientId.trim())
        store.put(K_CLIENT_SECRET, config.clientSecret.trim())
        store.put(K_REDIRECT_URI, config.redirectUri.trim())
        store.put(K_SCOPES, config.scopes.trim().replace(Regex("\\s+"), " "))
        store.put(K_VIN, config.vin?.trim()?.takeIf { it.isNotEmpty() })
        store.put(K_LOGIN_MODE, config.loginMode.name)
        store.put(K_BACKGROUND, config.backgroundRefresh.toString())
    }

    fun setVin(vin: String?) {
        store.put(K_VIN, vin)
    }

    private companion object {
        const val K_API_KEY = "cfg_api_key"
        const val K_CLIENT_ID = "cfg_client_id"
        const val K_CLIENT_SECRET = "cfg_client_secret"
        const val K_REDIRECT_URI = "cfg_redirect_uri"
        const val K_SCOPES = "cfg_scopes"
        const val K_VIN = "cfg_vin"
        const val K_LOGIN_MODE = "cfg_login_mode"
        const val K_BACKGROUND = "cfg_background_refresh"
    }
}
