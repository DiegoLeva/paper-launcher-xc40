package com.matteolobello.launcher.volvo.api

import com.matteolobello.launcher.volvo.FakeClock
import com.matteolobello.launcher.volvo.InMemoryStore
import com.matteolobello.launcher.volvo.auth.AccessTokenProvider
import com.matteolobello.launcher.volvo.data.CallCounter
import com.matteolobello.launcher.volvo.data.RateLimitGate
import com.matteolobello.launcher.volvo.fixture
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset

class VolvoApiClientTest {

    private lateinit var server: MockWebServer
    private val clock = FakeClock()
    private val prefs = InMemoryStore()
    private lateinit var counter: CallCounter
    private lateinit var gate: RateLimitGate
    private lateinit var tokens: FakeTokens
    private lateinit var api: VolvoApiClient

    /** Fornitore di token finto: conta i refresh. */
    class FakeTokens : AccessTokenProvider {
        var token = "T1"
        var refreshes = 0
        override suspend fun accessToken() = token
        override suspend fun refreshAfterUnauthorized(rejectedToken: String): String {
            refreshes++
            token = "T${refreshes + 1}"
            return token
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        counter = CallCounter(prefs, clock, ZoneOffset.UTC)
        gate = RateLimitGate(prefs, clock)
        tokens = FakeTokens()
        api = VolvoApiClient(OkHttpClient(), server.url("/").toString(), tokens, { "test-api-key" }, counter, gate)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun get_sendsVolvoHeaders() = runTest {
        server.enqueue(MockResponse().setBody(fixture("doors.json")))
        val json = api.get("/connected-vehicle/v2/vehicles/VIN/doors")
        assertTrue(json.has("data"))

        val r = server.takeRequest()
        assertEquals("/connected-vehicle/v2/vehicles/VIN/doors", r.path)
        assertEquals("application/json", r.getHeader("accept"))
        assertEquals("Bearer T1", r.getHeader("authorization"))
        assertEquals("test-api-key", r.getHeader("vcc-api-key"))
        assertEquals(1, counter.countToday())
    }

    @Test
    fun post_sendsJsonBodyOnlyWhenGiven() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"invokeStatus":"COMPLETED"}}"""))
        server.enqueue(MockResponse().setBody("""{"data":{"invokeStatus":"COMPLETED"}}"""))
        api.post("/c/lock")
        api.post("/c/engine-start", org.json.JSONObject().put("runtimeMinutes", 10))

        val lock = server.takeRequest()
        assertEquals("POST", lock.method)
        assertTrue(lock.getHeader("content-type")!!.startsWith("application/json"))
        assertEquals(0L, lock.bodySize)
        val start = server.takeRequest()
        assertEquals("""{"runtimeMinutes":10}""", start.body.readUtf8())
    }

    @Test
    fun unauthorized_refreshesOnceAndRetries() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody(fixture("odometer.json")))

        api.get("/x/odometer")

        assertEquals(1, tokens.refreshes)
        assertEquals("Bearer T1", server.takeRequest().getHeader("authorization"))
        assertEquals("Bearer T2", server.takeRequest().getHeader("authorization"))
        assertEquals(2, counter.countToday())
    }

    @Test
    fun unauthorizedTwice_givesUp() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))
        try {
            api.get("/x")
            fail()
        } catch (e: ApiException.Unauthorized) {
            assertEquals(1, tokens.refreshes)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun tooManyRequests_startsCooldownAndBlocksNextCalls() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "120"))
        try {
            api.get("/x")
            fail()
        } catch (e: ApiException.RateLimited) {
            assertEquals(clock.now + 120_000, e.retryAtMillis)
        }
        assertTrue(gate.isCoolingDown)

        try {
            api.get("/y")
            fail()
        } catch (e: ApiException.CoolingDown) {
            assertEquals(1, server.requestCount) // la seconda non parte
        }

        clock.advance(121_000)
        server.enqueue(MockResponse().setBody("{}"))
        api.get("/z")
        assertEquals(2, server.requestCount)
    }

    @Test
    fun tooManyRequests_withoutRetryAfter_waits60Seconds() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        runCatching { api.get("/x") }
        assertEquals(clock.now + 60_000, gate.cooldownUntil())
    }

    @Test
    fun forbiddenAndNotFound_areMappedWithMessage() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody(fixture("error_403.json")))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"message":"Not Found"}}"""))
        try {
            api.get("/tyres"); fail()
        } catch (e: ApiException.Forbidden) {
            assertEquals("Missing scope conve:tyre_status", e.message)
        }
        try {
            api.get("/energy"); fail()
        } catch (e: ApiException.NotFound) {
            assertEquals("Not Found", e.message)
        }
        assertEquals(0, tokens.refreshes)
    }

    @Test
    fun serverError_isMapped() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        try {
            api.get("/x"); fail()
        } catch (e: ApiException.Server) {
            assertEquals(503, e.code)
        }
    }

    @Test
    fun redactingLogger_hidesVin() {
        assertEquals(
            "/connected-vehicle/v2/vehicles/***/doors",
            RedactingLogInterceptor.redactPath("/connected-vehicle/v2/vehicles/YV1XZ1234567890/doors")
        )
    }
}
