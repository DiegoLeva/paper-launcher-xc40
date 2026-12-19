package com.matteolobello.launcher.volvo.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.ui.BackgroundRefresh
import com.matteolobello.launcher.volvo.ui.CardMode
import com.matteolobello.launcher.volvo.ui.VolvoSettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * «Widget Volvo»: stile 1, 2 o 3 e i quattro colori, così il widget segue il tema del launcher.
 * È anche la schermata di configurazione del widget (riconfigurabile dal launcher).
 */
class VolvoWidgetSettingsActivity : AppCompatActivity() {

    /** I colori della schermata restano quelli di base; l'anteprima mostra quelli scelti. */
    private val chrome = WidgetPalette.DEFAULT

    private lateinit var module: VolvoModule
    private lateinit var store: WidgetAppearanceStore
    private lateinit var fonts: WidgetFonts.Faces
    private lateinit var appearance: WidgetAppearance

    private lateinit var preview: ImageView
    private lateinit var previewNote: TextView
    private var content: WidgetContent? = null
    private var renderJob: Job? = null

    private val styleTiles = LinkedHashMap<WidgetStyle, View>()
    private val hexFields = LinkedHashMap<ColorRole, EditText>()
    private val swatches = LinkedHashMap<ColorRole, View>()
    private var settingText = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        module = VolvoModule.get(this)
        store = WidgetAppearanceStore(module.prefs)
        fonts = WidgetFonts.get(this)
        appearance = store.load()

        // Aperta dal launcher come configurazione: il widget va aggiunto anche se si esce subito.
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        }

        setContentView(build())
        lifecycleScope.launch {
            val real = WidgetUpdater.content(this@VolvoWidgetSettingsActivity, module)
            val usable = real.mode == CardMode.CONTENT
            content = if (usable) real else WidgetContentMapper.sample()
            previewNote.text = if (usable) "ANTEPRIMA CON I DATI DELLA TUA AUTO" else "ANTEPRIMA CON DATI DI ESEMPIO"
            renderPreview()
        }
        // I caratteri arrivano anche senza widget nella home: una volta salvati si ridisegna tutto.
        if (!fonts.complete) {
            lifecycleScope.launch {
                if (WidgetFonts.downloadMissing(applicationContext)) {
                    WidgetUpdater.requestUpdate(applicationContext)
                    recreate()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderPreview()
    }

    private fun build(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(chrome.background)
            isFillViewport = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(20f), dp(20f), dp(28f))
        }
        scroll.addView(col)

        col.addView(label("WIDGET VOLVO", 24f, chrome.text, fonts.bold, 0.3f))
        col.addView(bar(), LinearLayout.LayoutParams(dp(26f), dp(3f)).apply { topMargin = dp(8f) })

        preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            contentDescription = "Anteprima del widget"
        }
        col.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420f)).apply { topMargin = dp(20f) })
        previewNote = label("", 10f, chrome.muted, fonts.regular, 0.2f).apply { setPadding(0, dp(8f), 0, 0) }
        col.addView(previewNote)

        col.addView(section("STILE"))
        WidgetStyle.entries.forEach { style ->
            val tile = styleTile(style)
            styleTiles[style] = tile
            col.addView(tile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(5f)
            })
        }

        col.addView(section("TEMI RAPIDI"))
        val presets = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        WidgetPresets.all.forEach { preset -> presets.addView(presetChip(preset)) }
        col.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(presets)
        })

        col.addView(section("COLORI"))
        col.addView(label("Scrivi il codice esadecimale (#RRGGBB) del colore del tuo tema, o tocca un quadratino.", 12f, chrome.muted, fonts.regular, 0.02f))
        ColorRole.entries.forEach { role -> col.addView(colorRow(role)) }
        col.addView(link("RIPRISTINA I COLORI DI BASE") { applyAppearance(appearance.copy(palette = WidgetPalette.DEFAULT)) })

        col.addView(section("AGGIORNAMENTO"))
        val autoRefresh = SwitchCompat(this).apply {
            text = "Aggiorna da solo ogni 30 minuti"
            setTextColor(chrome.text)
            typeface = fonts.regular
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            minHeight = dp(48f)
        }
        col.addView(autoRefresh)
        col.addView(label("Senza, il widget mostra gli ultimi dati letti: tocca «VOLVO» in alto per aggiornarli.", 12f, chrome.muted, fonts.regular, 0.02f))
        lifecycleScope.launch {
            val config = withContext(Dispatchers.IO) { module.configStore.load() }
            autoRefresh.isChecked = config.backgroundRefresh
            autoRefresh.setOnCheckedChangeListener { _, checked -> setBackgroundRefresh(checked) }
        }

        col.addView(section("HOME"))
        val manager = AppWidgetManager.getInstance(this)
        if (manager.isRequestPinAppWidgetSupported) {
            col.addView(link("AGGIUNGI IL WIDGET ALLA HOME") {
                manager.requestPinAppWidget(ComponentName(this, VolvoWidgetProvider::class.java), null, null)
            })
        }
        val how = "aggiungi un widget dalla home e scegli «Volvo» di Paper XC40."
        col.addView(label(if (manager.isRequestPinAppWidgetSupported) "Oppure $how" else how.replaceFirstChar { it.uppercase() }, 12f, chrome.muted, fonts.regular, 0.02f))
        col.addView(link("ACCOUNT VOLVO E CHIAVI") { startActivity(Intent(this, VolvoSettingsActivity::class.java)) })

        refreshSelection()
        return scroll
    }

    // --- scelta ---

    private fun applyAppearance(next: WidgetAppearance) {
        if (next == appearance) return
        appearance = next
        store.save(next)
        refreshSelection()
        renderPreview()
        WidgetUpdater.requestUpdate(this)
    }

    private fun refreshSelection() {
        styleTiles.forEach { (style, tile) ->
            tile.background = outline(if (style == appearance.style) chrome.accent else chrome.border, if (style == appearance.style) 2f else 1.5f)
        }
        ColorRole.entries.forEach { role ->
            val color = appearance.palette.get(role)
            swatches[role]?.background = square(color)
            hexFields[role]?.let { field ->
                val hex = WidgetPalette.toHex(color)
                if (WidgetPalette.parseHex(field.text.toString()) != color) {
                    settingText = true
                    field.setText(hex)
                    settingText = false
                }
            }
        }
    }

    private fun setBackgroundRefresh(enabled: Boolean) {
        lifecycleScope.launch {
            val config = withContext(Dispatchers.IO) {
                val updated = module.configStore.load().copy(backgroundRefresh = enabled)
                module.configStore.save(updated)
                updated
            }
            BackgroundRefresh.apply(this@VolvoWidgetSettingsActivity, enabled && config.isComplete)
        }
    }

    private fun renderPreview() {
        if (!::preview.isInitialized) return
        val c = content ?: return
        val manager = AppWidgetManager.getInstance(this)
        val ids = WidgetUpdater.widgetIds(this)
        val (wDp, hDp) = if (ids.isNotEmpty()) WidgetUpdater.sizeDp(this, manager, ids.first()) else 360 to 420
        val viewW = preview.width.takeIf { it > 0 } ?: (resources.displayMetrics.widthPixels - dp(40f))
        val px = viewW / wDp.toFloat()
        val viewH = (hDp * px).roundToInt()
        if (preview.layoutParams.height != viewH) {
            preview.layoutParams.height = viewH
            preview.requestLayout()
        }
        val snapshot = appearance
        renderJob?.cancel()
        renderJob = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.Default) { WidgetRenderer(fonts).render(c, snapshot, viewW, viewH, px).bitmap }
            preview.setImageBitmap(bitmap)
        }
    }

    // --- viste ---

    private fun styleTile(style: WidgetStyle): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            minimumHeight = dp(56f)
            setOnClickListener { applyAppearance(appearance.copy(style = style)) }
            contentDescription = "Stile ${style.number}: ${style.title}"
        }
        row.addView(label(style.number.toString(), 34f, chrome.accent, fonts.display, 0f).apply {
            setPadding(0, 0, dp(16f), 0)
        })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(style.title.uppercase(), 15f, chrome.text, fonts.medium, 0.12f))
        texts.addView(label(style.subtitle, 12f, chrome.muted, fonts.regular, 0.02f))
        row.addView(texts)
        return row
    }

    private fun presetChip(preset: PalettePreset): View {
        val chip = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = outline(chrome.border, 1.5f)
            setOnClickListener { applyAppearance(appearance.copy(palette = preset.palette)) }
            contentDescription = "Tema ${preset.name}"
        }
        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(preset.palette.background, preset.palette.text, preset.palette.accent, preset.palette.border).forEach { color ->
            dots.addView(View(this).apply { background = square(color) }, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply {
                marginEnd = dp(3f)
            })
        }
        chip.addView(dots)
        chip.addView(label(preset.name.uppercase(), 11f, chrome.text, fonts.medium, 0.16f).apply { setPadding(0, dp(8f), 0, 0) })
        return chip.also {
            it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(5f)
            }
        }
    }

    private fun colorRow(role: ColorRole): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14f), 0, 0)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatch = View(this)
        swatches[role] = swatch
        row.addView(swatch, LinearLayout.LayoutParams(dp(32f), dp(32f)).apply { marginEnd = dp(12f) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(role.label.uppercase(), 12f, chrome.text, fonts.medium, 0.2f))
        texts.addView(label(role.hint, 11f, chrome.muted, fonts.regular, 0.02f))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val field = EditText(this).apply {
            setTextColor(chrome.text)
            setHintTextColor(chrome.muted)
            hint = "#RRGGBB"
            typeface = fonts.regular
            letterSpacing = 0.1f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(7))
            isSingleLine = true
            contentDescription = "Colore ${role.label}, codice esadecimale"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (settingText) return
                    val color = WidgetPalette.parseHex(s?.toString().orEmpty()) ?: return
                    applyAppearance(appearance.copy(palette = appearance.palette.with(role, color)))
                }
            })
        }
        hexFields[role] = field
        row.addView(field, LinearLayout.LayoutParams(dp(112f), ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(row)

        val suggestions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(44f), dp(6f), 0, 0)
        }
        WidgetPresets.suggestions[role].orEmpty().forEach { color ->
            suggestions.addView(View(this).apply {
                background = square(color)
                contentDescription = "${role.label} ${WidgetPalette.toHex(color)}"
                setOnClickListener { applyAppearance(appearance.copy(palette = appearance.palette.with(role, color))) }
            }, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginEnd = dp(8f) })
        }
        box.addView(suggestions)
        return box
    }

    private fun section(text: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(28f), 0, dp(10f))
        addView(label(text, 11f, chrome.muted, fonts.medium, 0.28f))
    }

    private fun link(text: String, action: () -> Unit): View {
        // Sottolineatura rossa lunga quanto il testo.
        val underline = LayerDrawable(arrayOf(ColorDrawable(chrome.accent))).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, dp(2f))
        }
        val item = label(text, 12f, chrome.text, fonts.medium, 0.2f).apply {
            background = underline
            setPadding(0, 0, 0, dp(5f))
            setOnClickListener { action() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14f), 0, dp(10f))
            addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun bar() = View(this).apply { setBackgroundColor(chrome.accent) }

    private fun label(text: String, size: Float, color: Int, face: Typeface, spacing: Float) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = face
        letterSpacing = spacing
    }

    private fun outline(color: Int, widthDp: Float) = GradientDrawable().apply {
        setColor(chrome.background)
        setStroke(dp(widthDp), color)
    }

    private fun square(color: Int) = GradientDrawable().apply {
        setColor(color)
        setStroke(dp(1f), chrome.muted)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

    companion object {
        fun intent(context: Context): Intent = Intent(context, VolvoWidgetSettingsActivity::class.java)
    }
}
