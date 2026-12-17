package com.matteolobello.launcher.volvo.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Vibrazioni brevi per l'inizio e la conferma della pressione lunga. */
object Haptics {

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    // Costanti int incorporate a compile-time, usate solo dentro il ramo API 29+.
    @SuppressLint("InlinedApi")
    fun start(context: Context) = vibrate(context, VibrationEffect.EFFECT_TICK, 15)

    @SuppressLint("InlinedApi")
    fun confirm(context: Context) = vibrate(context, VibrationEffect.EFFECT_HEAVY_CLICK, 45)

    private fun vibrate(context: Context, predefined: Int, fallbackMillis: Long) {
        val v = vibrator(context)?.takeIf { it.hasVibrator() } ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(predefined))
            } else {
                v.vibrate(VibrationEffect.createOneShot(fallbackMillis, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (e: Exception) {
            // Vibrazione non essenziale.
        }
    }
}
