package com.matteolobello.launcher.volvo.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.matteolobello.launcher.BuildConfig
import com.matteolobello.launcher.volvo.VolvoConstants
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.api.ApiException
import com.matteolobello.launcher.volvo.auth.AuthException
import com.matteolobello.launcher.volvo.auth.AuthState
import com.matteolobello.launcher.volvo.auth.LoginFlow
import com.matteolobello.launcher.volvo.auth.TokenSet
import com.matteolobello.launcher.volvo.data.LoginMode
import com.matteolobello.launcher.volvo.data.VolvoConfig
import com.matteolobello.launcher.volvo.widget.VolvoWidgetSettingsActivity
import com.matteolobello.launcher.volvo.widget.WidgetFonts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * «Account Volvo»: chiavi del portale (salvate cifrate), accesso con Volvo ID, prova di
 * connessione, aggiornamento automatico, uscita e sezione «Avanzate». Dopo il login l'app torna
 * qui con l'esito, non alla home del fork. Grafica in [AccountScreen].
 */
class VolvoSettingsActivity : AppCompatActivity() {

    private lateinit var module: VolvoModule
    private lateinit var ui: AccountScreen

    /** Il VIN si salva solo se è stato toccato: altrimenti resta quello trovato in automatico. */
    private var vinEdited = false
    private var filling = false
    private var loginMode = LoginMode.BROWSER
    private var secretVisible = false
    private var testing = false

    /** Esito dell'ultimo login, mostrato nel pannello finché non arrivano i dati dell'auto. */
    private var loginResult: LoginResult? = null

    private class LoginResult(val ok: Boolean, val message: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Niente screenshot né anteprima nelle app recenti: la schermata mostra le credenziali.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        module = VolvoModule.get(this)
        ui = AccountScreen(this, WidgetFonts.get(this))
        setContentView(ui.root)

        fill(module.configStore.load())
        readLoginResult(intent)

        ui.vin.doAfterTextChanged { if (!filling) vinEdited = true }
        ui.closeButton.setOnClickListener { finish() }
        ui.loginButton.setOnClickListener { login() }
        ui.testButton.setOnClickListener { testConnection() }
        ui.clickable(ui.widgetLink).setOnClickListener { openWidget() }
        ui.clickable(ui.logout).setOnClickListener { confirmLogout() }
        ui.clickable(ui.pickVehicle).setOnClickListener { pickVehicle() }
        ui.advancedToggle.setOnClickListener { ui.setAdvancedVisible(ui.advanced.visibility != android.view.View.VISIBLE) }
        ui.secretToggle.setOnClickListener {
            secretVisible = !secretVisible
            ui.setSecretVisible(secretVisible)
        }
        ui.modeBrowser.setOnClickListener { setMode(LoginMode.BROWSER) }
        ui.modeWebView.setOnClickListener { setMode(LoginMode.WEBVIEW) }
        ui.background.setOnCheckedChangeListener { _, _ -> if (!filling) save() }

        // Dati dell'auto e aggiornamento in corso: il pannello segue il repository.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                module.repository.snapshot.combine(module.repository.refreshing) { _, _ -> Unit }
                    .collect { updateStatus() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // La configurazione è già salvata (onPause): si rilegge, poi si mostra l'esito.
        fill(module.configStore.load())
        readLoginResult(intent)
        ui.setTestResult("", warn = false)
        ui.root.post { ui.root.smoothScrollTo(0, 0) }
    }

    override fun onResume() {
        super.onResume()
        module.auth.reloadState()
        updateStatus()
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    private fun readLoginResult(intent: Intent?) {
        val message = intent?.getStringExtra(EXTRA_LOGIN_MESSAGE) ?: return
        loginResult = LoginResult(intent.getBooleanExtra(EXTRA_LOGIN_OK, false), message)
        intent.removeExtra(EXTRA_LOGIN_MESSAGE)
    }

    private fun fill(config: VolvoConfig) {
        filling = true
        ui.apiKey.setText(config.apiKey)
        ui.clientId.setText(config.clientId)
        ui.clientSecret.setText(config.clientSecret)
        ui.setSecretVisible(secretVisible)
        ui.redirectUri.setText(config.redirectUri)
        ui.scopes.setText(config.scopes)
        ui.vin.setText(config.vin.orEmpty())
        ui.vin.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        ui.background.isChecked = config.backgroundRefresh
        loginMode = config.loginMode
        ui.setLoginMode(loginMode == LoginMode.WEBVIEW)
        filling = false
        vinEdited = false
    }

    private fun setMode(mode: LoginMode) {
        loginMode = mode
        ui.setLoginMode(mode == LoginMode.WEBVIEW)
        save()
    }

    private fun formConfig(current: VolvoConfig): VolvoConfig = VolvoConfig(
        apiKey = ui.apiKey.text.toString().trim(),
        clientId = ui.clientId.text.toString().trim(),
        clientSecret = ui.clientSecret.text.toString().trim(),
        redirectUri = ui.redirectUri.text.toString().trim().ifEmpty { VolvoConstants.DEFAULT_REDIRECT_URI },
        scopes = ui.scopes.text.toString().trim().replace(Regex("\\s+"), " ")
            .ifEmpty { VolvoConstants.DEFAULT_SCOPE_STRING },
        vin = if (vinEdited) ui.vin.text.toString().trim().ifEmpty { null } else current.vin,
        loginMode = loginMode,
        backgroundRefresh = ui.background.isChecked,
    )

    /** Salva se qualcosa è cambiato. Restituisce la configurazione in vigore. */
    private fun save(): VolvoConfig {
        val current = module.configStore.load()
        val updated = formConfig(current)
        if (updated != current) {
            module.configStore.save(updated)
            if (updated.vin != current.vin) module.repository.clearVehicleData()
            module.auth.reloadState()
            BackgroundRefresh.apply(this, updated.isComplete && updated.backgroundRefresh)
        }
        vinEdited = false
        return updated
    }

    private fun login() {
        val config = save()
        if (!config.isComplete) {
            ui.setTestResult("MANCANO DELLE CHIAVI: compila VCC API key, client ID e client secret qui sotto.", warn = true)
            return
        }
        loginResult = null
        LoginFlow.start(this)
    }

    private fun openWidget() {
        save()
        // Se «Widget Volvo» è già sotto (aperto dal widget) ci si torna, altrimenti si apre.
        startActivity(
            VolvoWidgetSettingsActivity.intent(this)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private fun testConnection() {
        save()
        if (module.auth.state.value !is AuthState.LoggedIn) {
            ui.setTestResult("Prima accedi con Volvo ID.", warn = true)
            return
        }
        testing = true
        ui.testButton.isEnabled = false
        ui.setTestResult("PROVA IN CORSO…", warn = false)
        updateStatus()
        lifecycleScope.launch {
            var warn = false
            val text = try {
                val n = module.repository.testConnection()
                "CONNESSIONE OK · " + if (n == 1) "1 AUTO TROVATA" else "$n AUTO TROVATE"
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                warn = true
                "Volvo ID: ${e.message}"
            } catch (e: ApiException.Unauthorized) {
                warn = true
                "Non autorizzato: controlla la VCC API key."
            } catch (e: ApiException.Forbidden) {
                warn = true
                "Accesso negato: ${e.message}"
            } catch (e: ApiException) {
                warn = true
                e.message ?: "Errore"
            }
            testing = false
            ui.setTestResult(text, warn)
            ui.testButton.isEnabled = true
            updateStatus()
        }
    }

    private fun pickVehicle() {
        save()
        if (module.auth.state.value !is AuthState.LoggedIn) {
            Toast.makeText(this, "Prima accedi con Volvo ID", Toast.LENGTH_SHORT).show()
            return
        }
        ui.clickable(ui.pickVehicle).isEnabled = false
        lifecycleScope.launch {
            val vins = try {
                module.repository.discoverVehicles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@VolvoSettingsActivity, e.message ?: "Errore", Toast.LENGTH_LONG).show()
                null
            }
            ui.clickable(ui.pickVehicle).isEnabled = true
            if (vins == null) return@launch
            if (vins.isEmpty()) {
                Toast.makeText(this@VolvoSettingsActivity, "Nessuna auto collegata a questo Volvo ID", Toast.LENGTH_LONG).show()
                return@launch
            }
            AlertDialog.Builder(this@VolvoSettingsActivity)
                .setTitle("Scegli l'auto")
                .setItems(vins.toTypedArray()) { _, which ->
                    val chosen = vins[which]
                    module.repository.selectVehicle(chosen)
                    filling = true
                    ui.vin.setText(chosen)
                    filling = false
                    vinEdited = false
                    updateStatus()
                }
                .setNegativeButton("Annulla", null)
                .show()
        }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Uscire da Volvo ID?")
            .setMessage("I dati dell'auto salvati sul telefono vengono cancellati. Le chiavi restano.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Esci") { _, _ ->
                LoginFlow.logout(this)
                loginResult = null
                ui.setTestResult("", warn = false)
                updateStatus()
            }
            .show()
    }

    private fun updateStatus() {
        val state = module.auth.state.value
        val tokens = module.auth.currentTokens()
        val repo = module.repository
        val snapshot = repo.snapshot.value
        val refreshing = repo.refreshing.value
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val result = loginResult

        when {
            state == AuthState.NotConfigured -> ui.setStatus(
                AccountScreen.Led.OFF, "CHIAVI DA INSERIRE",
                "Inserisci VCC API key, client ID e client secret del portale Volvo, poi accedi con Volvo ID.",
            )
            result != null && !result.ok -> ui.setStatus(AccountScreen.Led.WARN, "ACCESSO NON RIUSCITO", result.message)
            state == AuthState.LoggedOut -> ui.setStatus(
                AccountScreen.Led.OFF, "NON COLLEGATO",
                "Chiavi salvate. Accedi con Volvo ID: al ritorno il widget si riempie con i dati dell'auto.",
            )
            state == AuthState.SessionExpired -> ui.setStatus(
                AccountScreen.Led.WARN, "SESSIONE SCADUTA",
                "Volvo ID ha chiuso l'accesso. Accedi di nuovo, spuntando «Ricordami».",
            )
            result != null && refreshing -> ui.setStatus(
                AccountScreen.Led.OK, "ACCESSO EFFETTUATO",
                "${result.message}. Lettura dei dati dell'auto in corso…",
            )
            result != null -> ui.setStatus(
                AccountScreen.Led.OK, "ACCESSO EFFETTUATO",
                if (snapshot.isEmpty) "${result.message}. Nessun dato ancora: prova la connessione qui sotto."
                else "${result.message}. Dati dell'auto letti: il widget è aggiornato.",
            )
            tokens?.isRememberMeMissing == true -> ui.setStatus(
                AccountScreen.Led.WARN, "COLLEGATO · SENZA «RICORDAMI»",
                "L'accesso dura al massimo 12 ore. Accedi di nuovo spuntando «Ricordami».",
            )
            else -> ui.setStatus(
                AccountScreen.Led.OK, "COLLEGATO A VOLVO ID",
                if (refreshing) "Aggiornamento dei dati in corso…" else "Tutto pronto. Il widget legge l'auto da qui.",
            )
        }
        ui.setBusy(refreshing || testing)

        ui.specLogin.text = when (state) {
            AuthState.NotConfigured -> "CHIAVI MANCANTI"
            AuthState.LoggedOut -> "NON COLLEGATO"
            AuthState.SessionExpired -> "SCADUTO"
            is AuthState.LoggedIn -> if (tokens?.isRememberMeMissing == true) "COLLEGATO · 12 H" else "COLLEGATO"
        }
        ui.specExpiry.text = expiryText(tokens, zone)
        val details = snapshot.details
        val vin = module.configStore.load().vin
        ui.specVehicle.text = when {
            details?.model != null -> listOfNotNull(details.model.uppercase(), details.modelYear?.toString()).joinToString(" · ") +
                (vin?.let { " · …" + it.takeLast(4) } ?: "")
            vin != null -> "VIN …" + vin.takeLast(4)
            else -> "—"
        }
        ui.specUpdated.text = snapshot.lastFastUpdateMillis?.let { at ->
            val day = if (Formats.date(at, zone) == Formats.date(now, zone)) "OGGI" else Formats.date(at, zone)
            "$day ${Formats.time(at, zone)}"
        } ?: if (refreshing) "IN CORSO…" else "—"
        val calls = module.callCounter.countToday()
        ui.specCalls.text = "${Formats.integer(calls.toDouble())} / 10.000" +
            if (module.callCounter.isSoftLimitReached) " · PAUSA" else ""
        ui.version.text = "PAPER XC40 · V${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

        val loggedIn = state is AuthState.LoggedIn
        ui.logout.visibility = if (tokens != null || state == AuthState.SessionExpired) android.view.View.VISIBLE else android.view.View.GONE
        ui.loginButton.text = if (loggedIn) "ACCEDI DI NUOVO" else "ACCEDI CON VOLVO ID"
        ui.testButton.visibility = if (loggedIn) android.view.View.VISIBLE else android.view.View.GONE
        ui.widgetLink.visibility = if (loggedIn) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun expiryText(tokens: TokenSet?, zone: ZoneId): String {
        tokens ?: return "—"
        if (tokens.isRememberMeMissing) {
            val end = tokens.refreshExpiresAtMillis ?: (tokens.loginAtMillis + 12 * HOUR)
            return "${Formats.date(end, zone)} ${Formats.time(end, zone)}"
        }
        val absolute = tokens.loginAtMillis + MAX_SESSION_DAYS * DAY
        val end = listOfNotNull(tokens.refreshExpiresAtMillis, absolute).minOrNull() ?: absolute
        val soon = if (tokens.isReloginSoon(System.currentTimeMillis())) " · PRESTO" else ""
        return "~${Formats.date(end, zone)}$soon"
    }

    companion object {
        private const val HOUR = 60 * 60 * 1000L
        private const val DAY = 24 * HOUR
        private const val MAX_SESSION_DAYS = 180L
        private const val EXTRA_LOGIN_OK = "login_ok"
        private const val EXTRA_LOGIN_MESSAGE = "login_message"

        /** Ritorno dal login: riapre questa schermata (o quella già aperta) con l'esito. */
        fun loginResultIntent(context: Context, ok: Boolean, message: String): Intent =
            Intent(context, VolvoSettingsActivity::class.java)
                .putExtra(EXTRA_LOGIN_OK, ok)
                .putExtra(EXTRA_LOGIN_MESSAGE, message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
