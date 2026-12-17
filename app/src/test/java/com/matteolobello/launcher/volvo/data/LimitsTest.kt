package com.matteolobello.launcher.volvo.data

import com.matteolobello.launcher.volvo.FakeClock
import com.matteolobello.launcher.volvo.InMemoryStore
import com.matteolobello.launcher.volvo.api.CommandOutcome
import com.matteolobello.launcher.volvo.api.InvokeStatusMapper
import com.matteolobello.launcher.volvo.api.VolvoCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class LimitsTest {

    @Test
    fun callCounter_isPersistentAndResetsEachDay() {
        val clock = FakeClock(1_797_465_600_000L) // 2026-12-17T00:00:00Z
        val store = InMemoryStore()
        val counter = CallCounter(store, clock, ZoneOffset.UTC, softLimit = 3)
        repeat(2) { counter.increment() }
        assertEquals(2, counter.countToday())
        assertFalse(counter.isSoftLimitReached)

        // Un nuovo contatore sullo stesso archivio ritrova il conteggio.
        val again = CallCounter(store, clock, ZoneOffset.UTC, softLimit = 3)
        again.increment()
        assertEquals(3, again.countToday())
        assertTrue(again.isSoftLimitReached)

        clock.advance(24 * 3600 * 1000L)
        assertEquals(0, again.countToday())
        assertEquals(1, again.increment())
    }

    @Test
    fun commandLimiter_tenPerMinute() {
        val clock = FakeClock()
        val limiter = CommandRateLimiter(maxPerMinute = 10, clock = clock)
        repeat(10) {
            assertTrue(limiter.tryAcquire())
            clock.advance(1_000)
        }
        assertFalse(limiter.tryAcquire())
        // Il primo comando esce dalla finestra 60 s dopo essere stato inviato.
        assertEquals(50, limiter.secondsUntilAvailable())
        clock.advance(50_000)
        assertEquals(0, limiter.secondsUntilAvailable())
        assertTrue(limiter.tryAcquire())
        assertFalse(limiter.tryAcquire())
    }

    @Test
    fun rateLimitGate() {
        val clock = FakeClock()
        val gate = RateLimitGate(InMemoryStore(), clock)
        assertFalse(gate.isCoolingDown)
        gate.startCooldown(null)
        assertTrue(gate.isCoolingDown)
        clock.advance(60_001)
        assertFalse(gate.isCoolingDown)
        gate.startCooldown(5)
        assertEquals(clock.now + 5_000, gate.cooldownUntil())
    }

    @Test
    fun invokeStatus_mapping() {
        val expected = mapOf(
            "COMPLETED" to "Fatto",
            "SUCCESS" to "Fatto",
            "WAITING" to "Inviato all'auto…",
            "RUNNING" to "Inviato all'auto…",
            "SENT" to "Inviato all'auto…",
            "DELIVERED" to "Inviato all'auto…",
            "TIMEOUT" to "L'auto non ha risposto",
            "CAR_TIMEOUT" to "L'auto non ha risposto",
            "DELIVERY_TIMEOUT" to "L'auto non ha risposto",
            "VEHICLE_IN_SLEEP" to "Auto in sleep",
            "CAR_IN_SLEEP_MODE" to "Auto in sleep",
            "CONNECTION_FAILURE" to "Auto non raggiungibile",
            "REJECTED" to "Rifiutato dall'auto",
            "UNABLE_TO_LOCK_DOOR_OPEN" to "Una porta è aperta",
            "UNLOCK_TIME_FRAME_PASSED" to "Tempo scaduto: l'auto si è richiusa",
            "NOT_SUPPORTED" to "Non supportato",
            "NOT_ALLOWED_PRIVACY_ENABLED" to "Modalità privacy attiva in auto",
            "NOT_ALLOWED_WRONG_USAGE_MODE" to "Non consentito in questo stato dell'auto",
            "CAR_ERROR" to "Errore dall'auto",
            "INVOCATION_SPECIFIC_ERROR" to "Errore dall'auto",
            "EXPIRED" to "Errore dall'auto",
            "UNKNOWN" to "Errore dall'auto",
        )
        expected.forEach { (status, text) -> assertEquals(status, text, InvokeStatusMapper.message(status)) }

        assertEquals(CommandOutcome.DONE, InvokeStatusMapper.outcome("COMPLETED"))
        assertEquals(CommandOutcome.PENDING, InvokeStatusMapper.outcome("DELIVERED"))
        assertEquals(CommandOutcome.FAILED, InvokeStatusMapper.outcome("REJECTED"))
        assertEquals(CommandOutcome.FAILED, InvokeStatusMapper.outcome(null))

        assertEquals("Auto senza rete", InvokeStatusMapper.unavailableReason("NO_INTERNET"))
        assertEquals("Auto in risparmio energetico", InvokeStatusMapper.unavailableReason("POWER_SAVING_MODE"))
        assertEquals("Auto in uso", InvokeStatusMapper.unavailableReason("CAR_IN_USE"))
    }

    @Test
    fun commandNames() {
        assertEquals(VolvoCommand.HONK_AND_FLASH, VolvoCommand.fromListName("HONK_AND_FLASH"))
        assertEquals(VolvoCommand.LOCK_REDUCED_GUARD, VolvoCommand.fromListName("lock_reduced_guard"))
        assertEquals(null, VolvoCommand.fromListName("SEND_NAVI_POI"))
    }
}
