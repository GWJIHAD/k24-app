package com.k24.rewards

import android.annotation.SuppressLint
import android.content.Intent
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
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Link locker screen. Shows the CPAGrip content locker (script include with
 * locker id 1924404) and a visible countdown. The link unlocks only when the
 * server reports status "unlocked" (after a CPAGrip postback or a rewarded
 * video callback linked to this session). The app never unlocks by itself.
 */
class LockerActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var countdown: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var btnVideo: View

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private var idToken = ""
    private var deviceId = ""
    private var fph = ""
    private var sid = ""
    private var sessionToken = ""
    private var link = ""
    private var revision = 0
    private var expiresInSec = 1800L
    private var startedAt = 0L
    private var done = false
    private var videoBusy = false

    private val ticker = object : Runnable {
        override fun run() {
            val elapsed = (SystemClock.elapsedRealtime() - startedAt) / 1000L
            val left = (expiresInSec - elapsed).coerceAtLeast(0L)
            val m = left / 60L
            val s = left % 60L
            countdown.text = getString(
                R.string.locker_countdown,
                bn(String.format(Locale.US, "%02d:%02d", m, s))
            )
            if (left <= 0 && !done) {
                done = true
                status.text = getString(R.string.locker_expired)
                progress.visibility = View.GONE
                return
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private val rewardedLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        videoBusy = false
        btnVideo.isEnabled = true
        if (result.resultCode == RESULT_OK) pollStatus(0) else status.text = getString(R.string.locker_waiting)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_locker)
        webView = findViewById(R.id.locker_webview)
        countdown = findViewById(R.id.locker_countdown)
        status = findViewById(R.id.locker_status)
        progress = findViewById(R.id.locker_page_progress)
        btnVideo = findViewById(R.id.btn_locker_video)

        idToken = intent.getStringExtra(EXTRA_ID_TOKEN).orEmpty()
        deviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty()
        fph = intent.getStringExtra(EXTRA_FPH).orEmpty()
        sid = intent.getStringExtra(EXTRA_SID).orEmpty()
        sessionToken = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        link = intent.getStringExtra(EXTRA_LINK).orEmpty()
        expiresInSec = intent.getLongExtra(EXTRA_EXPIRES_IN, 1800L).coerceAtLeast(30L)
        val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()

        status.text = getString(R.string.locker_waiting)
        findViewById<View>(R.id.btn_locker_close).setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }
        btnVideo.setOnClickListener { startRewardedUnlock() }

        if (link.startsWith("https://", ignoreCase = true)) {
            val host = try {
                android.net.Uri.parse(link).host.orEmpty()
            } catch (_: Throwable) {
                ""
            }
            findViewById<TextView>(R.id.locker_safe_badge).text =
                getString(R.string.locker_safe_ok) + (if (host.isNotBlank()) " · $host" else "")
        }

        if (pageUrl.startsWith("https://", ignoreCase = true)) {
            setupWebView()
            webView.loadUrl(pageUrl)
        } else {
            status.text = getString(R.string.locker_expired)
        }

        startedAt = SystemClock.elapsedRealtime()
        handler.post(ticker)
        pollStatus(0)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                setResult(RESULT_CANCELED)
                finish()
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
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.mediaPlaybackRequiresUserGesture = true
        settings.safeBrowsingEnabled = true
        settings.setGeolocationEnabled(false)
        // Never call addJavascriptInterface: the page cannot call app code.

        try {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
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
                if (request?.isForMainFrame == true) progress.visibility = View.GONE
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                status.text = getString(R.string.ad_browser_ssl_error)
            }
        }
    }

    private fun startRewardedUnlock() {
        if (videoBusy || done) return
        videoBusy = true
        btnVideo.isEnabled = false
        status.text = getString(R.string.video_starting)
        scope.launch {
            try {
                val start = ApiClient.rewardedStart(idToken, deviceId, fph, sid)
                videoBusy = false
                val intent = Intent(this@LockerActivity, RewardedAdActivity::class.java)
                    .putExtra(RewardedAdActivity.EXTRA_ID_TOKEN, idToken)
                    .putExtra(RewardedAdActivity.EXTRA_DEVICE_ID, deviceId)
                    .putExtra(RewardedAdActivity.EXTRA_FPH, fph)
                    .putExtra(RewardedAdActivity.EXTRA_SID, start.sessionId)
                    .putExtra(RewardedAdActivity.EXTRA_PAGE_URL, start.pageUrl)
                    .putExtra(RewardedAdActivity.EXTRA_DURATION, start.durationSec)
                    .putExtra(RewardedAdActivity.EXTRA_POINTS, start.points)
                rewardedLauncher.launch(intent)
            } catch (e: ApiException) {
                videoBusy = false
                btnVideo.isEnabled = true
                status.text = e.message ?: getString(R.string.video_not_credited)
            } catch (_: Throwable) {
                videoBusy = false
                btnVideo.isEnabled = true
                status.text = getString(R.string.network_error)
            }
        }
    }

    private fun pollStatus(attempt: Int) {
        if (done || isFinishing) return
        val myRevision = revision
        scope.launch {
            try {
                val st = ApiClient.lockerStatus(idToken, deviceId, fph, sid, sessionToken)
                if (myRevision != revision) return@launch
                if (st.status == "unlocked") {
                    done = true
                    handler.removeCallbacks(ticker)
                    val data = Intent()
                        .putExtra(EXTRA_LINK, st.link.ifBlank { link })
                        .putExtra(EXTRA_REDEEM_CODE, st.redeemCode)
                    setResult(RESULT_OK, data)
                    finish()
                    return@launch
                }
                if (st.status == "expired") {
                    done = true
                    status.text = getString(R.string.locker_expired)
                    progress.visibility = View.GONE
                    return@launch
                }
            } catch (_: Throwable) {
                // Try again on the next poll.
            }
            if (!done && attempt < 400) {
                handler.postDelayed({ pollStatus(attempt + 1) }, 3000L)
            }
        }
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
        const val EXTRA_TOKEN = "token"
        const val EXTRA_PAGE_URL = "page_url"
        const val EXTRA_LINK = "link"
        const val EXTRA_EXPIRES_IN = "expires_in"
        const val EXTRA_REDEEM_CODE = "redeem_code"
    }
}
