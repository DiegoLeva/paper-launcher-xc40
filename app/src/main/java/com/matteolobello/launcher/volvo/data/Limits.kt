package com.matteolobello.launcher.volvo.data

import com.matteolobello.launcher.volvo.VolvoConstants
import java.time.Instant
import java.time.ZoneId

/**
 * Contatore persistente delle chiamate di oggi (limite Volvo 10.000 al giorno per API key).
 * Oltre [softLimit] si fermano gli aggiornamenti automatici.
 */
class CallCounter(
    private val store: KeyValueStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val softLimit: Int = VolvoConstants.DAILY_CALL_SOFT_LIMIT,
) {
    private val lock = Any()

    fun increment(): Int = synchronized(lock) {
        val day = today()
        val count = if (store.get(KEY_DAY) == day) (store.get(KEY_COUNT)?.toIntOrNull() ?: 0) + 1 else 1
        store.put(KEY_DAY, day)
        store.put(KEY_COUNT, count.toString())
        count
    }

    fun countToday(): Int = synchronized(lock) {
        if (store.get(KEY_DAY) == today()) store.get(KEY_COUNT)?.toIntOrNull() ?: 0 else 0
    }

    val isSoftLimitReached: Boolean
        get() = countToday() >= softLimit

    private fun today(): String = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate().toString()

    private companion object {
        const val KEY_DAY = "calls_day"
        const val KEY_COUNT = "calls_count"
    }
}

/** Pausa dopo un 429 (Retry-After oppure 60 secondi). Persistente tra un avvio e l'altro. */
class RateLimitGate(
    private val store: KeyValueStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun startCooldown(retryAfterSeconds: Long?) {
        val seconds = retryAfterSeconds?.takeIf { it > 0 } ?: DEFAULT_COOLDOWN_SECONDS
        store.put(KEY_UNTIL, (clock() + seconds * 1000).toString())
    }

    /** Epoch in ms fino a cui si aspetta, oppure null se non c'è pausa in corso. */
    fun cooldownUntil(): Long? = store.get(KEY_UNTIL)?.toLongOrNull()?.takeIf { it > clock() }

    val isCoolingDown: Boolean
        get() = cooldownUntil() != null

    fun clear() = store.remove(KEY_UNTIL)

    private companion object {
        const val KEY_UNTIL = "cooldown_until"
        const val DEFAULT_COOLDOWN_SECONDS = 60L
    }
}

/** Al massimo [maxPerMinute] comandi in una finestra mobile di 60 secondi (limite Volvo). */
class CommandRateLimiter(
    private val maxPerMinute: Int = VolvoConstants.COMMANDS_PER_MINUTE,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val sent = ArrayDeque<Long>()
    private val lock = Any()

    /** Registra un comando se c'è posto; altrimenti restituisce false. */
    fun tryAcquire(): Boolean = synchronized(lock) {
        prune()
        if (sent.size >= maxPerMinute) return false
        sent.addLast(clock())
        true
    }

    /** Secondi da aspettare prima del prossimo comando (0 se si può inviare subito). */
    fun secondsUntilAvailable(): Int = synchronized(lock) {
        prune()
        if (sent.size < maxPerMinute) 0 else {
            val millis = sent.first() + WINDOW_MILLIS - clock()
            ((millis + 999) / 1000).toInt().coerceAtLeast(1)
        }
    }

    private fun prune() {
        val limit = clock() - WINDOW_MILLIS
        while (sent.isNotEmpty() && sent.first() <= limit) sent.removeFirst()
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
    }
}
