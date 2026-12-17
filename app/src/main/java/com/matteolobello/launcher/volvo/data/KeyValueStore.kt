package com.matteolobello.launcher.volvo.data

import android.content.Context
import android.content.SharedPreferences

/** Archivio chiave/valore: cifrato ([SecureStore]) o semplice ([PrefsStore]). */
interface KeyValueStore {
    fun put(key: String, value: String?)
    fun get(key: String): String?
    fun remove(key: String)
    fun clear()
}

/** Archivio non cifrato, per dati non sensibili (contatori, preferenze). */
class PrefsStore(context: Context, name: String) : KeyValueStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun put(key: String, value: String?) {
        if (value == null) remove(key) else prefs.edit().putString(key, value).apply()
    }

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}
