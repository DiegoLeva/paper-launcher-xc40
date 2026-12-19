package com.matteolobello.launcher.volvo.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.widget.Toast
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.data.LoginMode
import com.matteolobello.launcher.volvo.data.RefreshTrigger
import com.matteolobello.launcher.volvo.ui.VolvoSettingsActivity
import kotlinx.coroutines.launch

/** Avvio e chiusura del login, condivisi da riquadro, impostazioni e activity di ritorno. */
object LoginFlow {

    /** Apre Volvo ID nella Custom Tab (predefinito) o nella WebView. */
    fun start(activity: Activity) {
        val module = VolvoModule.get(activity)
        val config = module.configStore.load()
        val url = try {
            module.auth.startLogin()
        } catch (e: AuthException) {
            Toast.makeText(activity, e.message, Toast.LENGTH_LONG).show()
            return
        }
        when (config.loginMode) {
            LoginMode.BROWSER -> {
                val tab = CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    // Barra scura come il riquadro e il widget.
                    .setDefaultColorSchemeParams(
                        CustomTabColorSchemeParams.Builder()
                            .setToolbarColor(0xFF191816.toInt())
                            .setNavigationBarColor(0xFF191816.toInt())
                            .build()
                    )
                    .build()
                // La scheda non resta nella pila dopo il ritorno all'app.
                tab.intent.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                try {
                    tab.launchUrl(activity, Uri.parse(url))
                } catch (e: Exception) {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
            LoginMode.WEBVIEW -> activity.startActivity(VolvoLoginActivity.intent(activity, url))
        }
    }

    /**
     * Completa il login con i parametri del ritorno, avvia la lettura dei dati e riapre
     * «Account Volvo» con l'esito (non la home del fork, che mostrerebbe il riquadro chiaro).
     * [onDone] viene chiamato sul main thread a lavoro finito.
     */
    fun complete(
        activity: Activity,
        code: String?,
        state: String?,
        error: String?,
        errorDescription: String?,
        onDone: () -> Unit,
    ) {
        val module = VolvoModule.get(activity)
        val appContext = activity.applicationContext
        module.appScope.launch {
            var ok = false
            val message = try {
                val tokens = module.auth.completeLogin(code, state, error, errorDescription)
                ok = true
                launch { module.repository.refresh(RefreshTrigger.MANUAL) }
                if (tokens.isRememberMeMissing) {
                    "Volvo ID collegato, ma senza «Ricordami» l'accesso dura al massimo 12 ore"
                } else {
                    "Volvo ID collegato"
                }
            } catch (e: AuthException) {
                e.message ?: "Volvo ID ha rifiutato l'accesso."
            } catch (e: Exception) {
                "Errore durante l'accesso. Riprova."
            }
            val result = VolvoSettingsActivity.loginResultIntent(appContext, ok, message)
            // Dall'activity di ritorno, ancora in primo piano: Android lascia aprire la schermata.
            try {
                if (!activity.isFinishing) activity.startActivity(result) else appContext.startActivity(result)
            } catch (e: Exception) {
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }
            onDone()
        }
    }

    /** Esce da Volvo ID: cancella token, dati dell'auto e cookie della WebView. */
    fun logout(context: Context) {
        val module = VolvoModule.get(context)
        module.auth.logout()
        module.repository.clearVehicleData()
        module.carImageCache.clear()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}
