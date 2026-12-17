package com.matteolobello.launcher.volvo.ui

import android.os.Build
import androidx.appcompat.app.AlertDialog
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.matteolobello.launcher.volvo.api.CommandResult
import com.matteolobello.launcher.volvo.api.InvokeStatusMapper
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.data.CommandAccessibility
import com.matteolobello.launcher.volvo.data.VolvoRepository
import kotlinx.coroutines.launch

/**
 * Invio di un comando: avviso se l'auto risulta non raggiungibile («Invia comunque»),
 * impronta o PIN per sblocco, avvio motore e allarme ridotto, poi la chiamata.
 * Va creato in onCreate dell'activity (BiometricPrompt lo richiede).
 */
class CommandRunner(
    private val activity: FragmentActivity,
    private val repository: VolvoRepository,
    private val accessibility: () -> CommandAccessibility?,
) {

    interface Listener {
        fun onSending()
        fun onResult(result: CommandResult)
        /** Annullato prima dell'invio; [message] null se l'ha annullato l'utente. */
        fun onCancelled(message: String?)
    }

    private var pendingSend: (() -> Unit)? = null
    private var pendingCancel: ((String?) -> Unit)? = null

    private val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val send = pendingSend
                clearPending()
                send?.invoke()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancel = pendingCancel
                clearPending()
                val byUser = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                cancel?.invoke(if (byUser) null else errString.toString())
            }
        },
    )

    fun run(command: VolvoCommand, runtimeMinutes: Int?, listener: Listener) {
        val wait = repository.commandWaitSeconds()
        if (wait > 0) {
            listener.onCancelled("Limite di 10 comandi al minuto: attendi $wait s")
            return
        }
        val access = accessibility()
        if (access?.isUnavailable == true) {
            AlertDialog.Builder(activity)
                .setTitle("L'auto potrebbe non rispondere")
                .setMessage(
                    "${InvokeStatusMapper.unavailableReason(access.unavailableReason)}. " +
                        "Vuoi inviare comunque «${CommandLabels.description(command)}»?"
                )
                .setNegativeButton("Annulla") { _, _ -> listener.onCancelled(null) }
                .setPositiveButton("Invia comunque") { _, _ -> authenticateThenSend(command, runtimeMinutes, listener) }
                .setOnCancelListener { listener.onCancelled(null) }
                .show()
        } else {
            authenticateThenSend(command, runtimeMinutes, listener)
        }
    }

    private fun authenticateThenSend(command: VolvoCommand, runtimeMinutes: Int?, listener: Listener) {
        if (!command.needsDeviceAuth) {
            send(command, runtimeMinutes, listener)
            return
        }
        // BIOMETRIC_STRONG | DEVICE_CREDENTIAL non è ammesso prima di Android 11.
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        }
        if (BiometricManager.from(activity).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            listener.onCancelled("Imposta un blocco schermo (PIN, sequenza o impronta) per usare questo comando")
            return
        }
        pendingSend = { send(command, runtimeMinutes, listener) }
        pendingCancel = { listener.onCancelled(it) }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(CommandLabels.description(command))
            .setSubtitle("Conferma per inviare il comando all'auto")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun send(command: VolvoCommand, runtimeMinutes: Int?, listener: Listener) {
        listener.onSending()
        activity.lifecycleScope.launch {
            listener.onResult(repository.sendCommand(command, runtimeMinutes))
        }
    }

    private fun clearPending() {
        pendingSend = null
        pendingCancel = null
    }
}
