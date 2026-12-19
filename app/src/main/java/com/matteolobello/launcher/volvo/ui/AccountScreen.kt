package com.matteolobello.launcher.volvo.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.matteolobello.launcher.volvo.widget.WidgetFonts
import com.matteolobello.launcher.volvo.widget.WidgetPalette
import kotlin.math.roundToInt

/**
 * Viste di «Account Volvo» nello stile del widget e della pagina di ritorno dal login: fondo
 * scuro, maiuscole strette, cornici ramate, spia quadrata e righe tecniche a spaziatura fissa.
 * Qui c'è solo il disegno: la logica è in [VolvoSettingsActivity]. Così la schermata si prova
 * anche in un test, senza Keystore e senza telefono (sul telefono ha FLAG_SECURE).
 */
class AccountScreen(private val context: Context, private val fonts: WidgetFonts.Faces) {

    enum class Led { OK, WARN, OFF }

    val palette = WidgetPalette.DEFAULT
    private val track = 0xFF2A2825.toInt()
    private val mono: Typeface = Typeface.MONOSPACE
    private val density = context.resources.displayMetrics.density

    val root: ScrollView

    lateinit var closeButton: TextView
    lateinit var led: View
    lateinit var statusTitle: TextView
    lateinit var statusLead: TextView
    private lateinit var progress: FrameLayout
    private lateinit var progressBar: View
    private var progressAnim: ObjectAnimator? = null
    lateinit var specLogin: TextView
    lateinit var specExpiry: TextView
    lateinit var specVehicle: TextView
    lateinit var specUpdated: TextView
    lateinit var specCalls: TextView
    lateinit var loginButton: TextView
    lateinit var testButton: TextView
    lateinit var testResult: TextView
    lateinit var widgetLink: View

    lateinit var apiKey: EditText
    lateinit var clientId: EditText
    lateinit var clientSecret: EditText
    lateinit var secretToggle: TextView

    lateinit var background: SwitchCompat

    lateinit var advancedToggle: TextView
    lateinit var advanced: LinearLayout
    lateinit var redirectUri: EditText
    lateinit var modeBrowser: TextView
    lateinit var modeWebView: TextView
    lateinit var scopes: EditText
    lateinit var vin: EditText
    lateinit var pickVehicle: View

    lateinit var logout: View
    lateinit var version: TextView

    init {
        root = ScrollView(context).apply {
            setBackgroundColor(palette.background)
            isFillViewport = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(16f), dp(16f), dp(28f))
        }
        root.addView(col)

        col.addView(header())
        col.addView(statusPanel(), matchWrap().apply { topMargin = dp(20f) })

        col.addView(section("CHIAVI DEL PORTALE"))
        col.addView(note("Copiale da developer.volvocars.com aperto su questo telefono. Restano cifrate qui: non passano da chat o email."))
        apiKey = field(col, "VCC API KEY · PRIMARY", "Chiave «Primary» dell'applicazione")
        clientId = field(col, "CLIENT ID", "vid-dc-…")
        clientSecret = field(col, "CLIENT SECRET", "Client secret", secret = true)

        col.addView(section("AGGIORNAMENTO"))
        background = SwitchCompat(context).apply {
            text = "Aggiorna da solo ogni 30 minuti"
            setTextColor(palette.text)
            typeface = fonts.regular
            letterSpacing = 0.02f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            minHeight = dp(48f)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(palette.accent, palette.muted),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(palette.border, track),
            )
        }
        col.addView(background)
        col.addView(note("Spento: il widget mostra gli ultimi dati letti, tocca «VOLVO» per aggiornarli."))

        advancedToggle = label("AVANZATE  ▾", 12f, palette.muted, fonts.medium, 0.24f).apply {
            setPadding(0, dp(28f), 0, dp(10f))
        }
        col.addView(advancedToggle)
        advanced = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        col.addView(advanced)
        redirectUri = field(advanced, "INDIRIZZO DI RITORNO", "https://…/callback/")
        advanced.addView(fieldLabel("ACCESSO"))
        val modes = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        modeBrowser = chip("BROWSER")
        modeWebView = chip("DENTRO L'APP")
        modes.addView(modeBrowser, LinearLayout.LayoutParams(0, dp(44f), 1f).apply { marginEnd = dp(6f) })
        modes.addView(modeWebView, LinearLayout.LayoutParams(0, dp(44f), 1f))
        advanced.addView(modes)
        scopes = field(advanced, "SCOPE", "openid conve:…", multiline = true)
        vin = field(advanced, "VIN", "Trovato in automatico")
        pickVehicle = link("SCEGLI L'AUTO", palette.text)
        advanced.addView(pickVehicle)

        logout = link("ESCI DA VOLVO ID", palette.accent).apply { setPadding(0, dp(28f), 0, dp(8f)) }
        col.addView(logout)
        version = label("", 10f, palette.muted, mono, 0.12f).apply { setPadding(0, dp(24f), 0, 0) }
        col.addView(version)
    }

    // --- stato ---

    fun setStatus(led: Led, title: String, lead: String) {
        val color = when (led) {
            Led.OK -> palette.text
            Led.WARN -> palette.accent
            Led.OFF -> palette.muted
        }
        this.led.background = GradientDrawable().apply {
            setColor(color)
            setStroke(dp(3f), track)
        }
        statusTitle.text = title
        statusTitle.setTextColor(if (led == Led.WARN) palette.accent else palette.text)
        statusLead.text = lead
    }

    /** Barra che scorre sotto lo stato mentre si aspetta Volvo. */
    fun setBusy(busy: Boolean) {
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        progressAnim?.cancel()
        progressAnim = null
        if (!busy) return
        progress.post {
            val w = progress.width.toFloat()
            if (w <= 0f) return@post
            progressAnim = ObjectAnimator.ofFloat(progressBar, View.TRANSLATION_X, -w * 0.4f, w).apply {
                duration = 1400L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
        }
    }

    fun setTestResult(text: String, warn: Boolean) {
        testResult.text = text
        testResult.setTextColor(if (warn) palette.accent else palette.text)
        testResult.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    fun setLoginMode(webView: Boolean) {
        listOf(modeBrowser to !webView, modeWebView to webView).forEach { (chip, on) ->
            chip.background = outline(if (on) palette.accent else palette.border, if (on) 2f else 1f)
            chip.setTextColor(if (on) palette.text else palette.muted)
        }
    }

    fun setAdvancedVisible(show: Boolean) {
        advanced.visibility = if (show) View.VISIBLE else View.GONE
        advancedToggle.text = if (show) "AVANZATE  ▴" else "AVANZATE  ▾"
    }

    fun setSecretVisible(visible: Boolean) {
        val selection = clientSecret.selectionEnd
        clientSecret.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            if (visible) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
        clientSecret.typeface = mono
        if (selection >= 0) clientSecret.setSelection(selection.coerceAtMost(clientSecret.length()))
        secretToggle.text = if (visible) "NASCONDI" else "MOSTRA"
    }

    // --- blocchi ---

    private fun header(): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        left.addView(label("VOLVO", 40f, palette.text, fonts.display, 0.34f))
        left.addView(View(context).apply { setBackgroundColor(palette.accent) }, LinearLayout.LayoutParams(dp(26f), dp(3f)).apply {
            topMargin = dp(8f)
            bottomMargin = dp(10f)
        })
        left.addView(label("PAPER XC40 · ACCOUNT VOLVO ID", 10f, palette.muted, mono, 0.18f))
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        closeButton = label("CHIUDI", 12f, palette.muted, fonts.medium, 0.22f).apply {
            setPadding(dp(16f), dp(8f), 0, dp(16f))
            contentDescription = "Chiudi"
        }
        row.addView(closeButton)
        return row
    }

    private fun statusPanel(): View {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = outline(palette.border, 1.5f)
            setPadding(dp(18f), dp(20f), dp(18f), dp(18f))
        }
        val statusRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        led = View(context)
        statusRow.addView(led, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { marginEnd = dp(12f) })
        statusTitle = label("", 26f, palette.text, fonts.display, 0.06f)
        statusRow.addView(statusTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(statusRow)
        statusLead = label("", 12.5f, palette.muted, mono, 0.02f).apply {
            setLineSpacing(0f, 1.35f)
            setPadding(0, dp(10f), 0, 0)
        }
        panel.addView(statusLead)

        progress = FrameLayout(context).apply {
            setBackgroundColor(track)
            visibility = View.GONE
        }
        progressBar = View(context).apply { setBackgroundColor(palette.accent) }
        panel.addView(progress, matchHeight(2f).apply { topMargin = dp(16f) })
        progress.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = ((r - l) * 0.4f).roundToInt()
            if (progressBar.layoutParams?.width != w) progressBar.layoutParams = FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        progress.addView(progressBar, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))

        val specs = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        specs.addView(rule())
        specLogin = spec(specs, "VOLVO ID")
        specExpiry = spec(specs, "ACCESSO VALIDO FINO AL")
        specVehicle = spec(specs, "AUTO")
        specUpdated = spec(specs, "ULTIMO DATO")
        specCalls = spec(specs, "CHIAMATE API OGGI")
        panel.addView(specs, matchWrap().apply { topMargin = dp(20f) })

        loginButton = button("ACCEDI CON VOLVO ID", primary = true)
        panel.addView(loginButton, matchHeight(56f).apply { topMargin = dp(22f) })
        testButton = button("PROVA CONNESSIONE", primary = false)
        panel.addView(testButton, matchHeight(52f).apply { topMargin = dp(10f) })
        testResult = label("", 12f, palette.text, mono, 0.04f).apply {
            setPadding(0, dp(12f), 0, 0)
            visibility = View.GONE
        }
        panel.addView(testResult)
        widgetLink = link("VEDI IL WIDGET CON I TUOI DATI", palette.text)
        panel.addView(widgetLink)
        return panel
    }

    private fun spec(parent: LinearLayout, name: String): TextView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, dp(10f))
        }
        row.addView(label(name, 10.5f, palette.muted, mono, 0.08f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = label("—", 10.5f, palette.text, mono, 0.08f).apply {
            gravity = Gravity.END
            setPadding(dp(12f), 0, 0, 0)
        }
        row.addView(value)
        parent.addView(row)
        parent.addView(rule())
        return value
    }

    private fun field(
        parent: LinearLayout,
        name: String,
        placeholder: String,
        secret: Boolean = false,
        multiline: Boolean = false,
    ): EditText {
        val labelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        labelRow.addView(fieldLabel(name), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val edit = EditText(context).apply {
            setTextColor(palette.text)
            setHintTextColor(0xFF5E564A.toInt())
            hint = placeholder
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            letterSpacing = 0.02f
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = outline(palette.border, 1f)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            if (multiline) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                minLines = 3
                gravity = Gravity.TOP or Gravity.START
            } else {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                    if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI
                isSingleLine = true
            }
            typeface = mono
            contentDescription = name
            setOnFocusChangeListener { v, focused ->
                v.background = outline(if (focused) palette.accent else palette.border, if (focused) 1.5f else 1f)
            }
        }
        if (secret) {
            secretToggle = label("MOSTRA", 10.5f, palette.text, fonts.medium, 0.2f).apply {
                setPadding(dp(12f), dp(14f), 0, dp(6f))
                contentDescription = "Mostra o nascondi il client secret"
            }
            labelRow.addView(secretToggle)
        }
        parent.addView(labelRow, matchWrap().apply { topMargin = dp(16f) })
        parent.addView(edit, matchWrap())
        return edit
    }

    private fun fieldLabel(name: String) = label(name, 10.5f, palette.muted, mono, 0.12f).apply {
        setPadding(0, dp(6f), 0, dp(6f))
    }

    private fun section(text: String): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(32f), 0, dp(8f))
        addView(label(text, 12f, palette.muted, fonts.medium, 0.28f))
        addView(View(context).apply { setBackgroundColor(palette.accent) }, LinearLayout.LayoutParams(dp(18f), dp(2f)).apply { topMargin = dp(6f) })
    }

    private fun note(text: String) = label(text, 11.5f, palette.muted, mono, 0.02f).apply {
        setLineSpacing(0f, 1.3f)
        setPadding(0, dp(2f), 0, dp(2f))
    }

    private fun chip(text: String) = label(text, 12f, palette.muted, fonts.medium, 0.18f).apply {
        gravity = Gravity.CENTER
    }

    private fun button(text: String, primary: Boolean): TextView = label(text, 15f, palette.text, fonts.medium, 0.16f).apply {
        gravity = Gravity.CENTER
        background = buttonBackground(primary)
        isClickable = true
        isFocusable = true
    }

    /** Cornice ramata; il pulsante principale ha la riga rossa sotto, come nella pagina di ritorno. */
    private fun buttonBackground(primary: Boolean): Drawable {
        val frame = outline(palette.border, 1.5f)
        val content: Drawable = if (primary) {
            LayerDrawable(arrayOf(frame, ColorDrawable(palette.accent))).apply {
                setLayerGravity(1, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                setLayerHeight(1, dp(3f))
                setLayerInset(1, dp(1.5f), 0, dp(1.5f), dp(1.5f))
            }
        } else frame
        return RippleDrawable(ColorStateList.valueOf(track), content, null)
    }

    private fun link(text: String, color: Int): View {
        // Sottolineatura rossa lunga quanto il testo: una riga in fondo allo sfondo.
        val underline = LayerDrawable(arrayOf(ColorDrawable(palette.accent))).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, dp(2f))
        }
        val item = label(text, 12f, color, fonts.medium, 0.2f).apply {
            background = underline
            setPadding(0, 0, 0, dp(6f))
            isClickable = true
            isFocusable = true
            contentDescription = text
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16f), 0, dp(8f))
            addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }.also { wrapper ->
            // Il tocco va sul testo sottolineato, non su tutta la riga.
            wrapper.tag = item
        }
    }

    /** Il pezzo toccabile di un link creato da [link]. */
    fun clickable(link: View): View = link.tag as? View ?: link

    private fun rule() = View(context).apply { setBackgroundColor(track) }.also {
        it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
    }

    private fun label(text: String, size: Float, color: Int, face: Typeface, spacing: Float) = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = face
        letterSpacing = spacing
    }

    private fun outline(color: Int, widthDp: Float) = GradientDrawable().apply {
        setColor(palette.background)
        setStroke(dp(widthDp), color)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun matchHeight(heightDp: Float) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))

    private fun dp(value: Float): Int = (value * density).roundToInt().coerceAtLeast(1)
}
