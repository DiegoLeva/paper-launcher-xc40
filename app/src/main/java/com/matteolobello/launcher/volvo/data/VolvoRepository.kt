package com.matteolobello.launcher.volvo.data

import com.matteolobello.launcher.volvo.api.ApiException
import com.matteolobello.launcher.volvo.api.CommandOutcome
import com.matteolobello.launcher.volvo.api.CommandResult
import com.matteolobello.launcher.volvo.api.InvokeStatusMapper
import com.matteolobello.launcher.volvo.api.VolvoApiClient
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.auth.AuthException
import com.matteolobello.launcher.volvo.auth.AuthManager
import com.matteolobello.launcher.volvo.auth.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class RefreshTrigger {
    /** onResume della home o timer: rispetta le età massime e il limite giornaliero. */
    AUTO,
    /** Tocco su «aggiornato …»: i dati veloci si richiedono comunque. */
    MANUAL,
}

sealed class RefreshOutcome {
    data object Updated : RefreshOutcome()
    data object AlreadyRunning : RefreshOutcome()
    data object NotConfigured : RefreshOutcome()
    data object AuthRequired : RefreshOutcome()
    data class CoolingDown(val untilMillis: Long) : RefreshOutcome()
    data object DailyLimitReached : RefreshOutcome()
    data object NoVehicles : RefreshOutcome()
    data class NeedsVehicleSelection(val count: Int) : RefreshOutcome()
    data class Failed(val message: String) : RefreshOutcome()
}

/**
 * Dati dell'auto: aggiornamento a livelli (veloce, lento, giornaliero), al massimo
 * [maxParallel] richieste insieme, ultimi dati sempre disponibili da [StateCache].
 */
class VolvoRepository(
    private val api: VolvoApiClient,
    private val auth: AuthManager,
    private val configStore: VolvoConfigStore,
    private val cache: StateCache,
    private val counter: CallCounter,
    private val gate: RateLimitGate,
    private val commandLimiter: CommandRateLimiter,
    private val prefs: KeyValueStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxParallel: Int = 6,
) {
    private val _snapshot = MutableStateFlow(VehicleSnapshot())
    val snapshot: StateFlow<VehicleSnapshot> = _snapshot.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _lastOutcome = MutableStateFlow<RefreshOutcome?>(null)
    val lastOutcome: StateFlow<RefreshOutcome?> = _lastOutcome.asStateFlow()

    private val refreshMutex = Mutex()
    private val semaphore = Semaphore(maxParallel)
    @Volatile private var cacheLoaded = false

    /** Legge il file di cache (fuori dal main thread). */
    suspend fun loadCache() {
        if (cacheLoaded) return
        val cached = withContext(ioDispatcher) { cache.load() }
        if (!cacheLoaded) {
            _snapshot.update { current -> if (current.isEmpty) cached else current }
            cacheLoaded = true
        }
    }

    /** I dati veloci sono più vecchi di 3 minuti (o mancano). */
    fun isStale(): Boolean {
        val last = _snapshot.value.lastFastUpdateMillis ?: return true
        return clock() - last >= Tier.FAST.maxAgeMillis
    }

    suspend fun refresh(trigger: RefreshTrigger): RefreshOutcome {
        if (!refreshMutex.tryLock()) return RefreshOutcome.AlreadyRunning
        _refreshing.value = true
        return try {
            doRefresh(trigger).also { _lastOutcome.value = it }
        } finally {
            _refreshing.value = false
            refreshMutex.unlock()
        }
    }

    private suspend fun doRefresh(trigger: RefreshTrigger): RefreshOutcome {
        loadCache()
        val config = configStore.load()
        if (!config.isComplete) return RefreshOutcome.NotConfigured
        if (auth.state.value !is AuthState.LoggedIn) return RefreshOutcome.AuthRequired
        gate.cooldownUntil()?.let { return RefreshOutcome.CoolingDown(it) }
        if (trigger == RefreshTrigger.AUTO && counter.isSoftLimitReached) return RefreshOutcome.DailyLimitReached

        val vin = config.vin ?: when (val r = discoverVin()) {
            is VinResult.Found -> r.vin
            is VinResult.Outcome -> return r.outcome
        }

        // Prima i dati giornalieri (capacità energetiche comprese), poi il resto.
        val daily = dueEndpoints(trigger).filter { it.tier == Tier.DAILY }
        val errors = fetchAll(vin, daily).toMutableList()
        val others = dueEndpoints(trigger).filter { it.tier != Tier.DAILY }
        errors += fetchAll(vin, others)
        saveCache()

        errors.firstOrNull { it is AuthException }?.let { return RefreshOutcome.AuthRequired }
        gate.cooldownUntil()?.let { return RefreshOutcome.CoolingDown(it) }
        return RefreshOutcome.Updated
    }

    /** Aggiorna solo alcuni endpoint (per esempio le porte dopo un blocco). */
    suspend fun refreshEndpoints(endpoints: Set<Endpoint>) {
        val vin = configStore.load().vin ?: return
        if (auth.state.value !is AuthState.LoggedIn || gate.isCoolingDown) return
        fetchAll(vin, endpoints.toList())
        saveCache()
    }

    /** GET /vehicles: elenco dei VIN collegati all'account. */
    suspend fun discoverVehicles(): List<String> =
        VolvoParsers.vehicleVins(api.get(Endpoint.VEHICLES_PATH))

    /** «Prova connessione»: restituisce solo il numero di veicoli trovati. */
    suspend fun testConnection(): Int = discoverVehicles().size

    fun selectVehicle(vin: String) {
        configStore.setVin(vin)
        clearVehicleData()
    }

    /** Cancella i dati dell'auto salvati (all'uscita o al cambio di veicolo). */
    fun clearVehicleData() {
        _snapshot.value = VehicleSnapshot()
        prefs.remove(KEY_ENGINE_STARTED)
        scope.launch(ioDispatcher) { cache.clear() }
    }

    // --- comandi ---

    /** Comandi elencati da GET /commands (cache di 24 ore). */
    fun availableCommands(): Set<VolvoCommand> =
        _snapshot.value.commandNames.orEmpty().mapNotNull { VolvoCommand.fromListName(it) }.toSet()

    fun commandWaitSeconds(): Int = commandLimiter.secondsUntilAvailable()

    suspend fun sendCommand(command: VolvoCommand, runtimeMinutes: Int? = null): CommandResult {
        val vin = configStore.load().vin
            ?: return CommandResult(command, CommandOutcome.FAILED, null, "Auto non selezionata")
        if (!commandLimiter.tryAcquire()) {
            val wait = commandLimiter.secondsUntilAvailable()
            return CommandResult(command, CommandOutcome.FAILED, null, "Troppi comandi: attendi $wait s", waitSeconds = wait)
        }

        val body = if (command == VolvoCommand.ENGINE_START) {
            JSONObject().put("runtimeMinutes", (runtimeMinutes ?: 0).coerceIn(0, 15))
        } else null

        val json = try {
            api.post("${Endpoint.VEHICLES_PATH}/$vin/commands/${command.apiPath}", body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Accedi di nuovo", e.message)
        } catch (e: ApiException.Forbidden) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Non disponibile", e.message)
        } catch (e: ApiException.NotFound) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Non supportato", e.message)
        } catch (e: ApiException.RateLimited) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Troppe richieste: riprova più tardi")
        } catch (e: ApiException.CoolingDown) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Troppe richieste: riprova più tardi")
        } catch (e: ApiException.Network) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Rete non disponibile")
        } catch (e: ApiException) {
            return CommandResult(command, CommandOutcome.FAILED, null, "Errore Volvo", e.message)
        }

        val data = json.optJSONObject("data") ?: json
        val status = data.optString("invokeStatus").takeIf { it.isNotBlank() }
        val message = data.optString("message").takeIf { it.isNotBlank() }
        val outcome = InvokeStatusMapper.outcome(status)
        val readyUntil = if (command == VolvoCommand.UNLOCK) epochMillis(data.opt("readyToUnlockUntil")) else null

        if (outcome != CommandOutcome.FAILED) {
            onCommandAccepted(command, runtimeMinutes)
        } else if (command == VolvoCommand.ENGINE_START || command == VolvoCommand.ENGINE_STOP) {
            // «Spegni» rifiutato: il motore quasi certamente non gira più.
            if (command == VolvoCommand.ENGINE_STOP) prefs.remove(KEY_ENGINE_STARTED)
            // Rifiutato: di solito l'elenco o lo stato del motore erano vecchi. Li riallinea subito.
            scheduleFollowUp(ENGINE_ENDPOINTS, 1_000L)
        }

        return CommandResult(
            command = command,
            outcome = outcome,
            invokeStatus = status,
            text = InvokeStatusMapper.message(status),
            detail = if (outcome == CommandOutcome.FAILED) message else null,
            readyToUnlockUntilMillis = readyUntil,
        )
    }

    /** Il clima non ha uno stato nelle API: ricordiamo solo quando è stato avviato (30 minuti). */
    fun climateStartedAtMillis(): Long? {
        val t = prefs.get(KEY_CLIMATE_STARTED)?.toLongOrNull() ?: return null
        return t.takeIf { clock() - it < CLIMATE_DISPLAY_MILLIS }
    }

    /**
     * Avvio del motore partito da qui: (inizio, fine prevista). La fine è la durata scelta più un
     * minuto; dopo non conta più, anche se l'auto non manda mai lo stato del motore.
     */
    fun engineStartWindow(): Pair<Long, Long>? {
        val parts = prefs.get(KEY_ENGINE_STARTED)?.split(",") ?: return null
        val start = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val end = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return (start to end).takeIf { end > clock() }
    }

    private fun onCommandAccepted(command: VolvoCommand, runtimeMinutes: Int?) {
        when (command) {
            VolvoCommand.LOCK, VolvoCommand.LOCK_REDUCED_GUARD, VolvoCommand.UNLOCK ->
                scheduleFollowUp(setOf(Endpoint.DOORS), 10_000L, 30_000L)
            VolvoCommand.ENGINE_START -> {
                val minutes = (runtimeMinutes ?: 0).let { if (it <= 0) 15 else it.coerceAtMost(15) }
                val now = clock()
                val end = now + (minutes + 1) * 60_000L
                prefs.put(KEY_ENGINE_STARTED, "$now,$end")
                scheduleFollowUp(ENGINE_ENDPOINTS, 20_000L, 60_000L, end - now)
            }
            VolvoCommand.ENGINE_STOP -> {
                prefs.remove(KEY_ENGINE_STARTED)
                scheduleFollowUp(ENGINE_ENDPOINTS, 20_000L, 60_000L)
            }
            VolvoCommand.CLIMATIZATION_START -> prefs.put(KEY_CLIMATE_STARTED, clock().toString())
            VolvoCommand.CLIMATIZATION_STOP -> prefs.remove(KEY_CLIMATE_STARTED)
            else -> Unit
        }
    }

    private fun scheduleFollowUp(endpoints: Set<Endpoint>, vararg delaysMillis: Long) {
        scope.launch {
            var elapsed = 0L
            for (at in delaysMillis) {
                delay(at - elapsed)
                elapsed = at
                runCatching { refreshEndpoints(endpoints) }
            }
        }
    }

    // --- interni ---

    private sealed class VinResult {
        data class Found(val vin: String) : VinResult()
        data class Outcome(val outcome: RefreshOutcome) : VinResult()
    }

    private suspend fun discoverVin(): VinResult {
        val vins = try {
            discoverVehicles()
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            return VinResult.Outcome(RefreshOutcome.AuthRequired)
        } catch (e: ApiException.RateLimited) {
            return VinResult.Outcome(RefreshOutcome.CoolingDown(e.retryAtMillis))
        } catch (e: ApiException.CoolingDown) {
            return VinResult.Outcome(RefreshOutcome.CoolingDown(e.retryAtMillis))
        } catch (e: Exception) {
            return VinResult.Outcome(RefreshOutcome.Failed(e.message ?: "Errore"))
        }
        return when (vins.size) {
            0 -> VinResult.Outcome(RefreshOutcome.NoVehicles)
            1 -> {
                configStore.setVin(vins[0])
                VinResult.Found(vins[0])
            }
            else -> VinResult.Outcome(RefreshOutcome.NeedsVehicleSelection(vins.size))
        }
    }

    private fun dueEndpoints(trigger: RefreshTrigger): List<Endpoint> {
        val snap = _snapshot.value
        val now = clock()
        val energySupported = snap.energyCapabilities?.let { caps ->
            caps.isSupported && caps.supported.values.any { it }
        } == true
        return Endpoint.entries.filter { endpoint ->
            if (endpoint == Endpoint.ENERGY_STATE && !energySupported) return@filter false
            val entry = snap.sections[endpoint] ?: return@filter true
            val manualFast = trigger == RefreshTrigger.MANUAL &&
                (endpoint.tier == Tier.FAST || endpoint == Endpoint.COMMANDS)
            when (entry.status) {
                SectionStatus.UNSUPPORTED, SectionStatus.FORBIDDEN ->
                    now - entry.lastAttemptMillis >= Tier.DAILY.maxAgeMillis
                SectionStatus.ERROR ->
                    manualFast || now - entry.lastAttemptMillis >= ERROR_RETRY_MILLIS
                SectionStatus.OK ->
                    manualFast || now - (entry.fetchedAtMillis ?: 0L) >= endpoint.tier.maxAgeMillis
            }
        }
    }

    /** Scarica gli endpoint in parallelo; restituisce gli errori che fermano l'aggiornamento. */
    private suspend fun fetchAll(vin: String, endpoints: List<Endpoint>): List<Throwable> {
        if (endpoints.isEmpty()) return emptyList()
        return coroutineScope {
            endpoints.map { endpoint ->
                async { semaphore.withPermit { fetchOne(vin, endpoint) } }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun fetchOne(vin: String, endpoint: Endpoint): Throwable? {
        val now = clock()
        val previous = _snapshot.value.sections[endpoint]
        var stop: Throwable? = null
        val entry = try {
            val body = api.get(endpoint.path(vin))
            SectionEntry(SectionStatus.OK, VehicleSnapshot.sanitize(body, vin), now, now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AuthException) {
            return e
        } catch (e: ApiException.NotFound) {
            SectionEntry(SectionStatus.UNSUPPORTED, null, null, now, e.message)
        } catch (e: ApiException.Forbidden) {
            SectionEntry(SectionStatus.FORBIDDEN, null, null, now, e.message)
        } catch (e: ApiException) {
            if (e is ApiException.RateLimited || e is ApiException.CoolingDown) stop = e
            SectionEntry(SectionStatus.ERROR, previous?.body, previous?.fetchedAtMillis, now, e.message)
        }
        _snapshot.update { it.with(endpoint, entry) }
        return stop
    }

    private suspend fun saveCache() {
        val snap = _snapshot.value
        withContext(ioDispatcher) { runCatching { cache.save(snap) } }
    }

    /** Epoch in secondi o millisecondi, numero o stringa. */
    private fun epochMillis(value: Any?): Long? {
        val n = when (value) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: VolvoParsers.parseTimestamp(value)?.let { return it }
            else -> null
        } ?: return null
        return if (n < 100_000_000_000L) n * 1000 else n
    }

    companion object {
        const val ERROR_RETRY_MILLIS = 60_000L
        const val CLIMATE_DISPLAY_MILLIS = 30 * 60 * 1000L
        private const val KEY_CLIMATE_STARTED = "climate_started_at"
        private const val KEY_ENGINE_STARTED = "engine_started_window"
        private val ENGINE_ENDPOINTS = setOf(Endpoint.ENGINE_STATUS, Endpoint.COMMANDS)
    }
}
