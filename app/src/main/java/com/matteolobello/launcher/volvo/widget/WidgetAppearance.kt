package com.matteolobello.launcher.volvo.widget

import com.matteolobello.launcher.volvo.data.KeyValueStore
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

/** I tre stili disegnati sulla tela delle proposte. */
enum class WidgetStyle(val number: Int, val title: String, val subtitle: String) {
    MANIFESTO(1, "Manifesto", "Un solo riquadro, numeri grandi"),
    TESSERE(2, "Tessere", "Riquadri separati, come la griglia della home"),
    STRUMENTI(3, "Quadro strumenti", "Elenco con i valori a destra");

    companion object {
        fun fromNumber(number: Int?): WidgetStyle = entries.firstOrNull { it.number == number } ?: MANIFESTO
    }
}

/**
 * I quattro colori scelti da Diego (come nel tema del launcher) e quelli che ne derivano.
 * Colori ARGB opachi; nessuna dipendenza da Android, così si prova su JVM.
 */
data class WidgetPalette(
    val text: Int,
    val accent: Int,
    val border: Int,
    val background: Int,
) {
    val isDark: Boolean get() = luminance(background) < 0.45

    /** Icone «bare»: bianche su fondo scuro, quasi nere su fondo chiaro. */
    val ink: Int get() = if (isDark) WHITE else NEAR_BLACK

    /** Didascalie: due terzi dal fondo verso il testo (#94866D con i colori di base). */
    val muted: Int get() = mix(background, text, 0.66f)

    /** Blocchi pieni della barra batteria (#E6DECD con i colori di base). */
    val strong: Int get() = mix(text, ink, 0.47f)

    /** Blocchi vuoti (#373532 con i colori di base). */
    val empty: Int get() = mix(background, ink, 0.125f)

    /** Puntini tra etichetta e valore nello stile 3. */
    val leader: Int get() = mix(background, text, 0.28f)

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val NEAR_BLACK = 0xFF141414.toInt()

        /** Colori misurati sulla home di Diego (Paper Launcher 1.19). */
        val DEFAULT = WidgetPalette(
            text = 0xFFD3C09A.toInt(),
            accent = 0xFFC73833.toInt(),
            border = 0xFFAB6242.toInt(),
            background = 0xFF191816.toInt(),
        )

        fun mix(from: Int, to: Int, t: Float): Int {
            fun ch(shift: Int): Int {
                val a = (from shr shift) and 0xFF
                val b = (to shr shift) and 0xFF
                return (a + (b - a) * t).roundToInt().coerceIn(0, 255)
            }
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /** Luminanza relativa sRGB (0 nero, 1 bianco). */
        fun luminance(color: Int): Double {
            fun lin(shift: Int): Double {
                val c = ((color shr shift) and 0xFF) / 255.0
                return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
        }

        /** «#C73833», «C73833» o «#c73833» → colore opaco; null se non valido. */
        fun parseHex(value: String): Int? {
            val hex = value.trim().removePrefix("#")
            if (hex.length != 6 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
            return (0xFF shl 24) or hex.toInt(16)
        }

        fun toHex(color: Int): String = String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)
    }
}

data class PalettePreset(val name: String, val palette: WidgetPalette)

object WidgetPresets {

    private fun p(text: Long, accent: Long, border: Long, background: Long) =
        WidgetPalette(text.toInt(), accent.toInt(), border.toInt(), background.toInt())

    val all: List<PalettePreset> = listOf(
        PalettePreset("Rame", WidgetPalette.DEFAULT),
        PalettePreset("Notte", p(0xFFE6DECD, 0xFFC73833, 0xFF4A4540, 0xFF000000)),
        PalettePreset("Carta", p(0xFF2B2620, 0xFFB3261E, 0xFF8C5A3C, 0xFFEFE8DA)),
        PalettePreset("Ardesia", p(0xFFDCE3EA, 0xFF4FA3D9, 0xFF5B6B7A, 0xFF15191D)),
        PalettePreset("Contrasto", p(0xFFF2F2F2, 0xFFFF4B3E, 0xFFF2F2F2, 0xFF000000)),
    )

    /** Colori proposti sotto ogni campo, oltre al codice esadecimale. */
    val suggestions: Map<ColorRole, List<Int>> = mapOf(
        ColorRole.TEXT to listOf(0xFFD3C09A, 0xFFE6DECD, 0xFFFFFFFF, 0xFFDCE3EA, 0xFF2B2620, 0xFF141414),
        ColorRole.ACCENT to listOf(0xFFC73833, 0xFFFF4B3E, 0xFFAB6242, 0xFFE0A526, 0xFF4FA3D9, 0xFF5BB974),
        ColorRole.BORDER to listOf(0xFFAB6242, 0xFFD3C09A, 0xFF4A4540, 0xFF5B6B7A, 0xFF8C5A3C, 0xFFF2F2F2),
        ColorRole.BACKGROUND to listOf(0xFF191816, 0xFF000000, 0xFF2C2A27, 0xFF15191D, 0xFFEFE8DA, 0xFFFFFFFF),
    ).mapValues { (_, list) -> list.map { it.toInt() } }
}

enum class ColorRole(val label: String, val hint: String) {
    TEXT("Testo", "Scritte e numeri"),
    ACCENT("Accento", "Trattino rosso, carburante, avvisi"),
    BORDER("Bordo", "Cornici e linee"),
    BACKGROUND("Sfondo", "Fondo del widget"),
}

fun WidgetPalette.get(role: ColorRole): Int = when (role) {
    ColorRole.TEXT -> text
    ColorRole.ACCENT -> accent
    ColorRole.BORDER -> border
    ColorRole.BACKGROUND -> background
}

fun WidgetPalette.with(role: ColorRole, color: Int): WidgetPalette = when (role) {
    ColorRole.TEXT -> copy(text = color)
    ColorRole.ACCENT -> copy(accent = color)
    ColorRole.BORDER -> copy(border = color)
    ColorRole.BACKGROUND -> copy(background = color)
}

data class WidgetAppearance(
    val style: WidgetStyle = WidgetStyle.MANIFESTO,
    val palette: WidgetPalette = WidgetPalette.DEFAULT,
)

/** Stile e colori nelle preferenze normali: non sono dati sensibili. */
class WidgetAppearanceStore(private val store: KeyValueStore) {

    fun load(): WidgetAppearance {
        val d = WidgetPalette.DEFAULT
        fun color(key: String, fallback: Int) = store.get(key)?.let { WidgetPalette.parseHex(it) } ?: fallback
        return WidgetAppearance(
            style = WidgetStyle.fromNumber(store.get(K_STYLE)?.toIntOrNull()),
            palette = WidgetPalette(
                text = color(K_TEXT, d.text),
                accent = color(K_ACCENT, d.accent),
                border = color(K_BORDER, d.border),
                background = color(K_BACKGROUND, d.background),
            ),
        )
    }

    fun save(appearance: WidgetAppearance) {
        store.put(K_STYLE, appearance.style.number.toString())
        store.put(K_TEXT, WidgetPalette.toHex(appearance.palette.text))
        store.put(K_ACCENT, WidgetPalette.toHex(appearance.palette.accent))
        store.put(K_BORDER, WidgetPalette.toHex(appearance.palette.border))
        store.put(K_BACKGROUND, WidgetPalette.toHex(appearance.palette.background))
    }

    companion object {
        const val K_STYLE = "widget_style"
        const val K_TEXT = "widget_color_text"
        const val K_ACCENT = "widget_color_accent"
        const val K_BORDER = "widget_color_border"
        const val K_BACKGROUND = "widget_color_background"
    }
}
