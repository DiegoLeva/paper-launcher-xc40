package com.matteolobello.launcher.volvo.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.View
import com.matteolobello.launcher.R
import com.matteolobello.launcher.volvo.widget.WidgetFonts
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Disegna «Account Volvo» in `app/build/volvo-account/`: sul telefono la schermata ha
 * FLAG_SECURE e non si può catturare. Chiavi finte, carattere di ripiego.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xxhdpi")
class AccountScreenRenderTest {

    private val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.VolvoWidgetScreen)
    private val outDir = File("build/volvo-account").apply { mkdirs() }

    private fun screen(): AccountScreen = AccountScreen(context, WidgetFonts.fallback()).apply {
        apiKey.setText("0a1b2c3d4e5f60718293a4b5c6d7e8f9")
        clientId.setText("vid-dc-0000000000")
        clientSecret.setText("segreto-finto-di-prova")
        setSecretVisible(false)
        setLoginMode(webView = false)
        specCalls.text = "214 / 10.000"
        version.text = "PAPER XC40 · V2.0.0 (20000)"
    }

    private fun save(ui: AccountScreen, name: String) {
        val content = ui.root.getChildAt(0)
        val w = context.resources.displayMetrics.widthPixels
        content.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        val bitmap = Bitmap.createBitmap(content.measuredWidth, content.measuredHeight, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(ui.palette.background)
            content.draw(this)
        }
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, File(outDir, "$name.png").outputStream())
    }

    @Test
    fun afterLogin() {
        val ui = screen()
        ui.setStatus(AccountScreen.Led.OK, "ACCESSO EFFETTUATO", "Volvo ID collegato. Dati dell'auto letti: il widget è aggiornato.")
        ui.specLogin.text = "COLLEGATO"
        ui.specExpiry.text = "~17/06/2027"
        ui.specVehicle.text = "XC40 · 2023 · …0001"
        ui.specUpdated.text = "OGGI 10:42"
        ui.setTestResult("CONNESSIONE OK · 1 AUTO TROVATA", warn = false)
        save(ui, "dopo_il_login")
    }

    @Test
    fun keysMissing() {
        val ui = screen()
        ui.apiKey.setText("")
        ui.clientId.setText("")
        ui.clientSecret.setText("")
        ui.setStatus(
            AccountScreen.Led.OFF, "CHIAVI DA INSERIRE",
            "Inserisci VCC API key, client ID e client secret del portale Volvo, poi accedi con Volvo ID.",
        )
        ui.specLogin.text = "CHIAVI MANCANTI"
        ui.testButton.visibility = View.GONE
        ui.widgetLink.visibility = View.GONE
        ui.logout.visibility = View.GONE
        ui.setAdvancedVisible(true)
        save(ui, "chiavi_da_inserire")
    }

    @Test
    fun loginFailed() {
        val ui = screen()
        ui.setStatus(AccountScreen.Led.WARN, "ACCESSO NON RIUSCITO", "Volvo ID ha rifiutato l'accesso: controlla client ID e indirizzo di ritorno.")
        ui.specLogin.text = "NON COLLEGATO"
        ui.testButton.visibility = View.GONE
        ui.widgetLink.visibility = View.GONE
        save(ui, "accesso_non_riuscito")
    }
}
