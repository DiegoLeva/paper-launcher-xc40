package com.matteolobello.launcher.volvo.data

import com.matteolobello.launcher.volvo.FakeClock
import com.matteolobello.launcher.volvo.InMemoryStore
import com.matteolobello.launcher.volvo.api.CommandOutcome
import com.matteolobello.launcher.volvo.api.VolvoApiClient
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.auth.AuthManager
import com.matteolobello.launcher.volvo.auth.TokenClient
import com.matteolobello.launcher.volvo.fixture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset
import java.util.Collections

class VolvoRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val clock = FakeClock()
    private val secure = InMemoryStore()
    private val prefs = InMemoryStore()
    private lateinit var configStore: VolvoConfigStore
    private lateinit var auth: AuthManager
    private lateinit var cacheFile: File
    private lateinit var repo: VolvoRepository

    /** Risposte per percorso (senza VIN); override per singoli test. */
    private val overrides = Collections.synchronizedMap(HashMap<String, MockResponse>())
    private val paths = Collections.synchronizedList(ArrayList<String>())
    private var vehiclesFixture = "vehicles.json"
    private var energyCapabilitiesFixture = "energy_capabilities.json"

    /** Scope mai avanzato: gli aggiornamenti dopo i comandi non partono nei test. */
    private val idleScope = CoroutineScope(StandardTestDispatcher(TestCoroutineScheduler()))

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath.replace("TESTVIN0000000001", "{vin}")
                if (path == "/token") {
                    return MockResponse().setBody(
                        """{"access_token":"A","refresh_token":"R","expires_in":3600,"refresh_expires_in":15552000}"""
                    )
                }
                paths += "${request.method} $path"
                overrides[path]?.let { return it }
                val name = when (path) {
                    "/connected-vehicle/v2/vehicles" -> vehiclesFixture
                    "/connected-vehicle/v2/vehicles/{vin}" -> "details.json"
                    "/connected-vehicle/v2/vehicles/{vin}/doors" -> "doors.json"
                    "/connected-vehicle/v2/vehicles/{vin}/windows" -> "windows.json"
                    "/connected-vehicle/v2/vehicles/{vin}/fuel" -> "fuel.json"
                    "/connected-vehicle/v2/vehicles/{vin}/statistics" -> "statistics.json"
                    "/connected-vehicle/v2/vehicles/{vin}/engine-status" -> "engine_status.json"
                    "/connected-vehicle/v2/vehicles/{vin}/odometer" -> "odometer.json"
                    "/connected-vehicle/v2/vehicles/{vin}/command-accessibility" -> "command_accessibility.json"
                    "/connected-vehicle/v2/vehicles/{vin}/tyres" -> "tyres.json"
                    "/connected-vehicle/v2/vehicles/{vin}/warnings" -> "warnings.json"
                    "/connected-vehicle/v2/vehicles/{vin}/diagnostics" -> "diagnostics.json"
                    "/connected-vehicle/v2/vehicles/{vin}/engine" -> "engine.json"
                    "/connected-vehicle/v2/vehicles/{vin}/brakes" -> "brakes.json"
                    "/connected-vehicle/v2/vehicles/{vin}/commands" -> "commands.json"
                    "/connected-vehicle/v2/vehicles/{vin}/commands/unlock" -> "command_unlock.json"
                    "/connected-vehicle/v2/vehicles/{vin}/commands/lock" -> "command_lock_door_open.json"
                    "/location/v1/vehicles/{vin}/location" -> "location.json"
                    "/energy/v2/vehicles/{vin}/capabilities" -> energyCapabilitiesFixture
                    "/energy/v2/vehicles/{vin}/state" -> "energy_state.json"
                    "/energy/v2/vehicles/{vin}/voc-subscription" -> "voc_subscription.json"
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setBody(fixture(name))
            }
        }
        server.start()

        configStore = VolvoConfigStore(InMemoryStore()).apply {
            save(VolvoConfig(apiKey = "k", clientId = "c", clientSecret = "s", redirectUri = "https://example.test/cb/"))
        }
        val http = OkHttpClient()
        auth = AuthManager(secure, configStore, TokenClient(http, prefs, server.url("/token").toString()), clock)
        val api = VolvoApiClient(
            http, server.url("/").toString(), auth, { "k" },
            CallCounter(prefs, clock, ZoneOffset.UTC), RateLimitGate(prefs, clock),
        )
        cacheFile = File(tmp.root, "volvo_state.json")
        repo = VolvoRepository(
            api = api,
            auth = auth,
            configStore = configStore,
            cache = StateCache(cacheFile),
            counter = CallCounter(prefs, clock, ZoneOffset.UTC),
            gate = RateLimitGate(prefs, clock),
            commandLimiter = CommandRateLimiter(clock = clock),
            prefs = prefs,
            scope = idleScope,
            clock = clock,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private suspend fun loginFake() {
        val state = auth.startLogin().toHttpUrl().queryParameter("state")
        auth.completeLogin("code", state)
    }

    private fun countOf(prefix: String) = synchronized(paths) { paths.count { it.startsWith(prefix) } }

    @Test
    fun notLoggedIn_requiresAuth() = runTest {
        assertEquals(RefreshOutcome.AuthRequired, repo.refresh(RefreshTrigger.AUTO))
        assertTrue(paths.isEmpty())
    }

    @Test
    fun firstRefresh_discoversVinAndLoadsAllTiers() = runTest {
        loginFake()
        assertEquals(RefreshOutcome.Updated, repo.refresh(RefreshTrigger.AUTO))

        assertEquals("TESTVIN0000000001", configStore.load().vin)
        assertEquals(1, synchronized(paths) { paths.count { it == "GET /connected-vehicle/v2/vehicles" } })
        // 1 elenco + 4 giornalieri + 9 veloci (energy state compreso) + 5 lenti
        assertEquals(19, paths.size)
        assertEquals(1, countOf("GET /energy/v2/vehicles/{vin}/state"))

        val s = repo.snapshot.value
        assertEquals("XC40", s.details!!.model)
        assertEquals(true, s.doors!!.isLocked)
        assertEquals(86.0, s.energyState!!.batteryChargeLevel!!.doubleValue!!, 0.0)
        assertTrue(repo.availableCommands().containsAll(setOf(VolvoCommand.LOCK, VolvoCommand.UNLOCK, VolvoCommand.FLASH)))
        assertFalse(repo.isStale())

        // La cache su file non contiene il VIN ed è rileggibile.
        val text = cacheFile.readText()
        assertFalse(text.contains("TESTVIN"))
        val reloaded = StateCache(cacheFile).load()
        assertEquals("XC40", reloaded.details!!.model)
    }

    @Test
    fun energyNotSupported_skipsStateWithoutErrors() = runTest {
        energyCapabilitiesFixture = "energy_capabilities_none.json"
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        assertEquals(0, countOf("GET /energy/v2/vehicles/{vin}/state"))
        assertNull(repo.snapshot.value.energyState)
        assertFalse(repo.snapshot.value.hasErrors)
    }

    @Test
    fun secondAutoRefresh_doesNothingUntilStale_manualReloadsFastTier() = runTest {
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        paths.clear()

        repo.refresh(RefreshTrigger.AUTO)
        assertTrue(paths.toString(), paths.isEmpty())

        repo.refresh(RefreshTrigger.MANUAL)
        assertEquals(10, paths.size) // dati veloci + elenco comandi
        assertTrue(paths.none { it.contains("/tyres") || it.endsWith("/{vin}") })

        paths.clear()
        clock.advance(Tier.FAST.maxAgeMillis)
        assertTrue(repo.isStale())
        repo.refresh(RefreshTrigger.AUTO)
        assertEquals(9, paths.size)

        paths.clear()
        clock.advance(Tier.SLOW.maxAgeMillis)
        repo.refresh(RefreshTrigger.AUTO)
        assertEquals(15, paths.size)
    }

    @Test
    fun forbiddenEndpoint_isNotRetriedUntilNextDay() = runTest {
        overrides["/connected-vehicle/v2/vehicles/{vin}/tyres"] =
            MockResponse().setResponseCode(403).setBody(fixture("error_403.json"))
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        assertEquals(SectionStatus.FORBIDDEN, repo.snapshot.value.sections[Endpoint.TYRES]!!.status)
        assertFalse(repo.snapshot.value.hasErrors)

        clock.advance(Tier.SLOW.maxAgeMillis)
        repo.refresh(RefreshTrigger.AUTO)
        assertEquals(1, countOf("GET /connected-vehicle/v2/vehicles/{vin}/tyres"))

        clock.advance(Tier.DAILY.maxAgeMillis)
        repo.refresh(RefreshTrigger.AUTO)
        assertEquals(2, countOf("GET /connected-vehicle/v2/vehicles/{vin}/tyres"))
    }

    @Test
    fun serverError_keepsPreviousDataAsStale() = runTest {
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        overrides["/connected-vehicle/v2/vehicles/{vin}/doors"] = MockResponse().setResponseCode(503)

        repo.refresh(RefreshTrigger.MANUAL)

        val entry = repo.snapshot.value.sections[Endpoint.DOORS]!!
        assertEquals(SectionStatus.ERROR, entry.status)
        assertEquals(true, repo.snapshot.value.doors!!.isLocked) // dati vecchi ancora lì
        assertTrue(repo.snapshot.value.hasErrors)
    }

    @Test
    fun tooManyRequests_stopsAutomaticRefresh() = runTest {
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        overrides["/connected-vehicle/v2/vehicles/{vin}/fuel"] = MockResponse().setResponseCode(429)
        val outcome = repo.refresh(RefreshTrigger.MANUAL)
        assertTrue(outcome is RefreshOutcome.CoolingDown)
        paths.clear()
        assertTrue(repo.refresh(RefreshTrigger.MANUAL) is RefreshOutcome.CoolingDown)
        assertTrue(paths.isEmpty())
    }

    @Test
    fun severalVehicles_askForSelection() = runTest {
        vehiclesFixture = "vehicles_two.json"
        loginFake()
        assertEquals(RefreshOutcome.NeedsVehicleSelection(2), repo.refresh(RefreshTrigger.AUTO))
        assertNull(configStore.load().vin)
        assertEquals(2, repo.testConnection())
    }

    @Test
    fun unlock_reportsDeadline_andLockReportsOpenDoor() = runTest {
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)

        val unlock = repo.sendCommand(VolvoCommand.UNLOCK)
        assertEquals(CommandOutcome.DONE, unlock.outcome)
        assertEquals("Fatto", unlock.text)
        assertEquals(1_797_500_000_000L, unlock.readyToUnlockUntilMillis)

        val lock = repo.sendCommand(VolvoCommand.LOCK)
        assertEquals(CommandOutcome.FAILED, lock.outcome)
        assertEquals("Una porta è aperta", lock.text)
        assertEquals("Rear right door open", lock.detail)
    }

    @Test
    fun engineStart_sendsRuntimeClampedTo15() = runTest {
        overrides["/connected-vehicle/v2/vehicles/{vin}/commands/engine-start"] =
            MockResponse().setBody("""{"data":{"invokeStatus":"RUNNING"}}""")
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        val r = repo.sendCommand(VolvoCommand.ENGINE_START, runtimeMinutes = 30)
        assertEquals(CommandOutcome.PENDING, r.outcome)
        assertEquals("Inviato all'auto…", r.text)
    }

    @Test
    fun commands_limitedToTenPerMinute_andClimateTracked() = runTest {
        overrides["/connected-vehicle/v2/vehicles/{vin}/commands/climatization-start"] =
            MockResponse().setBody("""{"data":{"invokeStatus":"COMPLETED"}}""")
        loginFake()
        repo.refresh(RefreshTrigger.AUTO)
        assertNull(repo.climateStartedAtMillis())
        repeat(10) { repo.sendCommand(VolvoCommand.CLIMATIZATION_START) }
        assertNotNull(repo.climateStartedAtMillis())

        val blocked = repo.sendCommand(VolvoCommand.CLIMATIZATION_START)
        assertEquals(CommandOutcome.FAILED, blocked.outcome)
        assertNotNull(blocked.waitSeconds)
        assertEquals(10, countOf("POST"))

        clock.advance(VolvoRepository.CLIMATE_DISPLAY_MILLIS)
        assertNull(repo.climateStartedAtMillis())
    }
}
