package com.matteolobello.launcher.volvo.auth

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import com.matteolobello.launcher.volvo.VolvoConstants

/**
 * Riceve `paperxc40://oauth?code=…&state=…` (oppure `error`) dalla pagina di ritorno su
 * GitHub Pages, controlla lo state, scambia il codice e torna alla home.
 * Trasparente: l'utente vede solo la home che si aggiorna.
 */
class OAuthRedirectActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data: Uri? = intent?.data
        if (savedInstanceState != null || data == null ||
            data.scheme != VolvoConstants.APP_REDIRECT_SCHEME || data.host != VolvoConstants.APP_REDIRECT_HOST
        ) {
            finish()
            return
        }
        LoginFlow.complete(
            activity = this,
            code = data.getQueryParameter("code"),
            state = data.getQueryParameter("state"),
            error = data.getQueryParameter("error"),
            errorDescription = data.getQueryParameter("error_description"),
            onDone = { if (!isFinishing) finish() },
        )
    }
}
