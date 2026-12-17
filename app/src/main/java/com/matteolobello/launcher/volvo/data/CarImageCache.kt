package com.matteolobello.launcher.volvo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Immagine dell'auto. L'URL di Volvo scade e non va riusato: si scarica il file in `cacheDir`
 * e lo si riscarica solo quando l'URL (aggiornato ogni giorno con i dettagli) cambia.
 * La richiesta all'host delle immagini non porta token né API key.
 */
class CarImageCache(
    context: Context,
    private val http: OkHttpClient,
    private val prefs: KeyValueStore,
) {
    private val file = File(context.cacheDir, "car_exterior.img")

    /** Immagine già scaricata, se c'è (anche quando l'URL attuale non è noto). */
    suspend fun cached(): Bitmap? = withContext(Dispatchers.IO) {
        if (file.exists()) BitmapFactory.decodeFile(file.path) else null
    }

    suspend fun get(url: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        val hash = sha256(url)
        if (file.exists() && prefs.get(KEY_HASH) == hash) {
            return@withContext BitmapFactory.decodeFile(file.path)
        }
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use
                val bytes = response.body?.bytes() ?: return@use
                if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size) == null) return@use
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
                prefs.put(KEY_HASH, hash)
            }
        } catch (e: Exception) {
            // Si tiene l'immagine vecchia.
        }
        if (file.exists()) BitmapFactory.decodeFile(file.path) else null
    }

    fun clear() {
        file.delete()
        prefs.remove(KEY_HASH)
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val KEY_HASH = "car_image_url_hash"
    }
}
