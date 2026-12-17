package com.matteolobello.launcher.volvo.ui

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/** Numeri e orari in italiano per il riquadro. */
object Formats {

    private val IT = Locale.ITALY
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", IT)
    private val DAY = DateTimeFormatter.ofPattern("d/M", IT)
    private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", IT)

    /** 12345.6 → «12.346». */
    fun integer(value: Double): String = NumberFormat.getIntegerInstance(IT).format(value.roundToLong())

    /** 6.08 → «6,1». */
    fun decimal1(value: Double): String = NumberFormat.getNumberInstance(IT).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
    }.format(value)

    fun time(millis: Long, zone: ZoneId): String = TIME.format(Instant.ofEpochMilli(millis).atZone(zone))

    fun date(millis: Long, zone: ZoneId): String = DATE.format(Instant.ofEpochMilli(millis).atZone(zone))

    /** «aggiornato ora», «aggiornato 3 min fa», «aggiornato alle 09:12», «aggiornato ieri alle 18:40». */
    fun updated(nowMillis: Long, thenMillis: Long, zone: ZoneId): String {
        val diff = nowMillis - thenMillis
        return when {
            diff < 60_000L -> "aggiornato ora"
            diff < 3_600_000L -> "aggiornato ${diff / 60_000L} min fa"
            else -> "aggiornato ${at(thenMillis, nowMillis, zone)}"
        }
    }

    /** «alle 14:05», «ieri alle 14:05», «il 3/12 alle 14:05». */
    fun at(thenMillis: Long, nowMillis: Long, zone: ZoneId): String {
        val then = Instant.ofEpochMilli(thenMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val time = TIME.format(then)
        return when (then.toLocalDate()) {
            today -> "alle $time"
            today.minusDays(1) -> "ieri alle $time"
            else -> "il ${DAY.format(then)} alle $time"
        }
    }

    /** Per «dato …» e «posizione …»: «delle 14:05», «di ieri, 14:05», «del 3/12, 14:05». */
    fun of(thenMillis: Long, nowMillis: Long, zone: ZoneId): String {
        val then = Instant.ofEpochMilli(thenMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val time = TIME.format(then)
        return when (then.toLocalDate()) {
            today -> "delle $time"
            today.minusDays(1) -> "di ieri, $time"
            else -> "del ${DAY.format(then)}, $time"
        }
    }

    /** Minuti → «40 min», «1 h 10», «2 h». */
    fun duration(minutes: Long): String {
        if (minutes < 60) return "$minutes min"
        val h = minutes / 60
        val m = minutes % 60
        return if (m == 0L) "$h h" else "$h h $m"
    }

    fun coordinates(latitude: Double, longitude: Double): String =
        String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude)
}
