package com.k24.rewards

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/**
 * In-app ad browser. This is the only WebView in the k24 apps and it exists
 * only in the user app. It opens https offer links from the server inside the
 * app, so the user does not need Chrome or another browser.
 *
 * Locked down on purpose:
 *  - https links only; every other scheme or host is refused
 *  - no file:// or content:// access, no mixed content, no new windows
 *  - no JavaScript bridge (addJavascriptInterface is never called)
 *  - SSL errors are cancelled, never ignored
 *  - third-party cookies are off; geolocation is off
 *  - Safe Browsing is on (Android 8+)
 */
class AdBrowserActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var progress: ProgressBar
    private lateinit var titleView: TextView
    private lateinit var errorView: View
    private lateinit var errorText: TextView
    private var lastUrl = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_ad_browser)
        webView = findViewById(R.id.ad_webview)
        progress = findViewById(R.id.ad_progress)
        titleView = findViewById(R.id.ad_title)
        errorView = findViewById(R.id.ad_error)
        errorText = findViewById(R.id.ad_error_text)
        findViewById<View>(R.id.btn_ad_close).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_ad_retry).setOnClickListener {
            if (lastUrl.isNotBlank()) load(lastUrl)
        }

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (!url.startsWith("https://", ignoreCase = true)) {
            showError(getString(R.string.ad_browser_bad_link))
            return
        }
        lastUrl = url

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        @Suppress("DEPRECATION")
        settings.allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        settings.allowUniversalAccessFromFileURLs = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.mediaPlaybackRequiresUserGesture = true
        settings.safeBrowsingEnabled = true
        settings.setGeolocationEnabled(false)
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        // Never call addJavascriptInterface: the page cannot call app code.

        try {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)
        } catch (_: Throwable) {
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url?.toString().orEmpty()
                return if (target.startsWith("https://", ignoreCase = true)) {
                    false
                } else {
                    toast(getString(R.string.ad_browser_https_only))
                    true
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
                errorView.visibility = View.GONE
                webView.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
                val pageTitle = view?.title.orEmpty().trim()
                // The link is already https (checked on load): show the safe
                // indicator instead of a blocking error.
                val safe = if ((url ?: lastUrl).startsWith("https://", ignoreCase = true)) {
                    getString(R.string.ad_browser_safe) + " · "
                } else {
                    ""
                }
                titleView.text = safe + pageTitle.ifBlank { getString(R.string.ad_browser_title) }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    showError(getString(R.string.ad_browser_load_error))
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                showError(getString(R.string.ad_browser_ssl_error))
            }
        }
        webView.loadUrl(url)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    private fun load(url: String) {
        if (!url.startsWith("https://", ignoreCase = true)) return
        errorView.visibility = View.GONE
        webView.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        webView.loadUrl(url)
    }

    private fun showError(message: String) {
        progress.visibility = View.GONE
        webView.visibility = View.GONE
        errorText.text = message
        errorView.visibility = View.VISIBLE
    }

    override fun onPause() {
        super.onPause()
        try {
            webView.onPause()
        } catch (_: Throwable) {
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            webView.onResume()
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        try {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_URL = "offer_url"
    }
}
