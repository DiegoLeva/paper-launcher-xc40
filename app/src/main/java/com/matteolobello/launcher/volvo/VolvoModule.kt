package com.matteolobello.launcher.volvo

import android.content.Context
import android.util.Log
import com.matteolobello.launcher.BuildConfig
import com.matteolobello.launcher.volvo.api.VolvoApiClient
import com.matteolobello.launcher.volvo.auth.AuthManager
import com.matteolobello.launcher.volvo.auth.TokenClient
import com.matteolobello.launcher.volvo.data.AddressResolver
import com.matteolobello.launcher.volvo.data.CallCounter
import com.matteolobello.launcher.volvo.data.CarImageCache
import com.matteolobello.launcher.volvo.data.CommandRateLimiter
import com.matteolobello.launcher.volvo.data.PrefsStore
import com.matteolobello.launcher.volvo.data.RateLimitGate
import com.matteolobello.launcher.volvo.data.SecureStore
import com.matteolobello.launcher.volvo.data.StateCache
import com.matteolobello.launcher.volvo.data.VolvoConfigStore
import com.matteolobello.launcher.volvo.data.VolvoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** Contenitore unico degli oggetti Volvo, legato all'applicazione. */
class VolvoModule private constructor(context: Context) {

    private val appContext = context.applicationContext

    /** Scope dell'applicazione: aggiornamenti dopo i comandi, salvataggi. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val secureStore = SecureStore(appContext)
    val prefs = PrefsStore(appContext, "paperxc40_prefs")
    val configStore = VolvoConfigStore(secureStore)

    val http = VolvoApiClient.defaultHttpClient(
        if (BuildConfig.DEBUG) { message -> Log.d(LOG_TAG, message) } else null
    )

    val tokenClient = TokenClient(http, prefs)
    val auth = AuthManager(secureStore, configStore, tokenClient)

    val callCounter = CallCounter(prefs)
    val rateLimitGate = RateLimitGate(prefs)
    val commandLimiter = CommandRateLimiter()

    val api = VolvoApiClient(
        http = http,
        baseUrl = VolvoConstants.API_BASE_URL,
        tokens = auth,
        apiKey = { configStore.load().apiKey },
        counter = callCounter,
        gate = rateLimitGate,
    )

    val repository = VolvoRepository(
        api = api,
        auth = auth,
        configStore = configStore,
        cache = StateCache(File(appContext.filesDir, StateCache.FILE_NAME)),
        counter = callCounter,
        gate = rateLimitGate,
        commandLimiter = commandLimiter,
        prefs = prefs,
        scope = appScope,
    )

    val addressResolver = AddressResolver(appContext)
    val carImageCache = CarImageCache(appContext, http, prefs)

    companion object {
        const val LOG_TAG = "PaperXC40"

        @Volatile
        private var instance: VolvoModule? = null

        fun get(context: Context): VolvoModule =
            instance ?: synchronized(this) {
                instance ?: VolvoModule(context).also {
                    instance = it
                    // Dopo l'assegnazione: il widget usa questo modulo, non ne crea un altro.
                    com.matteolobello.launcher.volvo.widget.WidgetUpdater.attach(context.applicationContext, it)
                }
            }
    }
}
