package com.matteolobello.launcher.volvo.widget

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.api.CommandOutcome
import com.matteolobello.launcher.volvo.api.CommandResult
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.data.Endpoint
import com.matteolobello.launcher.volvo.data.RefreshTrigger
import com.matteolobello.launcher.volvo.ui.CardStateMapper
import com.matteolobello.launcher.volvo.ui.CommandLabels
import com.matteolobello.launcher.volvo.ui.CommandRunner
import com.matteolobello.launcher.volvo.ui.CommandsUi
import com.matteolobello.launcher.volvo.ui.HoldCommandButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Si apre toccando un comando sul widget: un widget non può «tenere premuto», quindi la
 * conferma (700 ms, impronta dove serve) avviene qui, nei colori scelti per il widget.
 */
class VolvoWidgetActionActivity : AppCompatActivity() {

    private lateinit var module: VolvoModule
    private lateinit var runner: CommandRunner
    private lateinit var palette: WidgetPalette
    private lateinit var fonts: WidgetFonts.Faces
    private lateinit var content: LinearLayout
    private lateinit var message: TextView
    private var commands: CommandsUi? = null
    private var engineMinutes = 10
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        module = VolvoModule.get(this)
        palette = WidgetAppearanceStore(module.prefs).load().palette
        fonts = WidgetFonts.get(this)
        // BiometricPrompt va creato qui, prima che l'activity sia avviata.
        runner = CommandRunner(this, module.repository) { module.repository.snapshot.value.commandAccessibility }

        val root = FrameLayout(this).apply {
            background = ColorDrawable(0xA6000000.toInt())
            setOnClickListener { finish() }
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.background)
                setStroke(dp(1.5f), palette.border)
            }
            setPadding(dp(20f), dp(18f), dp(20f), dp(18f))
            isClickable = true
        }
        root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            setMargins(dp(10f), 0, dp(10f), dp(10f))
        })
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        panel.addView(header())
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(content)
        message = label("", 13f, palette.text, fonts.regular, 0.06f).apply {
            visibility = View.GONE
            setPadding(0, dp(14f), 0, 0)
        }
        panel.addView(message)
        setContentView(root)

        lifecycleScope.launch {
            module.repository.loadCache()
            val input = withContext(Dispatchers.IO) { WidgetUpdater.currentInput(module) }
            commands = CardStateMapper.map(input).commands
            val requested = intent.getStringExtra(EXTRA_COMMAND)?.let { name -> VolvoCommand.entries.firstOrNull { it.name == name } }
            show(requested)

            // Elenco comandi e stato del motore possono essere vecchi: li riscarica e, se è
            // cambiato qualcosa e nessun invio è in corso, ridisegna i pulsanti.
            module.repository.refreshEndpoints(setOf(Endpoint.ENGINE_STATUS, Endpoint.COMMANDS))
            val fresh = withContext(Dispatchers.IO) { CardStateMapper.map(WidgetUpdater.currentInput(module)).commands }
            if (fresh != commands && !busy) {
                commands = fresh
                show(requested)
            }
        }
    }

    private fun header(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(label("VOLVO", 22f, palette.text, fonts.bold, 0.34f))
        left.addView(View(this).apply { setBackgroundColor(palette.accent) }, LinearLayout.LayoutParams(dp(26f), dp(3f)).apply {
            topMargin = dp(6f)
        })
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(label("CHIUDI", 12f, palette.muted, fonts.medium, 0.2f).apply {
            setPadding(dp(12f), dp(6f), 0, dp(12f))
            setOnClickListener { finish() }
        })
        return row
    }

    /** [command] null o non disponibile: tutti i comandi, più aggiorna, aspetto e account. */
    private fun show(command: VolvoCommand?) {
        content.removeAllViews()
        val c = commands
        val all = c?.let { it.primary + it.overflow }.orEmpty()
        if (c == null || !c.enabled) {
            content.addView(title("ACCESSO NECESSARIO"))
            content.addView(hint("ACCEDI CON VOLVO ID DALLE IMPOSTAZIONI"))
            content.addView(links(listOf("ACCOUNT VOLVO" to { openAccount() })))
            return
        }
        val single = command?.takeIf { it in all }
        if (single != null) {
            content.addView(title(CommandLabels.description(single).uppercase(Locale.ITALIAN)))
            content.addView(hint("TIENI PREMUTO PER INVIARE"))
            content.addView(grid(listOf(single), columns = 1))
            content.addView(links(listOf("ALTRI COMANDI" to { show(null) })))
        } else {
            content.addView(title("COMANDI"))
            content.addView(hint("TIENI PREMUTO PER INVIARE"))
            content.addView(grid(all.filter { it != VolvoCommand.ENGINE_START }, columns = 3))
            if (VolvoCommand.ENGINE_START in all) {
                content.addView(engineRow())
            }
            content.addView(links(listOf(
                "AGGIORNA" to { refresh() },
                "ASPETTO" to { openAppearance() },
                "ACCOUNT" to { openAccount() },
            )))
        }
        c.climateText?.let { showMessage(it, palette.muted) }
        if (c.waitSeconds > 0) showMessage("Limite di 10 comandi al minuto: attendi ${c.waitSeconds} s", palette.accent)
    }

    private fun grid(list: List<VolvoCommand>, columns: Int): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }
        val enabled = (commands?.waitSeconds ?: 0) == 0
        list.chunked(columns).forEach { rowCommands ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowCommands.forEach { command ->
                row.addView(button(command) { null }.apply { isEnabled = enabled }, cellParams())
            }
            repeat(columns - rowCommands.size) { row.addView(View(this), cellParams()) }
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6f)
            })
        }
        return box
    }

    private fun engineRow(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        box.addView(hint("AVVIO MOTORE · DURATA"))
        val choices = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        val options = listOf(5, 10, 15)
        val views = options.map { minutes -> label("$minutes MIN", 12f, palette.text, fonts.medium, 0.2f) }
        fun refreshChoices() {
            views.forEachIndexed { i, v ->
                v.background = outline(if (options[i] == engineMinutes) palette.accent else palette.border)
            }
        }
        views.forEachIndexed { i, v ->
            v.gravity = Gravity.CENTER
            v.setPadding(0, dp(10f), 0, dp(10f))
            v.setOnClickListener {
                engineMinutes = options[i]
                refreshChoices()
            }
            choices.addView(v, cellParams())
        }
        refreshChoices()
        box.addView(choices)
        val enabled = (commands?.waitSeconds ?: 0) == 0
        box.addView(button(VolvoCommand.ENGINE_START) { engineMinutes }.apply { isEnabled = enabled })
        return box
    }

    private fun button(command: VolvoCommand, minutes: () -> Int?): HoldCommandButton =
        HoldCommandButton(this).apply {
            applyPalette(palette.text, palette.accent, palette.empty, ripple(outline(palette.border)), fonts.medium)
            bind(CommandLabels.icon(command), CommandLabels.label(command).uppercase(Locale.ITALIAN), CommandLabels.description(command))
            onShortTap = { showMessage("Tieni premuto per inviare «${CommandLabels.description(command)}»", palette.muted) }
            onConfirmed = { run(command, minutes(), this) }
        }

    private fun run(command: VolvoCommand, minutes: Int?, button: HoldCommandButton) {
        runner.run(command, minutes, object : CommandRunner.Listener {
            override fun onSending() {
                busy = true
                button.showSending()
                showMessage("Invio di «${CommandLabels.description(command)}»…", palette.muted)
            }

            override fun onResult(result: CommandResult) {
                busy = false
                val color = when (result.outcome) {
                    CommandOutcome.DONE -> palette.text
                    CommandOutcome.PENDING -> palette.muted
                    CommandOutcome.FAILED -> palette.accent
                }
                button.showResult(result.text, color)
                showMessage(
                    listOfNotNull("${CommandLabels.description(command)}: ${result.text}", result.detail?.takeIf { it.isNotBlank() })
                        .joinToString(" · "),
                    color,
                )
                WidgetUpdater.requestUpdate(this@VolvoWidgetActionActivity)
                if (result.outcome != CommandOutcome.FAILED) {
                    lifecycleScope.launch {
                        delay(CLOSE_AFTER_MILLIS)
                        finish()
                    }
                }
            }

            override fun onCancelled(message: String?) {
                busy = false
                button.reset()
                if (message != null) showMessage(message, palette.accent)
            }
        })
    }

    private fun refresh() {
        showMessage("Aggiornamento in corso…", palette.muted)
        module.appScope.launch { module.repository.refresh(RefreshTrigger.MANUAL) }
        lifecycleScope.launch {
            delay(900L)
            finish()
        }
    }

    private fun openAppearance() {
        startActivity(VolvoWidgetSettingsActivity.intent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun openAccount() {
        WidgetUpdater.accountIntent(this).send()
        finish()
    }

    // --- viste ---

    private fun showMessage(text: String, color: Int) {
        message.text = text
        message.setTextColor(color)
        message.visibility = View.VISIBLE
    }

    private fun title(text: String) = label(text, 20f, palette.text, fonts.medium, 0.06f).apply {
        setPadding(0, dp(18f), 0, 0)
    }

    private fun hint(text: String) = label(text, 11f, palette.muted, fonts.regular, 0.2f).apply {
        setPadding(0, dp(4f), 0, 0)
    }

    /** Link in maiuscolo sottolineati in accento, come «PORTAMI LÌ». */
    private fun links(items: List<Pair<String, () -> Unit>>): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14f), 0, 0)
        }
        items.forEach { (text, action) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8f), dp(22f), dp(8f))
                setOnClickListener { action() }
                contentDescription = text.lowercase(Locale.ITALIAN)
            }
            val tv = label(text, 12f, palette.text, fonts.medium, 0.2f)
            item.addView(tv)
            item.addView(View(this).apply { setBackgroundColor(palette.accent) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2f)).apply {
                topMargin = dp(3f)
            })
            row.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return row
    }

    private fun label(text: String, size: Float, color: Int, face: Typeface, spacing: Float) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        typeface = face
        letterSpacing = spacing
    }

    private fun outline(color: Int) = GradientDrawable().apply {
        setColor(palette.background)
        setStroke(dp(1.5f), color)
    }

    private fun ripple(base: Drawable) = RippleDrawable(ColorStateList.valueOf(palette.strong and 0x33FFFFFF), base, null)

    private fun cellParams() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginStart = dp(3f)
        marginEnd = dp(3f)
    }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    companion object {
        private const val EXTRA_COMMAND = "command"
        private const val CLOSE_AFTER_MILLIS = 2_500L

        fun intent(context: Context, command: VolvoCommand?): Intent =
            Intent(context, VolvoWidgetActionActivity::class.java)
                .setData(Uri.parse("paperxc40-widget://action/" + (command?.name ?: "menu")))
                .putExtra(EXTRA_COMMAND, command?.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
