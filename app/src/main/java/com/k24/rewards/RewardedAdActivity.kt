package com.k24.rewards

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Rewarded video ad screen.
 *
 * A visible countdown runs in the app, but it NEVER credits points by itself.
 * The server page calls the rewarded-ad callback after the video and the server
 * credits the points. This screen only polls /api/rewarded/status.
 */
class RewardedAdActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var countdown: TextView
    private lateinit var note: TextView
    private lateinit var pointsPill: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private var idToken = ""
    private var deviceId = ""
    private var fph = ""
    private var sid = ""
    private var durationSec = 15
    private var points = 0L
    private var startedAt = 0L
    private var finished = false
    private var polling = false

    private val ticker = object : Runnable {
        override fun run() {
            val elapsed = ((SystemClock.elapsedRealtime() - startedAt) / 1000L).toInt()
            val left = (durationSec - elapsed).coerceAtLeast(0)
            countdown.text = bn(left.toString())
            if (left <= 0 && !polling && !finished) {
                status.text = getString(R.string.video_waiting)
                startPolling()
            }
            handler.postDelayed(this, 500L)
        }
    }

    private val lockerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rewarded_ad)
        webView = findViewById(R.id.rewarded_webview)
        countdown = findViewById(R.id.rewarded_countdown)
        note = findViewById(R.id.rewarded_note)
        pointsPill = findViewById(R.id.rewarded_points)
        status = findViewById(R.id.rewarded_status)
        progress = findViewById(R.id.rewarded_progress)

        idToken = intent.getStringExtra(EXTRA_ID_TOKEN).orEmpty()
        deviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty()
        fph = intent.getStringExtra(EXTRA_FPH).orEmpty()
        sid = intent.getStringExtra(EXTRA_SID).orEmpty()
        durationSec = intent.getIntExtra(EXTRA_DURATION, 15).coerceAtLeast(5)
        points = intent.getLongExtra(EXTRA_POINTS, 0L)
        val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()

        note.text = getString(R.string.video_note_format, durationSec)
        pointsPill.text = getString(R.string.video_reward, bn(String.format(Locale.US, "%,d", points)))
        countdown.text = bn(durationSec.toString())

        findViewById<View>(R.id.btn_rewarded_close).setOnClickListener { finishCancelled() }

        if (!pageUrl.startsWith("https://", ignoreCase = true)) {
            status.text = getString(R.string.video_not_credited)
            return
        }

        setupWebView()
        webView.loadUrl(pageUrl)
        startedAt = SystemClock.elapsedRealtime()
        handler.post(ticker)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishCancelled()
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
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
        settings.mediaPlaybackRequiresUserGesture = true
        settings.safeBrowsingEnabled = true
        settings.setGeolocationEnabled(false)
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
                return !target.startsWith("https://", ignoreCase = true)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                progress.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progress.visibility = View.GONE
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    progress.visibility = View.GONE
                    status.text = getString(R.string.video_not_credited)
                }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                status.text = getString(R.string.ad_browser_ssl_error)
            }
        }
    }

    private fun startPolling() {
        if (polling || finished) return
        polling = true
        progress.visibility = View.VISIBLE
        pollOnce(0)
    }

    private fun pollOnce(attempt: Int) {
        if (finished || isFinishing) return
        scope.launch {
            try {
                val st = ApiClient.rewardedStatus(idToken, deviceId, fph, sid)
                if (st.status == "credited") {
                    onCredited(st)
                    return@launch
                }
                if (st.status == "expired" || st.status == "rejected") {
                    polling = false
                    progress.visibility = View.GONE
                    status.text = getString(R.string.video_not_credited)
                    return@launch
                }
            } catch (_: Throwable) {
                // Keep polling; the server callback may still be running.
            }
            if (attempt < 30 && !finished) {
                handler.postDelayed({ pollOnce(attempt + 1) }, 2000L)
            } else {
                polling = false
                progress.visibility = View.GONE
                status.text = getString(R.string.video_not_credited)
            }
        }
    }

    private fun onCredited(st: RewardedStatus) {
        finished = true
        polling = false
        handler.removeCallbacks(ticker)
        progress.visibility = View.GONE
        val earned = if (st.points > 0L) st.points else points
        val taka = String.format(Locale.US, "%.2f", st.userPoints / 100.0)
        countdown.text = getString(R.string.video_done_title)
        status.text = getString(R.string.video_done, bn(String.format(Locale.US, "%,d", earned)), bn(taka))
        AlertDialog.Builder(this)
            .setTitle(R.string.video_done_title)
            .setMessage(getString(R.string.video_done, bn(String.format(Locale.US, "%,d", earned)), bn(taka)) + "\n\n" + getString(R.string.home_points_label) + ": " + bn(String.format(Locale.US, "%,d", st.userPoints)))
            .setCancelable(false)
            .setPositiveButton(R.string.pending_ok) { _, _ ->
                setResult(RESULT_OK)
                finish()
            }
            .show()
    }

    private fun finishCancelled() {
        if (finished) return
        finished = true
        handler.removeCallbacks(ticker)
        setResult(RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        scope.cancel()
        try {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun bn(value: String): String {
        val out = StringBuilder(value.length)
        for (ch in value) {
            out.append(
                when (ch) {
                    '0' -> '০'
                    '1' -> '১'
                    '2' -> '২'
                    '3' -> '৩'
                    '4' -> '৪'
                    '5' -> '৫'
                    '6' -> '৬'
                    '7' -> '৭'
                    '8' -> '৮'
                    '9' -> '৯'
                    else -> ch
                }
            )
        }
        return out.toString()
    }

    companion object {
        const val EXTRA_ID_TOKEN = "id_token"
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_FPH = "fph"
        const val EXTRA_SID = "sid"
        const val EXTRA_PAGE_URL = "page_url"
        const val EXTRA_DURATION = "duration"
        const val EXTRA_POINTS = "points"
    }
}
