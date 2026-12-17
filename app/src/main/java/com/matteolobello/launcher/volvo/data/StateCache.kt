package com.matteolobello.launcher.volvo.data

import org.json.JSONObject
import java.io.File

/**
 * Stato aggregato salvato in `filesDir/volvo_state.json`: il riquadro si mostra subito
 * all'avvio e funziona anche offline. File privato dell'app, escluso dai backup.
 */
class StateCache(private val file: File) {

    private val lock = Any()

    fun load(): VehicleSnapshot = synchronized(lock) {
        if (!file.exists()) return VehicleSnapshot()
        try {
            VehicleSnapshot.fromJson(JSONObject(file.readText(Charsets.UTF_8)))
        } catch (e: Exception) {
            VehicleSnapshot()
        }
    }

    fun save(snapshot: VehicleSnapshot) = synchronized(lock) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(snapshot.toJson().toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    fun clear() = synchronized(lock) {
        file.delete()
    }

    companion object {
        const val FILE_NAME = "volvo_state.json"
    }
}
