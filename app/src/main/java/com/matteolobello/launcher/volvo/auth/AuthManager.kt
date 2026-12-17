package com.matteolobello.launcher.volvo.auth

import com.matteolobello.launcher.volvo.data.KeyValueStore
import com.matteolobello.launcher.volvo.data.VolvoConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.security.SecureRandom

/** Stato dell'accesso, per il riquadro e le impostazioni. */
sealed class AuthState {
    data object NotConfigured : AuthState()
    data object LoggedOut : AuthState()
    /** Refresh token scaduto o revocato: la configurazione resta, serve un nuovo accesso. */
    data object SessionExpired : AuthState()
    data class LoggedIn(val tokens: TokenSet) : AuthState()
}

/** Chi fornisce il token alle chiamate API (sostituibile nei test). */
interface AccessTokenProvider {
    suspend fun accessToken(): String

    /**
     * Dopo un 401: rinnova il token, a meno che qualcun altro l'abbia già fatto
     * (in quel caso restituisce quello nuovo senza chiamare Volvo ID).
     */
    suspend fun refreshAfterUnauthorized(rejectedToken: String): String
}

/**
 * Login OAuth2 Authorization Code con PKCE e gestione dei token.
 * Verifier, state e token sono salvati solo in [secureStore] (cifrato).
 */
class AuthManager(
    private val secureStore: KeyValueStore,
    private val configStore: VolvoConfigStore,
    private val tokenClient: TokenClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) : AccessTokenProvider {

    private val mutex = Mutex()

    private val _state = MutableStateFlow(computeState())
    val state: StateFlow<AuthState> = _state.asStateFlow()

    /** Da chiamare dopo aver modificato la configurazione. */
    fun reloadState() {
        _state.value = computeState()
    }

    /**
     * Prepara un nuovo login: genera verifier e state (validi 10 minuti) e restituisce
     * l'URL da aprire nella Custom Tab o nella WebView.
     */
    fun startLogin(): String {
        val config = configStore.load()
        if (!config.isComplete) throw AuthException.NotConfigured()

        val verifier = Pkce.generateVerifier(random)
        val state = Pkce.generateState(random)
        secureStore.put(
            KEY_PENDING_LOGIN,
            JSONObject()
                .put("verifier", verifier)
                .put("state", state)
                .put("expires_at", clock() + PENDING_LOGIN_VALIDITY_MILLIS)
                .toString()
        )
        return buildAuthorizationUrl(
            clientId = config.clientId,
            redirectUri = config.redirectUri,
            scopes = config.scopes,
            state = state,
            codeChallenge = Pkce.challenge(verifier),
        )
    }

    /**
     * Completa il login con i parametri del ritorno (code e state, oppure error).
     * Controlla lo state, scambia il codice e salva i token.
     */
    suspend fun completeLogin(
        code: String?,
        state: String?,
        error: String? = null,
        errorDescription: String? = null,
    ): TokenSet = mutex.withLock {
        val pending = secureStore.get(KEY_PENDING_LOGIN)?.let { runCatching { JSONObject(it) }.getOrNull() }

        if (error != null) {
            // Lo state va comunque verificato prima di dare peso all'errore.
            if (pending != null && pending.optString("state") == state) {
                secureStore.remove(KEY_PENDING_LOGIN)
            }
            throw AuthException.OAuth(error, errorDescription)
        }

        if (pending == null || code.isNullOrBlank() || state.isNullOrBlank() ||
            pending.optString("state") != state ||
            clock() > pending.optLong("expires_at")
        ) {
            throw AuthException.InvalidState()
        }
        secureStore.remove(KEY_PENDING_LOGIN)

        val config = configStore.load()
        if (!config.isComplete) throw AuthException.NotConfigured()

        val response = try {
            tokenClient.exchangeCode(config, code, pending.getString("verifier"))
        } catch (e: AuthException.SessionExpired) {
            // Per lo scambio del codice invalid_grant vuol dire codice scaduto o già usato.
            throw AuthException.OAuth("invalid_grant", "Codice di accesso non valido o scaduto: riprova")
        }
        val now = clock()
        val tokens = TokenSet.from(response, nowMillis = now, loginAtMillis = now)
        saveTokens(tokens)
        tokens
    }

    override suspend fun accessToken(): String {
        val current = currentTokensOrThrow()
        if (current.isAccessTokenValid(clock())) return current.accessToken
        return mutex.withLock {
            // Un'altra coroutine può aver già rinnovato il token mentre aspettavamo.
            val again = currentTokensOrThrow()
            if (again.isAccessTokenValid(clock())) again.accessToken else refreshLocked(again).accessToken
        }
    }

    override suspend fun refreshAfterUnauthorized(rejectedToken: String): String = mutex.withLock {
        val current = currentTokensOrThrow()
        if (current.accessToken != rejectedToken && current.isAccessTokenValid(clock())) {
            current.accessToken
        } else {
            refreshLocked(current).accessToken
        }
    }

    /** Esce: cancella i token locali (la configurazione resta). */
    fun logout() {
        secureStore.remove(KEY_TOKENS)
        secureStore.remove(KEY_PENDING_LOGIN)
        secureStore.remove(KEY_SESSION_EXPIRED)
        _state.value = computeState()
    }

    fun currentTokens(): TokenSet? = secureStore.get(KEY_TOKENS)?.let { TokenSet.fromJson(it) }

    private fun currentTokensOrThrow(): TokenSet {
        if (!configStore.load().isComplete) throw AuthException.NotConfigured()
        if (secureStore.get(KEY_SESSION_EXPIRED) == "true") throw AuthException.SessionExpired()
        return currentTokens() ?: throw AuthException.NotLoggedIn()
    }

    private suspend fun refreshLocked(current: TokenSet): TokenSet {
        val refreshToken = current.refreshToken ?: run {
            markSessionExpired()
            throw AuthException.SessionExpired()
        }
        val response = try {
            tokenClient.refresh(configStore.load(), refreshToken)
        } catch (e: AuthException.SessionExpired) {
            markSessionExpired()
            throw e
        }
        val tokens = TokenSet.from(response, nowMillis = clock(), loginAtMillis = current.loginAtMillis)
            // Rotazione attiva: se per qualche motivo non arriva un nuovo refresh token si tiene il vecchio.
            .let { if (it.refreshToken == null) it.copy(refreshToken = refreshToken) else it }
        saveTokens(tokens)
        return tokens
    }

    private fun saveTokens(tokens: TokenSet) {
        secureStore.put(KEY_TOKENS, tokens.toJson())
        secureStore.remove(KEY_SESSION_EXPIRED)
        _state.value = AuthState.LoggedIn(tokens)
    }

    private fun markSessionExpired() {
        secureStore.remove(KEY_TOKENS)
        secureStore.put(KEY_SESSION_EXPIRED, "true")
        _state.value = AuthState.SessionExpired
    }

    private fun computeState(): AuthState {
        if (!configStore.load().isComplete) return AuthState.NotConfigured
        if (secureStore.get(KEY_SESSION_EXPIRED) == "true") return AuthState.SessionExpired
        return currentTokens()?.let { AuthState.LoggedIn(it) } ?: AuthState.LoggedOut
    }

    companion object {
        const val PENDING_LOGIN_VALIDITY_MILLIS = 10 * 60 * 1000L
        private const val KEY_PENDING_LOGIN = "auth_pending_login"
        private const val KEY_TOKENS = "auth_tokens"
        private const val KEY_SESSION_EXPIRED = "auth_session_expired"
    }
}
