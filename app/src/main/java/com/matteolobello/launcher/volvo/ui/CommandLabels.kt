package com.matteolobello.launcher.volvo.ui

import androidx.annotation.DrawableRes
import com.matteolobello.launcher.R
import com.matteolobello.launcher.volvo.api.VolvoCommand

/** Etichetta e icona di ogni comando. */
object CommandLabels {

    fun label(command: VolvoCommand): String = when (command) {
        VolvoCommand.LOCK -> "Blocca"
        VolvoCommand.UNLOCK -> "Sblocca"
        VolvoCommand.CLIMATIZATION_START -> "Clima"
        VolvoCommand.CLIMATIZATION_STOP -> "Ferma"
        VolvoCommand.FLASH -> "Luci"
        VolvoCommand.HONK -> "Clacson"
        VolvoCommand.HONK_AND_FLASH -> "Clacson + luci"
        VolvoCommand.LOCK_REDUCED_GUARD -> "Allarme ridotto"
        VolvoCommand.ENGINE_START -> "Avvia motore"
        VolvoCommand.ENGINE_STOP -> "Spegni motore"
    }

    /** Nome completo per TalkBack e per la richiesta di impronta. */
    fun description(command: VolvoCommand): String = when (command) {
        VolvoCommand.CLIMATIZATION_START -> "Avvia il clima"
        VolvoCommand.CLIMATIZATION_STOP -> "Ferma il clima"
        VolvoCommand.FLASH -> "Lampeggio luci"
        VolvoCommand.LOCK_REDUCED_GUARD -> "Blocco con allarme ridotto"
        else -> label(command)
    }

    @DrawableRes
    fun icon(command: VolvoCommand): Int = when (command) {
        VolvoCommand.LOCK -> R.drawable.ic_volvo_lock
        VolvoCommand.UNLOCK -> R.drawable.ic_volvo_lock_open
        VolvoCommand.CLIMATIZATION_START -> R.drawable.ic_volvo_climate
        VolvoCommand.CLIMATIZATION_STOP -> R.drawable.ic_volvo_stop
        VolvoCommand.FLASH -> R.drawable.ic_volvo_lights
        VolvoCommand.HONK -> R.drawable.ic_volvo_horn
        VolvoCommand.HONK_AND_FLASH -> R.drawable.ic_volvo_horn
        VolvoCommand.LOCK_REDUCED_GUARD -> R.drawable.ic_volvo_shield
        VolvoCommand.ENGINE_START -> R.drawable.ic_volvo_engine
        VolvoCommand.ENGINE_STOP -> R.drawable.ic_volvo_stop
    }
}
