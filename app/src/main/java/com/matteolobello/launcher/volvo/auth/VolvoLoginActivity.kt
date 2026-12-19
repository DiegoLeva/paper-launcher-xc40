package com.matteolobello.launcher.volvo.auth

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.matteolobello.launcher.volvo.VolvoModule

/**
 * Login di riserva in WebView, se la Custom Tab dà problemi. Intercetta ogni URL che inizia
 * con l'indirizzo di ritorno, ne estrae code e state e completa il login senza caricarlo.
 */
class VolvoLoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private var completed = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Accedi con Volvo ID"

        val redirectUri = VolvoModule.get(this).configStore.load().redirectUri
        val startUrl = intent.getStringExtra(EXTRA_URL)
        if (startUrl == null) {
            finish()
            return
        }

        webView = WebView(this)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }
        progress.indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFFC73833.toInt())
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xFF191816.toInt())
            addView(webView, FrameLayout.LayoutParams(-1, -1))
            addView(progress, FrameLayout.LayoutParams(-1, -2))
        })

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                intercept(request.url, redirectUri)

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (intercept(Uri.parse(url), redirectUri)) {
                    view.stopLoading()
                    return
                }
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.visibility = View.GONE
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        if (savedInstanceState == null) webView.loadUrl(startUrl) else webView.restoreState(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) webView.saveState(outState)
    }

    override fun onDestroy() {
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    private fun intercept(uri: Uri, redirectUri: String): Boolean {
        if (!uri.toString().startsWith(redirectUri)) return false
        if (completed) return true
        completed = true
        progress.visibility = View.VISIBLE
        LoginFlow.complete(
            activity = this,
            code = uri.getQueryParameter("code"),
            state = uri.getQueryParameter("state"),
            error = uri.getQueryParameter("error"),
            errorDescription = uri.getQueryParameter("error_description"),
            onDone = { if (!isFinishing) finish() },
        )
        return true
    }

    companion object {
        private const val EXTRA_URL = "url"

        fun intent(context: Context, url: String): Intent =
            Intent(context, VolvoLoginActivity::class.java).putExtra(EXTRA_URL, url)
    }
}
