package com.matteolobello.launcher.volvo.api

/** Errori delle API Volvo, già classificati secondo la specifica. */
sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** 401 anche dopo il refresh. */
    class Unauthorized(message: String?) : ApiException(message ?: "Accesso non autorizzato")

    /** 403: scope mancante o funzione non disponibile. Non si ripete. */
    class Forbidden(message: String?) : ApiException(message ?: "Funzione non disponibile")

    /** 404: funzione non supportata da quest'auto (o risorsa assente). */
    class NotFound(message: String?) : ApiException(message ?: "Non supportato da quest'auto")

    /** 429: limite superato, niente aggiornamenti automatici fino a [retryAtMillis]. */
    class RateLimited(val retryAtMillis: Long) : ApiException("Troppe richieste a Volvo: riprova più tardi")

    /** Pausa in corso dopo un 429: la richiesta non è nemmeno partita. */
    class CoolingDown(val retryAtMillis: Long) : ApiException("Pausa per troppe richieste")

    /** 400: richiesta non accettata. */
    class BadRequest(message: String?) : ApiException(message ?: "Richiesta non accettata")

    /** 5xx. */
    class Server(val code: Int, message: String?) : ApiException(message ?: "Errore del server Volvo ($code)")

    /** Rete assente, timeout o risposta illeggibile. */
    class Network(cause: Throwable) : ApiException("Rete non disponibile", cause)

    /** Corpo della risposta non è JSON valido. */
    class Parse(cause: Throwable) : ApiException("Risposta Volvo non leggibile", cause)
}
