package com.matteolobello.launcher.volvo.ui

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.matteolobello.launcher.BuildConfig
import com.matteolobello.launcher.R
import com.matteolobello.launcher.volvo.VolvoConstants
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.api.ApiException
import com.matteolobello.launcher.volvo.auth.AuthException
import com.matteolobello.launcher.volvo.auth.AuthState
import com.matteolobello.launcher.volvo.auth.LoginFlow
import com.matteolobello.launcher.volvo.auth.TokenSet
import com.matteolobello.launcher.volvo.data.LoginMode
import com.matteolobello.launcher.volvo.data.VolvoConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Configurazione Volvo: API key, client ID e secret (salvati cifrati), login, prova di
 * connessione, uscita, stato dell'accesso e sezione «Avanzate».
 */
class VolvoSettingsActivity : AppCompatActivity() {

    private lateinit var module: VolvoModule

    private lateinit var apiKey: EditText
    private lateinit var clientId: EditText
    private lateinit var clientSecret: EditText
    private lateinit var redirectUri: EditText
    private lateinit var loginBrowser: RadioButton
    private lateinit var loginWebView: RadioButton
    private lateinit var loginButton: Button
    private lateinit var testButton: Button
    private lateinit var testResult: TextView
    private lateinit var logoutButton: Button
    private lateinit var statusLogin: TextView
    private lateinit var statusExpiry: TextView
    private lateinit var statusCalls: TextView
    private lateinit var statusVersion: TextView
    private lateinit var advancedToggle: TextView
    private lateinit var advanced: View
    private lateinit var scopes: EditText
    private lateinit var vin: EditText
    private lateinit var pickVehicle: Button
    private lateinit var background: CompoundButton

    /** Il VIN si salva solo se è stato toccato: altrimenti resta quello trovato in automatico. */
    private var vinEdited = false
    private var filling = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Niente screenshot né anteprima nelle app recenti: la schermata mostra le credenziali.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_volvo_settings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Impostazioni Volvo"

        module = VolvoModule.get(this)
        apiKey = findViewById(R.id.settings_api_key)
        clientId = findViewById(R.id.settings_client_id)
        clientSecret = findViewById(R.id.settings_client_secret)
        redirectUri = findViewById(R.id.settings_redirect_uri)
        loginBrowser = findViewById(R.id.settings_login_browser)
        loginWebView = findViewById(R.id.settings_login_webview)
        loginButton = findViewById(R.id.settings_login)
        testButton = findViewById(R.id.settings_test)
        testResult = findViewById(R.id.settings_test_result)
        logoutButton = findViewById(R.id.settings_logout)
        statusLogin = findViewById(R.id.settings_status_login)
        statusExpiry = findViewById(R.id.settings_status_expiry)
        statusCalls = findViewById(R.id.settings_status_calls)
        statusVersion = findViewById(R.id.settings_status_version)
        advancedToggle = findViewById(R.id.settings_advanced_toggle)
        advanced = findViewById(R.id.settings_advanced)
        scopes = findViewById(R.id.settings_scopes)
        vin = findViewById(R.id.settings_vin)
        pickVehicle = findViewById(R.id.settings_pick_vehicle)
        background = findViewById(R.id.settings_background)

        fill(module.configStore.load())

        vin.doAfterTextChanged { if (!filling) vinEdited = true }
        loginButton.setOnClickListener { login() }
        testButton.setOnClickListener { testConnection() }
        logoutButton.setOnClickListener { confirmLogout() }
        pickVehicle.setOnClickListener { pickVehicle() }
        advancedToggle.setOnClickListener { toggleAdvanced() }
        background.setOnCheckedChangeListener { _, _ -> if (!filling) save() }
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

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun fill(config: VolvoConfig) {
        filling = true
        apiKey.setText(config.apiKey)
        clientId.setText(config.clientId)
        clientSecret.setText(config.clientSecret)
        redirectUri.setText(config.redirectUri)
        loginBrowser.isChecked = config.loginMode == LoginMode.BROWSER
        loginWebView.isChecked = config.loginMode == LoginMode.WEBVIEW
        scopes.setText(config.scopes)
        vin.setText(config.vin.orEmpty())
        background.isChecked = config.backgroundRefresh
        filling = false
        vinEdited = false
    }

    private fun formConfig(current: VolvoConfig): VolvoConfig = VolvoConfig(
        apiKey = apiKey.text.toString().trim(),
        clientId = clientId.text.toString().trim(),
        clientSecret = clientSecret.text.toString().trim(),
        redirectUri = redirectUri.text.toString().trim().ifEmpty { VolvoConstants.DEFAULT_REDIRECT_URI },
        scopes = scopes.text.toString().trim().replace(Regex("\\s+"), " ")
            .ifEmpty { VolvoConstants.DEFAULT_SCOPE_STRING },
        vin = if (vinEdited) vin.text.toString().trim().ifEmpty { null } else current.vin,
        loginMode = if (loginWebView.isChecked) LoginMode.WEBVIEW else LoginMode.BROWSER,
        backgroundRefresh = background.isChecked,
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
            Toast.makeText(this, "Compila VCC API key, client ID e client secret", Toast.LENGTH_LONG).show()
            return
        }
        LoginFlow.start(this)
    }

    private fun testConnection() {
        save()
        if (module.auth.state.value !is AuthState.LoggedIn) {
            testResult.text = "Prima accedi con Volvo ID"
            return
        }
        testButton.isEnabled = false
        testResult.text = "Prova in corso…"
        lifecycleScope.launch {
            val text = try {
                val n = module.repository.testConnection()
                "Connessione riuscita: " + if (n == 1) "1 auto trovata" else "$n auto trovate"
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                "Volvo ID: ${e.message}"
            } catch (e: ApiException.Unauthorized) {
                "Non autorizzato: controlla la VCC API key"
            } catch (e: ApiException.Forbidden) {
                "Accesso negato: ${e.message}"
            } catch (e: ApiException) {
                e.message ?: "Errore"
            }
            testResult.text = text
            testButton.isEnabled = true
            updateStatus()
        }
    }

    private fun pickVehicle() {
        save()
        if (module.auth.state.value !is AuthState.LoggedIn) {
            Toast.makeText(this, "Prima accedi con Volvo ID", Toast.LENGTH_SHORT).show()
            return
        }
        pickVehicle.isEnabled = false
        lifecycleScope.launch {
            val vins = try {
                module.repository.discoverVehicles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@VolvoSettingsActivity, e.message ?: "Errore", Toast.LENGTH_LONG).show()
                null
            }
            pickVehicle.isEnabled = true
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
                    vin.setText(chosen)
                    filling = false
                    vinEdited = false
                }
                .setNegativeButton("Annulla", null)
                .show()
        }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Uscire da Volvo ID?")
            .setMessage("I dati dell'auto salvati sul telefono vengono cancellati. La configurazione resta.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Esci") { _, _ ->
                LoginFlow.logout(this)
                testResult.text = ""
                updateStatus()
            }
            .show()
    }

    private fun toggleAdvanced() {
        val show = advanced.visibility != View.VISIBLE
        advanced.visibility = if (show) View.VISIBLE else View.GONE
        advancedToggle.text = if (show) "Avanzate ▴" else "Avanzate ▾"
    }

    private fun updateStatus() {
        val state = module.auth.state.value
        val tokens = module.auth.currentTokens()
        statusLogin.text = when (state) {
            AuthState.NotConfigured -> "Inserisci VCC API key, client ID e client secret"
            AuthState.LoggedOut -> "Non collegato a Volvo ID"
            AuthState.SessionExpired -> "Sessione scaduta: accedi di nuovo"
            is AuthState.LoggedIn -> "Collegato a Volvo ID"
        }
        statusExpiry.text = expiryText(tokens)
        statusExpiry.visibility = if (statusExpiry.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val calls = module.callCounter.countToday()
        statusCalls.text = "Chiamate API oggi: ${Formats.integer(calls.toDouble())} su 10.000" +
            if (module.callCounter.isSoftLimitReached) " (aggiornamento automatico in pausa)" else ""
        statusVersion.text = "Versione ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        logoutButton.visibility = if (tokens != null || state == AuthState.SessionExpired) View.VISIBLE else View.GONE
        loginButton.text = if (state is AuthState.LoggedIn) "Accedi di nuovo con Volvo ID" else "Accedi con Volvo ID"
    }

    private fun expiryText(tokens: TokenSet?): String {
        tokens ?: return ""
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        if (tokens.isRememberMeMissing) {
            val end = tokens.refreshExpiresAtMillis ?: (tokens.loginAtMillis + 12 * HOUR)
            return "Senza «Ricordami» l'accesso scade presto (al più tardi il ${Formats.date(end, zone)} " +
                "alle ${Formats.time(end, zone)}). Accedi di nuovo spuntando «Ricordami»."
        }
        val absolute = tokens.loginAtMillis + MAX_SESSION_DAYS * DAY
        val end = listOfNotNull(tokens.refreshExpiresAtMillis, absolute).minOrNull() ?: absolute
        val soon = if (tokens.isReloginSoon(now)) " Tra poco servirà un nuovo accesso." else ""
        return "Accesso valido fino al ${Formats.date(end, zone)} circa (si rinnova usando l'app, " +
            "massimo 180 giorni dal login).$soon"
    }

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val DAY = 24 * HOUR
        const val MAX_SESSION_DAYS = 180L
    }
}
