package com.matteolobello.launcher.volvo.widget

import android.content.Context
import android.graphics.Path
import android.graphics.Typeface
import android.provider.FontRequest
import android.provider.FontsContract
import android.util.Log
import androidx.core.graphics.PathParser
import com.matteolobello.launcher.volvo.VolvoModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumMap

/** Tracciati delle icone in una griglia 24×24, disegnati solo a tratto (stile «bare"). */
object WidgetIcons {

    private val DATA: Map<WidgetIcon, String> = mapOf(
        WidgetIcon.LOCK to "M7 11V8a5 5 0 0 1 10 0v3 M5 11h14v10H5z M12 15v2",
        WidgetIcon.UNLOCK to "M7 11V8a5 5 0 0 1 9.6-2 M5 11h14v10H5z M12 15v2",
        WidgetIcon.CLIMA to "M12 2v20 M3.3 7l17.4 10 M20.7 7L3.3 17 M9.5 3.5L12 5.5l2.5-2 M9.5 20.5L12 18.5l2.5 2",
        WidgetIcon.STOP to "M7 7h10v10H7z",
        WidgetIcon.LUCI to "M10 5C6 5 3.5 8 3.5 12s2.5 7 6.5 7h1V5z M15 8h6 M15 12h6 M15 16h6",
        WidgetIcon.ALTRO to "M4 12a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0z " +
            "M10.4 12a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0z M16.8 12a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0z",
        WidgetIcon.HORN to "M4 10v4h3l5 4V6l-5 4H4z M16 9a4 4 0 0 1 0 6 M18.5 6.5a7.5 7.5 0 0 1 0 11",
        WidgetIcon.SHIELD to "M12 3l7 3v5c0 4.5-3 8.5-7 10c-4-1.5-7-5.5-7-10V6z",
        WidgetIcon.ENGINE to "M4 10h3l2-3h6v3h3l2 2v5h-3l-1 2H9l-2-3H4z M12 7V4 M9 4h6",
        WidgetIcon.DOOR to "M6 3h9l4 5v13H6z M6 12h13 M15 15h2",
        WidgetIcon.WINDOW to "M4 18L8 6h12v12z M4 18h16 M12 6v12",
        WidgetIcon.TYRE to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M12 8.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z",
        WidgetIcon.BULB to "M9 18h6 M10 21h4 M12 3a6 6 0 0 0-3.5 10.9V16h7v-2.1A6 6 0 0 0 12 3z",
        WidgetIcon.WRENCH to "M14.7 6.3a4 4 0 0 0-5.4 5.4L3 18l3 3l6.3-6.3a4 4 0 0 0 5.4-5.4l-2.6 2.6l-2.4-.6l-.6-2.4z",
        WidgetIcon.DROP to "M12 3s6 6.5 6 11a6 6 0 0 1-12 0c0-4.5 6-11 6-11z",
        WidgetIcon.PIN to "M12 21s7-6.2 7-12a7 7 0 0 0-14 0c0 5.8 7 12 7 12z M12 7a2 2 0 1 0 0 4a2 2 0 1 0 0-4z",
        WidgetIcon.REFRESH to "M20 12a8 8 0 1 1-2.3-5.7 M20 4v4h-4",
    )

    private val cache = EnumMap<WidgetIcon, Path>(WidgetIcon::class.java)

    /** Copia del tracciato (chi disegna non deve modificare quello in cache). */
    @Synchronized
    fun path(icon: WidgetIcon): Path {
        val base = cache.getOrPut(icon) { PathParser.createPathFromPathData(DATA.getValue(icon)) }
        return Path(base)
    }
}

/**
 * Bebas Neue (numeri grandi) e Oswald (testi), come nelle proposte. Il telefono li chiede a
 * Google Fonts tramite Play Services e li tiene in `filesDir/widget_fonts`; finché mancano si
 * usa il carattere stretto di sistema.
 */
object WidgetFonts {

    enum class Face(val query: String, val fileName: String) {
        DISPLAY("Bebas Neue", "bebas_neue.ttf"),
        REGULAR("name=Oswald&weight=400", "oswald_400.ttf"),
        MEDIUM("name=Oswald&weight=500", "oswald_500.ttf"),
        BOLD("name=Oswald&weight=600", "oswald_600.ttf"),
    }

    class Faces(private val map: Map<Face, Typeface>, val complete: Boolean) {
        val display: Typeface get() = map.getValue(Face.DISPLAY)
        val regular: Typeface get() = map.getValue(Face.REGULAR)
        val medium: Typeface get() = map.getValue(Face.MEDIUM)
        val bold: Typeface get() = map.getValue(Face.BOLD)
    }

    private const val DIR = "widget_fonts"
    private const val PROVIDER_AUTHORITY = "com.google.android.gms.fonts"
    private const val PROVIDER_PACKAGE = "com.google.android.gms"
    private const val RETRY_AFTER_MILLIS = 6 * 60 * 60 * 1000L

    @Volatile private var cached: Faces? = null
    @Volatile private var lastAttemptMillis = 0L

    fun fallback(): Faces {
        val condensed = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        val condensedBold = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        return Faces(
            mapOf(
                Face.DISPLAY to condensedBold,
                Face.REGULAR to condensed,
                Face.MEDIUM to condensed,
                Face.BOLD to condensedBold,
            ),
            complete = false,
        )
    }

    fun get(context: Context): Faces {
        cached?.let { return it }
        val base = fallback()
        val map = EnumMap<Face, Typeface>(Face::class.java)
        var complete = true
        for (face in Face.entries) {
            val file = File(File(context.filesDir, DIR), face.fileName)
            val typeface = if (file.isFile) runCatching { Typeface.createFromFile(file) }.getOrNull() else null
            if (typeface == null) complete = false
            map[face] = typeface ?: when (face) {
                Face.DISPLAY -> base.display
                Face.REGULAR -> base.regular
                Face.MEDIUM -> base.medium
                Face.BOLD -> base.bold
            }
        }
        return Faces(map, complete).also { cached = it }
    }

    /** true se ha salvato almeno un carattere nuovo (allora conviene ridisegnare). */
    suspend fun downloadMissing(context: Context): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastAttemptMillis < RETRY_AFTER_MILLIS) return@withContext false
        lastAttemptMillis = now
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        var saved = false
        for (face in Face.entries) {
            val target = File(dir, face.fileName)
            if (target.isFile) continue
            try {
                val request = FontRequest(PROVIDER_AUTHORITY, PROVIDER_PACKAGE, face.query)
                val result = FontsContract.fetchFonts(context, null, request)
                if (result.statusCode != FontsContract.FontFamilyResult.STATUS_OK) continue
                val info = result.fonts.firstOrNull { it.resultCode == FontsContract.Columns.RESULT_CODE_OK } ?: continue
                val tmp = File(dir, face.fileName + ".tmp")
                context.contentResolver.openInputStream(info.uri)?.use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                } ?: continue
                // Un file rovinato non deve finire nel widget.
                if (runCatching { Typeface.createFromFile(tmp) }.isSuccess && tmp.renameTo(target)) {
                    saved = true
                } else {
                    tmp.delete()
                }
            } catch (e: Exception) {
                Log.w(VolvoModule.LOG_TAG, "Carattere ${face.name} non scaricato: ${e.javaClass.simpleName}")
            }
        }
        if (saved) cached = null
        saved
    }
}
