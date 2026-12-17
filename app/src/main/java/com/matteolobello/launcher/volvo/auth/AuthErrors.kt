package com.matteolobello.launcher.volvo.auth

/** Errori del login e dei token. I messaggi sono pensati per essere mostrati a Diego. */
sealed class AuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** Configurazione incompleta: mancano API key, client ID o client secret. */
    class NotConfigured : AuthException("Configurazione Volvo incompleta")

    /** Nessun token salvato: serve l'accesso con Volvo ID. */
    class NotLoggedIn : AuthException("Accesso a Volvo ID necessario")

    /** Refresh token scaduto o revocato (400 invalid_grant): bisogna accedere di nuovo. */
    class SessionExpired(description: String? = null) :
        AuthException(description ?: "Sessione Volvo ID scaduta: accedi di nuovo")

    /** Client ID o secret non accettati. */
    class InvalidClient(description: String? = null) :
        AuthException(description ?: "Client ID o client secret non validi")

    /** Lo state del ritorno non corrisponde a quello inviato, o il login è troppo vecchio. */
    class InvalidState : AuthException("Accesso non valido o scaduto: riprova")

    /** Volvo ID ha risposto con un errore OAuth (per esempio access_denied). */
    class OAuth(val error: String, description: String?, val httpStatus: Int? = null) :
        AuthException(description?.takeIf { it.isNotBlank() } ?: error)

    /** Rete assente o risposta illeggibile. */
    class Network(cause: Throwable) : AuthException("Volvo ID non raggiungibile", cause)
}
