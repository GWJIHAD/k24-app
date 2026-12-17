package com.k24.rewards

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException as GoogleApiException
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Locale

class MainActivity : AppCompatActivity() {

    /* --------------------------------- views -------------------------------- */

    private lateinit var signinScreen: View
    private lateinit var signinMessage: TextView
    private lateinit var signinBoundHint: TextView
    private lateinit var btnGoogleSignIn: View
    private lateinit var signinProgress: View
    private lateinit var mainShell: View
    private lateinit var screens: List<View>
    private lateinit var navItems: List<LinearLayout>
    private lateinit var navIcons: List<ImageView>

    private lateinit var homePoints: TextView
    private lateinit var homeTaka: TextView
    private lateinit var homeTimerTitle: TextView
    private lateinit var homeTimer: TextView
    private lateinit var homeProgress: ProgressBar
    private lateinit var homeTimerNote: TextView
    private lateinit var homeErrorCard: View
    private lateinit var homeErrorText: TextView
    private lateinit var btnHomeRetry: View
    private lateinit var btnHomeEarn: View

    private lateinit var earnStateTitle: TextView
    private lateinit var earnCountdown: TextView
    private lateinit var earnStateNote: TextView
    private lateinit var btnEarnRefresh: View
    private lateinit var earnProgress: View
    private lateinit var earnStatus: TextView
    private lateinit var offersContainer: LinearLayout
    private lateinit var earnEmpty: TextView

    private lateinit var pendingCard: View
    private lateinit var pendingTitle: TextView
    private lateinit var pendingNote: TextView
    private lateinit var lockerLink: EditText
    private lateinit var lockerSafe: TextView
    private lateinit var btnLockerOpen: View
    private lateinit var lockerProgress: View
    private lateinit var lockerMsg: TextView
    private lateinit var videoNote: TextView
    private lateinit var videoPoints: TextView
    private lateinit var btnVideoWatch: View
    private lateinit var videoProgress: View
    private lateinit var videoMsg: TextView

    private lateinit var smollCodesContainer: LinearLayout
    private lateinit var smollEmpty: TextView
    private lateinit var smollCodeInput: EditText
    private lateinit var btnRedeemCode: View
    private lateinit var smollProgress: View
    private lateinit var smollMsg: TextView

    private lateinit var cashTaka: TextView
    private lateinit var cashPoints: TextView
    private lateinit var cashBkash: EditText
    private lateinit var cashMsg: TextView
    private lateinit var btnCashout: View
    private lateinit var cashProgress: View
    private lateinit var cashPayoutsContainer: LinearLayout
    private lateinit var cashPayoutsEmpty: TextView

    private lateinit var profileName: TextView
    private lateinit var profileEmail: TextView
    private lateinit var profileCode: TextView
    private lateinit var btnCopyCode: View
    private lateinit var btnProfileLogout: View
    private lateinit var profileMsg: TextView

    /* --------------------------------- state -------------------------------- */

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private var firebaseReady = false
    private var firebaseSetupMessage: String? = null
    private var googleClient: GoogleSignInClient? = null
    private var auth: FirebaseAuth? = null

    private var signingIn = false
    private var binding = false
    private var bound = false
    private var heartbeatInFlight = false
    private var offersLoading = false
    private var cashBusy = false
    private var offersLoaded = false
    private var logoutBusy = false

    private var currentTab = TAB_HOME
    private var currentUser: FirebaseUser? = null
    private var deviceId = ""
    private var fingerprintHash = ""
    private var userInfo: UserInfo? = null
    private var session: SessionInfo? = null
    private var offers: List<Offer> = emptyList()
    private var payouts: List<PayoutInfo> = emptyList()
    private var offersNotice: String? = null
    private var offersSignature = ""
    private var remainingSec = 0L
    private var lastHeartbeatAt = 0L
    private var signOutMessage: String? = null
    private var boundEmail: String? = null
    private var whoLoading = false

    private var pendingPolling = false
    private var pendingBasePoints = 0L
    private var pendingStartedElapsed = 0L
    private var pendingLastPollElapsed = 0L
    private var pendingVideoPoints = 0L
    private var pendingTimedOut = false
    private var videoDurationSec = 15
    private var videoRewardPoints = 0L
    private var browserOpenedForOffer = false
    private var lockerBusy = false
    private var videoBusy = false
    private var smollLoading = false
    private var smollBusy = false
    private var smollCodes: List<RedeemCodeInfo> = emptyList()
    private var pendingRedeemLinkCode: String = ""
    private var dialogShowing = false
    private val dialogQueue = ArrayDeque<() -> Unit>()

    private val ticker = object : Runnable {
        override fun run() {
            onTick()
            handler.postDelayed(this, 1000L)
        }
    }

    private val authStateListener = FirebaseAuth.AuthStateListener { fa -> onAuthState(fa) }

    private val googleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        handleGoogleResult(result)
    }

    // When the in-app ad browser closes, refresh the balance and offers. If an
    // offer was opened, start checking the server for new points (Part 1).
    private val adBrowserLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (bound) {
            if (browserOpenedForOffer) {
                browserOpenedForOffer = false
                startPendingCheck()
            }
            refreshHeartbeat(includePayouts = true)
            if (currentTab == TAB_EARN) loadOffers(silent = true)
        }
    }

    // Rewarded video finished: the server already credited (or will reject) the
    // callback. We only refresh the balance from the server.
    private val rewardedLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        videoBusy = false
        renderVideo()
        if (result.resultCode == RESULT_OK) {
            videoMsg.text = getString(R.string.video_done_title)
            videoMsg.visibility = View.VISIBLE
        }
        if (bound) {
            refreshHeartbeat(includePayouts = true)
            loadRedeemCodes(false)
        }
    }

    // Link locker closed. On success the server has already unlocked the link
    // and created the device-bound redeem code.
    private val lockerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        lockerBusy = false
        renderLocker()
        if (result.resultCode == RESULT_OK) {
            val link = result.data?.getStringExtra(LockerActivity.EXTRA_LINK).orEmpty()
            val code = result.data?.getStringExtra(LockerActivity.EXTRA_REDEEM_CODE).orEmpty()
            showLockerUnlockedDialog(link, code)
            if (bound) {
                refreshHeartbeat(includePayouts = true)
                loadRedeemCodes(false)
            }
        }
    }

    /* -------------------------------- lifecycle ------------------------------ */

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A re-signed / modified APK never reaches Firebase or any app screen.
        if (!SignatureCheck.isAllowed(this)) {
            showSignatureBlocked()
            return
        }
        setContentView(R.layout.activity_main)
        bindViews()
        handleRedeemLink(intent)

        firebaseReady = setupFirebase()
        if (firebaseReady) {
            auth?.addAuthStateListener(authStateListener)
        } else {
            showSignInScreen(firebaseSetupMessage ?: getString(R.string.signin_setup_missing))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRedeemLink(intent)
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        if (firebaseReady) {
            try {
                auth?.removeAuthStateListener(authStateListener)
            } catch (_: Throwable) {
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    /* --------------------------------- setup -------------------------------- */

    private fun showSignatureBlocked() {
        val view = TextView(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.bg))
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ink))
            setPadding(dp(28), dp(80), dp(28), dp(28))
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            textSize = 17f
            text = getString(R.string.signature_blocked)
        }
        setContentView(view)
    }

    private fun setupFirebase(): Boolean {
        val hasServices = AppConfig.hasGoogleServices(this)
        if (!hasServices && !AppConfig.isFirebaseConfigured) {
            firebaseSetupMessage = getString(R.string.signin_setup_missing)
            return false
        }
        return try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                if (hasServices) {
                    // Values come from app/google-services.json via the Google Services plugin.
                    FirebaseApp.initializeApp(this)
                        ?: throw IllegalStateException("FirebaseApp.initializeApp returned null")
                } else {
                    val options = FirebaseOptions.Builder()
                        .setApiKey(AppConfig.FIREBASE_API_KEY)
                        .setApplicationId(AppConfig.FIREBASE_APP_ID)
                        .setProjectId(AppConfig.FIREBASE_PROJECT_ID)
                        .setStorageBucket(AppConfig.FIREBASE_STORAGE_BUCKET)
                        .setGcmSenderId(AppConfig.FIREBASE_GCM_SENDER_ID)
                        .build()
                    FirebaseApp.initializeApp(this, options)
                }
            }
            val webClientId = AppConfig.resolveWebClientId(this)
            if (webClientId != AppConfig.EXPECTED_WEB_CLIENT_ID) {
                firebaseSetupMessage = getString(R.string.signin_config_error)
                return false
            }
            auth = FirebaseAuth.getInstance()
            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestIdToken(webClientId)
                .requestEmail()
                .build()
            googleClient = GoogleSignIn.getClient(this, options)
            true
        } catch (t: Throwable) {
            firebaseSetupMessage = getString(R.string.signin_firebase_failed) + " (" + (t.localizedMessage ?: "error") + ")"
            false
        }
    }

    private fun bindViews() {
        signinScreen = findViewById(R.id.signin_screen)
        signinMessage = findViewById(R.id.signin_message)
        signinBoundHint = findViewById(R.id.signin_bound_hint)
        btnGoogleSignIn = findViewById(R.id.btn_google_signin)
        signinProgress = findViewById(R.id.signin_progress)
        mainShell = findViewById(R.id.main_shell)

        screens = listOf(
            findViewById(R.id.screen_home),
            findViewById(R.id.screen_earn),
            findViewById(R.id.screen_smoll),
            findViewById(R.id.screen_cashout),
            findViewById(R.id.screen_help),
            findViewById(R.id.screen_profile)
        )
        navItems = listOf(
            findViewById(R.id.nav_home),
            findViewById(R.id.nav_earn),
            findViewById(R.id.nav_smoll),
            findViewById(R.id.nav_cashout),
            findViewById(R.id.nav_help),
            findViewById(R.id.nav_profile)
        )
        navIcons = listOf(
            findViewById(R.id.nav_icon_home),
            findViewById(R.id.nav_icon_earn),
            findViewById(R.id.nav_icon_smoll),
            findViewById(R.id.nav_icon_cashout),
            findViewById(R.id.nav_icon_help),
            findViewById(R.id.nav_icon_profile)
        )

        homePoints = findViewById(R.id.home_points)
        homeTaka = findViewById(R.id.home_taka)
        homeTimerTitle = findViewById(R.id.home_timer_title)
        homeTimer = findViewById(R.id.home_timer)
        homeProgress = findViewById(R.id.home_progress)
        homeTimerNote = findViewById(R.id.home_timer_note)
        homeErrorCard = findViewById(R.id.home_error_card)
        homeErrorText = findViewById(R.id.home_error_text)
        btnHomeRetry = findViewById(R.id.btn_home_retry)
        btnHomeEarn = findViewById(R.id.btn_home_earn)

        earnStateTitle = findViewById(R.id.earn_state_title)
        earnCountdown = findViewById(R.id.earn_countdown)
        earnStateNote = findViewById(R.id.earn_state_note)
        btnEarnRefresh = findViewById(R.id.btn_earn_refresh)
        earnProgress = findViewById(R.id.earn_progress)
        earnStatus = findViewById(R.id.earn_status)
        offersContainer = findViewById(R.id.offers_container)
        earnEmpty = findViewById(R.id.earn_empty)

        pendingCard = findViewById(R.id.pending_card)
        pendingTitle = findViewById(R.id.pending_title)
        pendingNote = findViewById(R.id.pending_note)
        lockerLink = findViewById(R.id.locker_link)
        lockerSafe = findViewById(R.id.locker_safe)
        btnLockerOpen = findViewById(R.id.btn_locker_open)
        lockerProgress = findViewById(R.id.locker_progress)
        lockerMsg = findViewById(R.id.locker_msg)
        videoNote = findViewById(R.id.video_note)
        videoPoints = findViewById(R.id.video_points)
        btnVideoWatch = findViewById(R.id.btn_video_watch)
        videoProgress = findViewById(R.id.video_progress)
        videoMsg = findViewById(R.id.video_msg)

        smollCodesContainer = findViewById(R.id.smoll_codes_container)
        smollEmpty = findViewById(R.id.smoll_empty)
        smollCodeInput = findViewById(R.id.smoll_code_input)
        btnRedeemCode = findViewById(R.id.btn_redeem_code)
        smollProgress = findViewById(R.id.smoll_progress)
        smollMsg = findViewById(R.id.smoll_msg)

        cashTaka = findViewById(R.id.cash_taka)
        cashPoints = findViewById(R.id.cash_points)
        cashBkash = findViewById(R.id.cash_bkash)
        cashMsg = findViewById(R.id.cash_msg)
        btnCashout = findViewById(R.id.btn_cashout)
        cashProgress = findViewById(R.id.cash_progress)
        cashPayoutsContainer = findViewById(R.id.cash_payouts_container)
        cashPayoutsEmpty = findViewById(R.id.cash_payouts_empty)

        profileName = findViewById(R.id.profile_name)
        profileEmail = findViewById(R.id.profile_email)
        profileCode = findViewById(R.id.profile_device_code)
        btnCopyCode = findViewById(R.id.btn_copy_code)
        btnProfileLogout = findViewById(R.id.btn_profile_logout)
        profileMsg = findViewById(R.id.profile_msg)

        btnGoogleSignIn.setOnClickListener { startGoogleSignIn() }

        navItems[0].setOnClickListener { selectTab(TAB_HOME) }
        navItems[1].setOnClickListener { selectTab(TAB_EARN) }
        navItems[2].setOnClickListener { selectTab(TAB_SMOLL) }
        navItems[3].setOnClickListener { selectTab(TAB_CASHOUT) }
        navItems[4].setOnClickListener { selectTab(TAB_HELP) }
        navItems[5].setOnClickListener { selectTab(TAB_PROFILE) }

        btnLockerOpen.setOnClickListener { startLocker() }
        btnVideoWatch.setOnClickListener { startRewardedVideo() }
        btnRedeemCode.setOnClickListener { submitRedeemCode() }
        lockerLink.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateLockerSafeIndicator()
            }
        })

        btnCopyCode.setOnClickListener { copyDeviceCode() }
        btnProfileLogout.setOnClickListener { confirmLogout() }

        btnHomeEarn.setOnClickListener { selectTab(TAB_EARN) }
        btnHomeRetry.setOnClickListener {
            if (!bound) {
                bindDevice()
            } else {
                refreshHeartbeat(includePayouts = true)
                if (currentTab == TAB_EARN) loadOffers(silent = false)
            }
        }
        btnEarnRefresh.setOnClickListener { loadOffers(silent = false) }
        btnCashout.setOnClickListener { submitCashout() }

        renderAll()
    }

    /** Opens the Smoll Earning tab with the code when a redeem link opens the app. */
    private fun handleRedeemLink(intent: Intent?) {
        val data: Uri = intent?.data ?: return
        if (!data.host.equals("cscodex1.freebuff.app", ignoreCase = true)) return
        val path = data.path.orEmpty()
        if (!path.startsWith("/r/", ignoreCase = true)) return
        val raw = path.substring(3).trim('/')
        if (raw.isBlank()) return
        pendingRedeemLinkCode = raw.uppercase()
        smollCodeInput.setText(pendingRedeemLinkCode)
        if (bound) selectTab(TAB_SMOLL)
    }

    /* --------------------------------- auth --------------------------------- */

    private fun onAuthState(fa: FirebaseAuth) {
        val user = fa.currentUser
        if (user == null) {
            resetSessionState()
            currentUser = null
            signingIn = false
            showSignInScreen(signOutMessage)
            return
        }

        currentUser = user
        signingIn = false
        signinProgress.visibility = View.GONE
        btnGoogleSignIn.isEnabled = firebaseReady
        if (bound || binding) return
        signOutMessage = null
        showMainShell()
        bindDevice()
    }

    private fun startGoogleSignIn() {
        if (!firebaseReady) {
            showSignInScreen(firebaseSetupMessage ?: getString(R.string.signin_setup_missing))
            return
        }
        if (signingIn) return
        val client = googleClient
        if (client == null) {
            showSignInScreen(getString(R.string.signin_failed))
            return
        }
        val expected = boundEmail
        if (expected.isNullOrBlank()) {
            launchGoogleChooser(client)
            return
        }
        // A Gmail is already bound to this phone. Try the cached Google account
        // first, so the same Gmail signs in again without an account chooser.
        signingIn = true
        showSignInScreen(null)
        scope.launch {
            var account: GoogleSignInAccount? = null
            try {
                account = client.silentSignIn().await()
            } catch (_: Throwable) {
            }
            val email = account?.email.orEmpty().trim()
            val idToken = account?.idToken
            if (account != null && email.equals(expected, ignoreCase = true) && !idToken.isNullOrBlank()) {
                signingIn = false
                completeGoogleSignIn(idToken, email)
                return@launch
            }
            signingIn = false
            launchGoogleChooser(client)
        }
    }

    private fun launchGoogleChooser(client: GoogleSignInClient) {
        showSignInScreen(null)
        try {
            googleLauncher.launch(client.signInIntent)
        } catch (t: Throwable) {
            signingIn = false
            showSignInScreen(getString(R.string.signin_missing_play))
        }
    }

    /** Accepts only the Gmail bound to this phone (when one is bound). */
    private fun completeGoogleSignIn(idToken: String, email: String) {
        val expected = boundEmail
        if (!expected.isNullOrBlank() && !email.equals(expected, ignoreCase = true)) {
            setSignInBusy(false)
            showSignInScreen(getString(R.string.signin_wrong_gmail, expected))
            return
        }
        setSignInBusy(true)
        scope.launch {
            try {
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                auth?.signInWithCredential(credential)?.await()
            } catch (t: Throwable) {
                setSignInBusy(false)
                showSignInScreen(mapSignInError(t))
            }
        }
    }

    private fun handleGoogleResult(result: ActivityResult) {
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                .getResult(GoogleApiException::class.java)
            val idToken = account.idToken
            val email = account.email.orEmpty().trim()
            if (idToken.isNullOrBlank()) {
                setSignInBusy(false)
                showSignInScreen(getString(R.string.signin_no_token))
                return
            }
            completeGoogleSignIn(idToken, email)
        } catch (e: GoogleApiException) {
            setSignInBusy(false)
            if (e.statusCode == 12501) {
                showSignInScreen(getString(R.string.signin_cancelled))
            } else {
                showSignInScreen(mapGoogleError(e.statusCode))
            }
        } catch (t: Throwable) {
            setSignInBusy(false)
            showSignInScreen(getString(R.string.signin_failed))
        }
    }

    private fun setSignInBusy(busy: Boolean) {
        signingIn = busy
        btnGoogleSignIn.isEnabled = firebaseReady && !busy
        signinProgress.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun showSignInScreen(message: String?) {
        signinScreen.visibility = View.VISIBLE
        mainShell.visibility = View.GONE
        if (message.isNullOrBlank()) {
            signinMessage.visibility = View.GONE
        } else {
            signinMessage.text = message
            signinMessage.visibility = View.VISIBLE
        }
        btnGoogleSignIn.isEnabled = firebaseReady && !signingIn
        signinProgress.visibility = if (signingIn) View.VISIBLE else View.GONE
        updateSignInHint()
        if (firebaseReady && currentUser == null) checkBoundDevice()
    }

    /** Asks the server which Gmail is bound to this phone (device lock). */
    private fun checkBoundDevice() {
        if (whoLoading) return
        val androidId = DeviceIdentity.androidId(this)
        if (androidId.isBlank()) return
        val fingerprint = DeviceIdentity.fingerprint(this)
        whoLoading = true
        scope.launch {
            try {
                val who = ApiClient.deviceWho(androidId, fingerprint)
                if (who.bound && who.email.isNotBlank()) boundEmail = who.email.trim()
                updateSignInHint()
            } catch (_: Throwable) {
            } finally {
                whoLoading = false
            }
        }
    }

    private fun updateSignInHint() {
        val email = boundEmail
        if (email.isNullOrBlank()) {
            signinBoundHint.visibility = View.GONE
        } else {
            signinBoundHint.text = getString(R.string.signin_bound_hint, email)
            signinBoundHint.visibility = View.VISIBLE
        }
    }

    private fun showMainShell() {
        signinScreen.visibility = View.GONE
        mainShell.visibility = View.VISIBLE
        signinProgress.visibility = View.GONE
        homeErrorCard.visibility = View.GONE
        currentTab = TAB_HOME
        updateNav()
        showScreen(TAB_HOME, animate = false)
        renderAll()
    }

    private fun signOutEverywhere(message: String?) {
        signOutMessage = message
        currentUser = null
        resetSessionState()
        try {
            if (firebaseReady) auth?.signOut()
        } catch (_: Throwable) {
        }
        // Keep the Google account cached (no googleClient.signOut()) so the
        // bound Gmail can sign in again with one tap after logout.
        showSignInScreen(message)
    }

    private fun resetSessionState() {
        bound = false
        binding = false
        signingIn = false
        heartbeatInFlight = false
        offersLoading = false
        cashBusy = false
        deviceId = ""
        fingerprintHash = ""
        userInfo = null
        session = null
        offers = emptyList()
        payouts = emptyList()
        offersNotice = null
        offersSignature = ""
        remainingSec = 0L
        lastHeartbeatAt = 0L
        cashMsg.visibility = View.GONE
        logoutBusy = false
        profileMsg.visibility = View.GONE
        pendingPolling = false
        pendingTimedOut = false
        pendingBasePoints = 0L
        pendingVideoPoints = 0L
        browserOpenedForOffer = false
        lockerBusy = false
        videoBusy = false
        smollLoading = false
        smollBusy = false
        smollCodes = emptyList()
        dialogQueue.clear()
        dialogShowing = false
        videoMsg.visibility = View.GONE
        lockerMsg.visibility = View.GONE
        smollMsg.visibility = View.GONE
        renderPending()
        renderLocker()
        renderVideo()
        renderSmoll()
    }

    /* ----------------------------- bind + heartbeat -------------------------- */

    private fun bindDevice() {
        if (binding || bound) return
        val user = currentUser ?: return
        binding = true
        homeErrorCard.visibility = View.GONE
        bindFrame()
        val activity = this
        scope.launch {
            var failure: String? = null
            var lockMessage: String? = null
            var showError = false
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val androidId = DeviceIdentity.androidId(activity)
                if (androidId.isBlank()) {
                    throw ApiException("BAD_DEVICE", getString(R.string.device_not_ready), 400)
                }
                val fingerprint = DeviceIdentity.fingerprint(activity)
                val deviceRisk = DeviceRiskDetector.detect()
                val integrityToken = IntegrityHelper.fetchToken(activity, token)
                val displayName = user.displayName.orEmpty().trim().ifBlank {
                    try {
                        GoogleSignIn.getLastSignedInAccount(activity)?.displayName.orEmpty().trim()
                    } catch (_: Throwable) {
                        ""
                    }
                }
                val result = ApiClient.bind(
                    token,
                    displayName,
                    androidId,
                    fingerprint,
                    DeviceIdentity.isCloneSpace(),
                    integrityToken,
                    deviceRisk
                )
                if (!binding) return@launch
                deviceId = result.user.deviceId
                fingerprintHash = DeviceIdentity.fingerprintHash(fingerprint)
                if (result.user.email.isNotBlank()) boundEmail = result.user.email.trim()
                userInfo = result.user
                session = result.session
                remainingSec = result.session.remainingSeconds
                bound = true
                binding = false
                lastHeartbeatAt = SystemClock.elapsedRealtime()
                homeErrorCard.visibility = View.GONE
                renderAll()
                refreshHeartbeat(includePayouts = true)
                loadOffers(silent = true)
                loadRedeemCodes(false)
                if (pendingRedeemLinkCode.isNotBlank()) selectTab(TAB_SMOLL)
            } catch (e: ApiException) {
                binding = false
                failure = e.message ?: getString(R.string.generic_error)
                when (e.code) {
                    "DEVICE_LOCKED", "ACCOUNT_LOCKED" -> lockMessage = e.message ?: getString(R.string.signin_locked)
                    "CLONE_DETECTED" -> lockMessage = e.message ?: getString(R.string.signin_locked)
                    "AUTH_INVALID", "AUTH_REQUIRED" -> lockMessage = e.message ?: getString(R.string.session_expired)
                    else -> showError = true
                }
            } catch (t: Throwable) {
                binding = false
                failure = getString(R.string.network_error)
                showError = true
            }
            if (lockMessage != null) {
                signOutEverywhere(lockMessage)
            } else if (showError) {
                showBindError(failure ?: getString(R.string.generic_error))
            }
        }
    }

    private fun bindFrame() {
        homeTimerTitle.text = getString(R.string.home_timer_loading)
        homeTimerNote.text = getString(R.string.home_timer_loading_note)
        homeTimer.text = getString(R.string.home_timer_placeholder)
        homeProgress.progress = 0
        earnStateTitle.text = getString(R.string.earn_state_loading)
        earnStateNote.text = getString(R.string.earn_state_loading_note)
        earnCountdown.text = getString(R.string.home_timer_placeholder)
    }

    private fun showBindError(message: String) {
        homeErrorText.text = message
        homeErrorCard.visibility = View.VISIBLE
        homeTimerTitle.text = getString(R.string.home_timer_connect_blocked)
        homeTimerNote.text = message
        renderAll()
    }

    private fun refreshHeartbeat(includePayouts: Boolean = false) {
        if (!bound || heartbeatInFlight) return
        val user = currentUser ?: return
        if (deviceId.isBlank() || fingerprintHash.isBlank()) return
        val did = deviceId
        val fph = fingerprintHash
        heartbeatInFlight = true
        lastHeartbeatAt = SystemClock.elapsedRealtime()
        scope.launch {
            var errorText: String? = null
            var showError = false
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val data = ApiClient.heartbeat(token, did, fph, includePayouts)
                if (!bound || deviceId != did) return@launch
                val oldState = session?.state
                val oldPoints = userInfo?.points ?: 0L
                userInfo = data.user
                session = data.session
                remainingSec = data.session.remainingSeconds
                if (includePayouts) payouts = data.payouts
                homeErrorCard.visibility = View.GONE
                if (data.user.earningBlocked) {
                    offers = emptyList()
                    offersSignature = ""
                    offersNotice = data.user.earningBlockedMessage.ifBlank { null }
                }
                if (oldState != null && oldState != data.session.state) {
                    if (data.session.state == "limit") {
                        offers = emptyList()
                        offersSignature = ""
                        offersNotice = null
                        earnStatus.visibility = View.GONE
                    } else if (data.session.state == "earning" && currentTab == TAB_EARN) {
                        loadOffers(silent = true)
                    }
                }
                // Part 1: offer points are checked only on the server balance.
                if (pendingPolling && data.user.points > pendingBasePoints) {
                    val gained = data.user.points - pendingBasePoints
                    pendingPolling = false
                    renderPending()
                    showPointsCreditedDialog(gained, data.user.points)
                    if (currentTab == TAB_EARN) loadOffers(silent = true)
                } else if (pendingPolling) {
                    val elapsed = SystemClock.elapsedRealtime() - pendingStartedElapsed
                    if (elapsed >= PENDING_CHECK_MS) {
                        pendingPolling = false
                        pendingTimedOut = true
                        renderPending()
                    }
                }
                if (data.newCodes.isNotEmpty()) handleNewCodes(data.newCodes)
                renderAll()
            } catch (e: ApiException) {
                if (!handleApiError(e)) {
                    errorText = e.message ?: getString(R.string.network_error)
                    showError = true
                }
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
                showError = true
            } finally {
                heartbeatInFlight = false
            }
            if (showError && bound) {
                homeErrorText.text = errorText ?: getString(R.string.network_error)
                homeErrorCard.visibility = View.VISIBLE
                renderHome()
            }
        }
    }

    private fun onTick() {
        if (!bound) return
        if (remainingSec > 0) remainingSec -= 1
        updateTimerViews()
        val elapsed = SystemClock.elapsedRealtime() - lastHeartbeatAt
        val due = (remainingSec <= 0 && elapsed >= 5000L) || elapsed >= 15000L
        if (due) {
            if (pendingPolling) pendingLastPollElapsed = SystemClock.elapsedRealtime()
            refreshHeartbeat(false)
        }
        if (pendingPolling) {
            val nowElapsed = SystemClock.elapsedRealtime()
            // Check every 25 seconds for up to 10 minutes (Part 1).
            if (nowElapsed - pendingStartedElapsed >= PENDING_CHECK_MS) {
                pendingPolling = false
                pendingTimedOut = true
                renderPending()
            } else if (!heartbeatInFlight && nowElapsed - pendingLastPollElapsed >= 25000L) {
                pendingLastPollElapsed = nowElapsed
                refreshHeartbeat(false)
            }
            renderPending()
        }
    }

    private fun handleApiError(e: ApiException): Boolean {
        if (e.httpStatus == 401 || e.code == "AUTH_INVALID" || e.code == "AUTH_REQUIRED") {
            signOutEverywhere(e.message ?: getString(R.string.session_expired))
            return true
        }
        if (e.code == "DEVICE_MISMATCH" || e.code == "NOT_BOUND") {
            signOutEverywhere(getString(R.string.signin_locked))
            return true
        }
        return false
    }

    /* --------------------------------- tabs --------------------------------- */

    private fun selectTab(tab: Int) {
        if (tab == currentTab) return
        currentTab = tab
        updateNav()
        showScreen(tab, animate = true)
        when (tab) {
            TAB_HOME -> renderHome()
            TAB_EARN -> {
                if (bound && session?.state == "earning" && !offersLoaded) {
                    loadOffers(silent = false)
                } else {
                    renderEarn()
                }
            }
            TAB_SMOLL -> {
                renderSmoll()
                if (bound) loadRedeemCodes(true)
            }
            TAB_CASHOUT -> {
                renderCash()
                if (bound) refreshHeartbeat(includePayouts = true)
            }
            TAB_PROFILE -> {
                profileMsg.visibility = View.GONE
                renderProfile()
                if (bound) refreshHeartbeat(false)
            }
        }
    }

    private fun updateNav() {
        for (i in navItems.indices) {
            val selected = i == currentTab
            val item = navItems[i]
            item.isSelected = selected
            item.setBackgroundResource(if (selected) R.drawable.bg_nav_selected else R.drawable.bg_nav_item)
            val icon = navIcons[i]
            icon.animate().cancel()
            icon.animate()
                .scaleX(if (selected) 1.08f else 1f)
                .scaleY(if (selected) 1.08f else 1f)
                .setDuration(180L)
                .start()
        }
    }

    private fun showScreen(tab: Int, animate: Boolean) {
        screens.forEachIndexed { index, view ->
            view.animate().cancel()
            if (index == tab) {
                view.visibility = View.VISIBLE
                if (animate) {
                    view.alpha = 0f
                    view.animate().alpha(1f).setDuration(180L).start()
                } else {
                    view.alpha = 1f
                }
            } else {
                view.visibility = View.GONE
                view.alpha = 1f
            }
        }
    }

    /* -------------------------------- rendering ------------------------------ */

    private fun renderAll() {
        renderHome()
        renderEarn()
        renderSmoll()
        renderCash()
        renderProfile()
    }

    private fun renderHome() {
        val points = userInfo?.points ?: 0L
        homePoints.text = bn(formatPoints(points))
        homeTaka.text = "≈ ৳ " + bn(String.format(Locale.US, "%.2f", points / 100.0))
        when {
            userInfo?.earningBlocked == true -> {
                homeTimerTitle.text = getString(R.string.home_timer_blocked)
                homeTimerNote.text = userInfo?.earningBlockedMessage?.ifBlank { null }
                    ?: getString(R.string.earn_blocked_generic)
            }
            session?.state == "earning" -> {
                homeTimerTitle.text = getString(R.string.home_timer_earning)
                homeTimerNote.text = getString(R.string.home_timer_earning_note)
            }
            session?.state == "limit" -> {
                homeTimerTitle.text = getString(R.string.home_timer_limit)
                homeTimerNote.text = getString(R.string.home_timer_limit_note)
            }
            else -> {
                if (homeErrorCard.visibility == View.VISIBLE && homeErrorText.text.isNotBlank()) {
                    homeTimerTitle.text = getString(R.string.home_timer_connect_blocked)
                    homeTimerNote.text = homeErrorText.text
                } else {
                    homeTimerTitle.text = getString(R.string.home_timer_loading)
                    homeTimerNote.text = getString(R.string.home_timer_loading_note)
                }
            }
        }
        btnHomeEarn.isEnabled = bound
        updateTimerViews()
    }

    private fun updateTimerViews() {
        val seconds = remainingSec.coerceAtLeast(0L)
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        val text = bn(String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, secs))
        homeTimer.text = text
        earnCountdown.text = text
        homeProgress.max = 21600
        homeProgress.progress = seconds.coerceAtMost(21600L).toInt()
    }

    private fun renderProfile() {
        val info = userInfo
        val displayName = info?.name?.ifBlank { null }
            ?: currentUser?.displayName?.ifBlank { null }
            ?: getString(R.string.profile_loading)
        profileName.text = displayName
        profileEmail.text = info?.email?.ifBlank { null }
            ?: currentUser?.email?.ifBlank { null }
            ?: "—"
        val code = info?.deviceCode.orEmpty()
        profileCode.text = if (code.length == 12) formatDeviceCode(code) else getString(R.string.profile_loading)
        btnCopyCode.isEnabled = code.length == 12
        val allowed = info?.allowLogout == true
        btnProfileLogout.visibility = if (allowed) View.VISIBLE else View.GONE
        btnProfileLogout.isEnabled = allowed && !logoutBusy
        (btnProfileLogout as? TextView)?.text = if (logoutBusy) getString(R.string.profile_logout_busy) else getString(R.string.profile_logout)
    }

    /** "ABCD1234EFGH" -> "ABCD 1234 EFGH" so it is easy to read out loud. */
    private fun formatDeviceCode(code: String): String {
        val clean = code.uppercase()
        return listOf(clean.take(4), clean.substring(4, 8), clean.substring(8, 12)).joinToString(" ")
    }

    private fun copyDeviceCode() {
        val code = userInfo?.deviceCode.orEmpty()
        if (code.length != 12) return
        try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("device_code", code))
            toast(getString(R.string.profile_copied))
        } catch (_: Throwable) {
            toast(getString(R.string.profile_copy_failed))
        }
    }

    /** Logout is OFF by default. The button appears only when the server says allowLogout = true. */
    private fun confirmLogout() {
        if (logoutBusy) return
        val info = userInfo
        if (info?.allowLogout != true) {
            btnProfileLogout.visibility = View.GONE
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.profile_logout_title)
            .setMessage(R.string.profile_logout_message)
            .setPositiveButton(R.string.profile_logout_yes) { _, _ -> requestLogout() }
            .setNegativeButton(R.string.profile_logout_cancel, null)
            .show()
    }

    private fun requestLogout() {
        if (logoutBusy) return
        val user = currentUser ?: return
        if (userInfo?.allowLogout != true) {
            btnProfileLogout.visibility = View.GONE
            return
        }
        logoutBusy = true
        profileMsg.visibility = View.GONE
        renderProfile()
        scope.launch {
            var allowed = false
            var errorText: String? = null
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                // The server is the judge: it rejects logout when allowLogout is off.
                ApiClient.logout(token)
                allowed = true
            } catch (e: ApiException) {
                if (e.code == "LOGOUT_NOT_ALLOWED" || e.httpStatus == 403) {
                    val old = userInfo
                    if (old != null) userInfo = old.copy(allowLogout = false)
                    errorText = getString(R.string.profile_logout_blocked)
                } else if (!handleApiError(e)) {
                    errorText = e.message ?: getString(R.string.generic_error)
                }
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            }
            logoutBusy = false
            if (allowed) {
                signOutMessage = null
                signOutEverywhere(null)
            } else if (errorText != null) {
                profileMsg.text = errorText
                profileMsg.visibility = View.VISIBLE
                renderProfile()
            }
        }
    }

    private fun renderEarn() {
        val state = session?.state
        val earning = state == "earning"
        val limitReached = state == "limit"
        renderPending()
        renderLocker()
        renderVideo()

        earnStateTitle.text = when {
            limitReached -> getString(R.string.earn_state_limit)
            earning -> getString(R.string.earn_state_earning)
            else -> getString(R.string.earn_state_loading)
        }
        earnStateNote.text = when {
            limitReached -> getString(R.string.earn_state_limit_note)
            earning -> getString(R.string.earn_state_earning_note)
            else -> getString(R.string.earn_state_loading_note)
        }
        btnEarnRefresh.isEnabled = bound && earning && !offersLoading

        if (limitReached) {
            offersSignature = ""
            offersContainer.removeAllViews()
            offersContainer.visibility = View.GONE
            earnProgress.visibility = View.GONE
            earnStatus.visibility = View.GONE
            earnEmpty.visibility = View.VISIBLE
            earnEmpty.text = getString(R.string.earn_state_limit_note)
            return
        }

        if (!earning) {
            offersSignature = ""
            offersContainer.removeAllViews()
            offersContainer.visibility = View.GONE
            earnProgress.visibility = View.GONE
            earnStatus.visibility = View.GONE
            earnEmpty.visibility = View.VISIBLE
            earnEmpty.text = if (bound) getString(R.string.earn_loading) else getString(R.string.earn_need_bind)
            return
        }

        if (offersLoading) {
            offersContainer.visibility = View.GONE
            earnProgress.visibility = View.VISIBLE
            earnStatus.visibility = View.GONE
            earnEmpty.visibility = View.VISIBLE
            earnEmpty.text = getString(R.string.earn_loading)
            return
        }

        earnProgress.visibility = View.GONE
        if (offers.isEmpty()) {
            offersSignature = ""
            offersContainer.removeAllViews()
            offersContainer.visibility = View.GONE
            earnEmpty.visibility = View.VISIBLE
            earnEmpty.text = offersNotice ?: getString(R.string.earn_empty)
            return
        }

        earnEmpty.visibility = View.GONE
        offersContainer.visibility = View.VISIBLE
        renderOffers()
    }

    private fun renderOffers() {
        val signature = offers.joinToString("|") { it.url + "#" + it.title + "#" + it.estPoints }
        if (signature == offersSignature && offersContainer.childCount > 0) return
        offersContainer.removeAllViews()
        val inflater = layoutInflater
        for (offer in offers) {
            val item = inflater.inflate(R.layout.item_offer, offersContainer, false)
            item.findViewById<TextView>(R.id.offer_title).text = offer.title
            val desc = item.findViewById<TextView>(R.id.offer_desc)
            if (offer.description.isBlank()) {
                desc.visibility = View.GONE
            } else {
                desc.text = offer.description
            }
            val pill = item.findViewById<TextView>(R.id.offer_points)
            if (offer.estPoints > 0L) {
                pill.text = getString(R.string.earn_est_points, bn(formatPoints(offer.estPoints)))
            } else {
                pill.visibility = View.GONE
            }
            val stepsBox = item.findViewById<LinearLayout>(R.id.offer_steps_container)
            val guideToggle = item.findViewById<TextView>(R.id.offer_guide_toggle)
            val steps = offer.steps.ifEmpty { listOf("অফার খুলুন", "পেজে যা চায় পুরোটা পূরণ করুন", "সাবমিট শেষ করে অ্যাপে ফিরুন", "কয়েক মিনিটে পয়েন্ট যোগ হবে") }
            stepsBox.removeAllViews()
            steps.forEachIndexed { index, step ->
                val row = TextView(this)
                row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                row.setTextColor(ContextCompat.getColor(this, R.color.ink_2))
                row.setBackgroundResource(R.drawable.bg_soft_row)
                row.setPadding(dp(11), dp(9), dp(11), dp(9))
                row.setLineSpacing(dp(2).toFloat(), 1f)
                row.text = getString(R.string.offer_step_format, index + 1, step)
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(5)
                row.layoutParams = lp
                stepsBox.addView(row)
            }
            var stepsOpen = false
            guideToggle.setOnClickListener {
                stepsOpen = !stepsOpen
                stepsBox.visibility = if (stepsOpen) View.VISIBLE else View.GONE
                guideToggle.text = getString(if (stepsOpen) R.string.offer_guide_hide else R.string.offer_guide)
            }
            item.findViewById<View>(R.id.offer_open).setOnClickListener { openInBrowser(offer.url, forOffer = true) }
            offersContainer.addView(item)
        }
        offersSignature = signature
    }

    private fun renderCash() {
        val points = userInfo?.points ?: 0L
        val wholeTaka = points / 100L
        cashTaka.text = "৳ " + bn(formatPoints(wholeTaka))
        cashPoints.text = getString(R.string.cash_points_format, bn(formatPoints(points)))
        btnCashout.isEnabled = bound && points >= 5000L && !cashBusy
        cashProgress.visibility = if (cashBusy) View.VISIBLE else View.GONE
        (btnCashout as? TextView)?.text = if (cashBusy) getString(R.string.cash_processing) else getString(R.string.cash_button)
        renderPayouts()
    }

    private fun renderPayouts() {
        cashPayoutsContainer.removeAllViews()
        if (payouts.isEmpty()) {
            cashPayoutsEmpty.visibility = View.VISIBLE
            return
        }
        cashPayoutsEmpty.visibility = View.GONE
        for (payout in payouts.take(5)) {
            val row = TextView(this)
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            row.setTextColor(ContextCompat.getColor(this, R.color.navy))
            row.setBackgroundResource(R.drawable.bg_soft_row)
            val pad = dp(12)
            row.setPadding(pad, pad, pad, pad)
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.topMargin = dp(8)
            row.layoutParams = params
            val label = when (payout.status) {
                "paid" -> getString(R.string.payout_paid)
                "rejected" -> getString(R.string.payout_rejected)
                else -> getString(R.string.payout_requested)
            }
            val date = bn((payout.requestedAt ?: "").take(10).replace("-", "/"))
            row.text = getString(R.string.cash_payout_row, bn(formatPoints(payout.taka)), label, date)
            cashPayoutsContainer.addView(row)
        }
    }

    /* --------------------------------- offers -------------------------------- */

    private fun loadOffers(silent: Boolean) {
        if (!bound || offersLoading) return
        if (session?.state != "earning") {
            renderEarn()
            return
        }
        val user = currentUser ?: return
        val did = deviceId
        val fph = fingerprintHash
        offersLoading = true
        earnStatus.visibility = View.GONE
        renderEarn()
        scope.launch {
            var success = false
            var authHandled = false
            var errorText: String? = null
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val result = ApiClient.offers(token, did, fph, "k24-app/1.0 (Android)")
                if (bound && deviceId == did) {
                    val oldState = session?.state
                    session = result.session
                    remainingSec = result.session.remainingSeconds
                    offers = result.offers
                    offersNotice = result.notice.ifBlank { null }
                    offersLoaded = true
                    lastHeartbeatAt = SystemClock.elapsedRealtime()
                    if (oldState != null && oldState != result.session.state && result.session.state == "limit") {
                        offersSignature = ""
                    }
                    success = true
                }
            } catch (e: ApiException) {
                if (handleApiError(e)) authHandled = true else errorText = e.message ?: getString(R.string.earn_offers_error)
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            }
            offersLoading = false
            if (success) {
                renderAll()
            } else if (!authHandled && bound && deviceId == did) {
                val message = errorText ?: getString(R.string.earn_offers_error)
                offersNotice = message
                earnStatus.text = message
                earnStatus.visibility = View.VISIBLE
                renderEarn()
                if (!silent) toast(message)
            }
        }
    }

    private fun openInBrowser(url: String, forOffer: Boolean = false) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            toast(getString(R.string.earn_link_unsafe))
            return
        }
        // Offers open in the app's own locked-down browser (AdBrowserActivity).
        // No Chrome or external browser is needed.
        try {
            browserOpenedForOffer = forOffer
            val intent = Intent(this, AdBrowserActivity::class.java)
                .putExtra(AdBrowserActivity.EXTRA_URL, url)
            adBrowserLauncher.launch(intent)
        } catch (t: Throwable) {
            browserOpenedForOffer = false
            toast(getString(R.string.generic_error))
        }
    }

    /* ---------------- offer guide, pending check, locker, video ---------------- */

    private fun startPendingCheck() {
        pendingBasePoints = userInfo?.points ?: 0L
        pendingPolling = true
        pendingTimedOut = false
        pendingVideoPoints = 0L
        pendingStartedElapsed = SystemClock.elapsedRealtime()
        pendingLastPollElapsed = pendingStartedElapsed
        renderPending()
    }

    private fun renderPending() {
        if (!::pendingCard.isInitialized) return
        if (pendingPolling) {
            pendingCard.visibility = View.VISIBLE
            pendingTitle.text = getString(R.string.pending_title)
            pendingNote.text = getString(R.string.pending_note)
        } else if (pendingTimedOut) {
            pendingCard.visibility = View.VISIBLE
            pendingTitle.text = getString(R.string.pending_title)
            pendingNote.text = getString(R.string.pending_failed)
        } else {
            pendingCard.visibility = View.GONE
        }
    }

    private fun showPointsCreditedDialog(gained: Long, newPoints: Long) {
        pendingTimedOut = false
        val msg = getString(
            R.string.pending_credited_message,
            bn(formatPoints(gained)),
            bn(String.format("%.2f", gained / 100.0)),
            bn(formatPoints(newPoints)),
            bn(String.format("%.2f", newPoints / 100.0))
        )
        enqueueDialog(getString(R.string.pending_credited_title), msg, getString(R.string.pending_ok)) {}
    }

    private fun updateLockerSafeIndicator() {
        if (!::lockerSafe.isInitialized) return
        val text = lockerLink.text.toString().trim()
        val isHttps = text.startsWith("https://", ignoreCase = true) && text.length > 8
        when {
            text.isEmpty() -> {
                lockerSafe.visibility = View.GONE
            }
            isHttps -> {
                lockerSafe.text = getString(R.string.locker_safe_ok)
                lockerSafe.setTextColor(ContextCompat.getColor(this, R.color.success))
                lockerSafe.visibility = View.VISIBLE
            }
            else -> {
                lockerSafe.text = getString(R.string.locker_safe_bad)
                lockerSafe.setTextColor(ContextCompat.getColor(this, R.color.navy))
                lockerSafe.visibility = View.VISIBLE
            }
        }
        btnLockerOpen.isEnabled = bound && !lockerBusy && isHttps
    }

    private fun renderLocker() {
        if (!::btnLockerOpen.isInitialized) return
        lockerProgress.visibility = if (lockerBusy) View.VISIBLE else View.GONE
        updateLockerSafeIndicator()
    }

    private fun startLocker() {
        if (!bound) {
            toast(getString(R.string.smoll_need_bind))
            return
        }
        if (lockerBusy) return
        val link = lockerLink.text.toString().trim()
        if (!link.startsWith("https://", ignoreCase = true)) {
            lockerMsg.text = getString(R.string.locker_safe_bad)
            lockerMsg.visibility = View.VISIBLE
            return
        }
        val user = currentUser ?: return
        val did = deviceId
        val fph = fingerprintHash
        lockerBusy = true
        lockerMsg.text = getString(R.string.locker_working)
        lockerMsg.visibility = View.VISIBLE
        renderLocker()
        scope.launch {
            var errorText: String? = null
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val start = ApiClient.lockerStart(token, did, fph, link)
                lockerBusy = false
                renderLocker()
                val intent = Intent(this@MainActivity, LockerActivity::class.java)
                    .putExtra(LockerActivity.EXTRA_ID_TOKEN, token)
                    .putExtra(LockerActivity.EXTRA_DEVICE_ID, did)
                    .putExtra(LockerActivity.EXTRA_FPH, fph)
                    .putExtra(LockerActivity.EXTRA_SID, start.sessionId)
                    .putExtra(LockerActivity.EXTRA_TOKEN, start.token)
                    .putExtra(LockerActivity.EXTRA_PAGE_URL, start.pageUrl)
                    .putExtra(LockerActivity.EXTRA_LINK, start.link)
                    .putExtra(LockerActivity.EXTRA_EXPIRES_IN, start.expiresInSec)
                lockerLauncher.launch(intent)
            } catch (e: ApiException) {
                if (!handleApiError(e)) errorText = e.message ?: getString(R.string.generic_error)
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            }
            if (errorText != null) {
                lockerBusy = false
                lockerMsg.text = errorText
                lockerMsg.visibility = View.VISIBLE
                renderLocker()
            }
        }
    }

    private fun showLockerUnlockedDialog(link: String, code: String) {
        val message = if (code.isNotBlank()) {
            getString(R.string.locker_unlocked_message, link, code)
        } else {
            getString(R.string.locker_unlocked_no_code, link)
        }
        enqueueDialog(getString(R.string.locker_unlocked_title), message, getString(R.string.locker_open_link)) {
            if (link.startsWith("https://", ignoreCase = true)) openInBrowser(link, forOffer = false)
        }
    }

    private fun renderVideo() {
        if (!::videoNote.isInitialized) return
        videoNote.text = getString(R.string.video_note_format, videoDurationSec)
        if (videoRewardPoints > 0L) {
            videoPoints.text = getString(R.string.video_reward, bn(formatPoints(videoRewardPoints)))
            videoPoints.visibility = View.VISIBLE
        } else {
            videoPoints.visibility = View.GONE
        }
        btnVideoWatch.isEnabled = bound && !videoBusy && session?.state != "limit"
        videoProgress.visibility = if (videoBusy) View.VISIBLE else View.GONE
        (btnVideoWatch as? TextView)?.text = if (videoBusy) getString(R.string.video_starting) else getString(R.string.video_watch)
    }

    private fun startRewardedVideo() {
        if (!bound) {
            toast(getString(R.string.smoll_need_bind))
            return
        }
        if (videoBusy) return
        val user = currentUser ?: return
        val did = deviceId
        val fph = fingerprintHash
        videoBusy = true
        videoMsg.visibility = View.GONE
        renderVideo()
        scope.launch {
            var errorText: String? = null
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val start = ApiClient.rewardedStart(token, did, fph, null)
                videoDurationSec = start.durationSec
                videoRewardPoints = start.points
                videoBusy = false
                videoMsg.text = start.note
                videoMsg.visibility = View.VISIBLE
                renderVideo()
                val intent = Intent(this@MainActivity, RewardedAdActivity::class.java)
                    .putExtra(RewardedAdActivity.EXTRA_ID_TOKEN, token)
                    .putExtra(RewardedAdActivity.EXTRA_DEVICE_ID, did)
                    .putExtra(RewardedAdActivity.EXTRA_FPH, fph)
                    .putExtra(RewardedAdActivity.EXTRA_SID, start.sessionId)
                    .putExtra(RewardedAdActivity.EXTRA_PAGE_URL, start.pageUrl)
                    .putExtra(RewardedAdActivity.EXTRA_DURATION, start.durationSec)
                    .putExtra(RewardedAdActivity.EXTRA_POINTS, start.points)
                rewardedLauncher.launch(intent)
            } catch (e: ApiException) {
                if (!handleApiError(e)) {
                    errorText = if (e.code == "REWARD_LIMIT") getString(R.string.video_limit) else (e.message ?: getString(R.string.generic_error))
                }
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            }
            if (errorText != null) {
                videoBusy = false
                videoMsg.text = errorText
                videoMsg.visibility = View.VISIBLE
                renderVideo()
            }
        }
    }

    /* ------------------------------ Smoll Earning ---------------------------- */

    private fun enqueueDialog(title: String?, message: String, positive: String, onPositive: () -> Unit) {
        dialogQueue.addLast {
            val builder = AlertDialog.Builder(this)
            if (title != null) builder.setTitle(title)
            builder.setMessage(message)
            builder.setPositiveButton(positive) { _, _ -> onPositive() }
            val dialog = builder.create()
            dialog.setOnDismissListener {
                dialogShowing = false
                nextQueuedDialog()
            }
            dialog.show()
        }
        if (!dialogShowing) nextQueuedDialog()
    }

    private fun nextQueuedDialog() {
        val next = dialogQueue.removeFirstOrNull()
        if (next == null) {
            dialogShowing = false
            return
        }
        dialogShowing = true
        next()
    }

    private fun handleNewCodes(codes: List<RedeemCodeInfo>) {
        for (c in codes.take(2)) {
            if (c.code.isBlank()) continue
            val msg = getString(
                R.string.smoll_code_new_message,
                c.code,
                bn(formatPoints(c.points)),
                bn(formatPoints(c.taka))
            )
            enqueueDialog(getString(R.string.smoll_code_new_title), msg, getString(R.string.smoll_copy_code)) {
                copyToClipboard("redeem_code", c.code)
                toast(getString(R.string.smoll_copied))
            }
        }
        loadRedeemCodes(false)
    }

    private fun loadRedeemCodes(showError: Boolean) {
        if (!bound || smollLoading) return
        val user = currentUser ?: return
        val did = deviceId
        val fph = fingerprintHash
        smollLoading = true
        scope.launch {
            var errorText: String? = null
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val list = ApiClient.redeemMy(token, did, fph)
                if (bound && deviceId == did) {
                    smollCodes = list
                    renderSmoll()
                }
            } catch (e: ApiException) {
                if (!handleApiError(e)) errorText = e.message ?: getString(R.string.smoll_load_error)
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            } finally {
                smollLoading = false
            }
            if (showError && errorText != null && bound) {
                smollMsg.text = errorText
                smollMsg.visibility = View.VISIBLE
            }
        }
    }

    private fun renderSmoll() {
        if (!::smollCodesContainer.isInitialized) return
        smollProgress.visibility = if (smollBusy) View.VISIBLE else View.GONE
        btnRedeemCode.isEnabled = bound && !smollBusy
        (btnRedeemCode as? TextView)?.text = if (smollBusy) getString(R.string.smoll_redeeming) else getString(R.string.smoll_redeem_button)
        smollCodesContainer.removeAllViews()
        if (smollCodes.isEmpty()) {
            smollEmpty.visibility = View.VISIBLE
            smollEmpty.text = getString(R.string.smoll_no_codes)
            return
        }
        smollEmpty.visibility = View.GONE
        for (c in smollCodes.take(30)) {
            val card = LinearLayout(this)
            card.orientation = LinearLayout.VERTICAL
            card.setBackgroundResource(R.drawable.bg_card)
            card.setPadding(dp(14), dp(12), dp(14), dp(12))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(10)
            card.layoutParams = lp

            val codeView = TextView(this)
            codeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            codeView.setTextColor(ContextCompat.getColor(this, R.color.navy))
            codeView.setTypeface(codeView.typeface, android.graphics.Typeface.BOLD)
            codeView.text = c.code
            card.addView(codeView)

            val statusLabel = when (c.status) {
                "redeemed" -> getString(R.string.smoll_status_redeemed)
                "expired" -> getString(R.string.smoll_status_expired)
                else -> getString(R.string.smoll_status_active)
            }
            val sourceLabel = if (c.source == "link") getString(R.string.smoll_source_link) else getString(R.string.smoll_source_offer)
            val info = TextView(this)
            info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            info.setTextColor(ContextCompat.getColor(this, R.color.ink_2))
            info.setPadding(0, dp(4), 0, 0)
            var line = getString(R.string.smoll_code_row, sourceLabel, bn(formatPoints(c.points)), bn(formatPoints(c.taka))) + " · " + statusLabel
            if (c.status == "active" && c.expiresAt.length >= 10) {
                line += "\n" + getString(R.string.smoll_expiry, bn(c.expiresAt.take(10).replace("-", "/")))
            }
            info.text = line
            card.addView(info)

            if (c.status == "active") {
                val actions = LinearLayout(this)
                actions.orientation = LinearLayout.HORIZONTAL
                actions.setPadding(0, dp(8), 0, 0)
                val copyBtn = TextView(this)
                copyBtn.text = getString(R.string.smoll_copy)
                copyBtn.setTextColor(ContextCompat.getColor(this, R.color.navy))
                copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                copyBtn.setTypeface(copyBtn.typeface, android.graphics.Typeface.BOLD)
                copyBtn.setBackgroundResource(R.drawable.bg_button_outline)
                copyBtn.setPadding(dp(14), dp(8), dp(14), dp(8))
                copyBtn.setOnClickListener {
                    copyToClipboard("redeem_code", c.code)
                    toast(getString(R.string.smoll_copied))
                }
                actions.addView(copyBtn)
                val shareBtn = TextView(this)
                shareBtn.text = getString(R.string.smoll_share)
                shareBtn.setTextColor(ContextCompat.getColor(this, R.color.white))
                shareBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                shareBtn.setTypeface(shareBtn.typeface, android.graphics.Typeface.BOLD)
                shareBtn.setBackgroundResource(R.drawable.bg_button_navy)
                shareBtn.setPadding(dp(14), dp(8), dp(14), dp(8))
                val slp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                slp.leftMargin = dp(8)
                shareBtn.layoutParams = slp
                shareBtn.setOnClickListener { shareCode(c) }
                actions.addView(shareBtn)
                card.addView(actions)
            }
            smollCodesContainer.addView(card)
        }
    }

    private fun submitRedeemCode() {
        if (!bound) {
            smollMsg.text = getString(R.string.smoll_need_bind)
            smollMsg.visibility = View.VISIBLE
            return
        }
        if (smollBusy) return
        val raw = smollCodeInput.text.toString().trim()
        if (raw.isBlank()) {
            smollMsg.text = getString(R.string.smoll_code_empty)
            smollMsg.visibility = View.VISIBLE
            return
        }
        val user = currentUser ?: return
        val did = deviceId
        val fph = fingerprintHash
        smollBusy = true
        smollMsg.visibility = View.GONE
        renderSmoll()
        scope.launch {
            var errorText: String? = null
            var success: RedeemClaimResult? = null
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                success = ApiClient.redeemClaim(token, did, fph, raw)
            } catch (e: ApiException) {
                if (!handleApiError(e)) errorText = e.message ?: getString(R.string.generic_error)
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            }
            smollBusy = false
            val ok = success
            if (ok != null && bound && deviceId == did) {
                val old = userInfo
                if (old != null) userInfo = old.copy(points = ok.userPoints)
                smollCodeInput.setText("")
                smollMsg.text = ok.message.ifBlank { getString(R.string.smoll_code_ok, bn(formatPoints(ok.points))) }
                smollMsg.visibility = View.VISIBLE
                renderAll()
                refreshHeartbeat(includePayouts = true)
                loadRedeemCodes(false)
            } else if (errorText != null) {
                smollMsg.text = errorText
                smollMsg.visibility = View.VISIBLE
            }
            renderSmoll()
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Throwable) {
            toast(getString(R.string.smoll_copy_failed))
        }
    }

    private fun shareCode(c: RedeemCodeInfo) {
        val shareUrl = c.shareUrl.ifBlank { "https://cscodex1.freebuff.app/r/" + c.code }
        val text = c.code + "\n" + getString(R.string.smoll_code_new_title) + "\n" + shareUrl
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(send, getString(R.string.smoll_share)))
        } catch (_: Throwable) {
            copyToClipboard("redeem_code", text)
            toast(getString(R.string.smoll_copied))
        }
    }

    /* --------------------------------- cashout ------------------------------- */

    private fun submitCashout() {
        if (!bound) {
            cashMsg.text = getString(R.string.cash_need_signin)
            cashMsg.visibility = View.VISIBLE
            return
        }
        if (cashBusy) return
        val points = userInfo?.points ?: 0L
        if (points < 5000L) {
            cashMsg.text = getString(R.string.cash_below_min)
            cashMsg.visibility = View.VISIBLE
            return
        }
        val bkash = normalizeBkash(cashBkash.text.toString())
        if (bkash == null) {
            cashMsg.text = getString(R.string.cash_bad_number)
            cashMsg.visibility = View.VISIBLE
            return
        }
        val user = currentUser ?: return
        val did = deviceId
        val fph = fingerprintHash
        cashBusy = true
        cashMsg.visibility = View.GONE
        renderCash()
        scope.launch {
            var success = false
            var authHandled = false
            var errorText: String? = null
            var newPoints = 0L
            var taka = 0L
            var serverMessage = ""
            try {
                val token = user.getIdToken(false).await().token
                    ?: throw ApiException("AUTH_INVALID", getString(R.string.session_expired), 401)
                val integrityToken = IntegrityHelper.fetchToken(this@MainActivity, token)
                val result = ApiClient.cashout(token, did, fph, bkash, integrityToken)
                if (bound && deviceId == did) {
                    success = true
                    newPoints = result.points
                    taka = result.taka
                    serverMessage = result.message
                }
            } catch (e: ApiException) {
                if (handleApiError(e)) authHandled = true else errorText = e.message ?: getString(R.string.generic_error)
            } catch (t: Throwable) {
                errorText = getString(R.string.network_error)
            }
            cashBusy = false
            if (authHandled) return@launch
            if (success) {
                val old = userInfo
                if (old != null && deviceId == did) userInfo = old.copy(points = newPoints)
                cashBkash.setText("")
                cashMsg.text = serverMessage.ifBlank { getString(R.string.cash_success, bn(formatPoints(taka))) }
                cashMsg.visibility = View.VISIBLE
                renderAll()
                refreshHeartbeat(includePayouts = true)
            } else {
                cashMsg.text = errorText ?: getString(R.string.generic_error)
                cashMsg.visibility = View.VISIBLE
                renderCash()
            }
        }
    }

    private fun normalizeBkash(input: String): String? {
        var value = input.replace(Regex("[\\s-]"), "")
        if (value.matches(Regex("^\\+?8801[3-9]\\d{8}$"))) {
            value = "0" + value.replace(Regex("^\\+?880"), "")
        }
        return if (value.matches(Regex("^01[3-9]\\d{8}$"))) value else null
    }

    /* --------------------------------- helpers ------------------------------- */

    private fun mapSignInError(t: Throwable): String {
        val text = t.message.orEmpty()
        if (t is FirebaseAuthException) {
            when (t.errorCode) {
                "ERROR_NETWORK_REQUEST_FAILED" -> return getString(R.string.signin_network)
                "ERROR_OPERATION_NOT_ALLOWED", "ERROR_APP_NOT_AUTHORIZED",
                "ERROR_INVALID_IDP_RESPONSE", "ERROR_INVALID_CREDENTIAL" -> return getString(R.string.signin_config_error)
            }
        }
        if (text.contains("CONFIGURATION_NOT_FOUND") || text.contains("DEVELOPER_ERROR")) {
            return getString(R.string.signin_config_error)
        }
        return getString(R.string.signin_failed)
    }

    private fun mapGoogleError(code: Int): String {
        return when (code) {
            12501 -> getString(R.string.signin_cancelled)
            12500, 12502 -> getString(R.string.signin_missing_play)
            7 -> getString(R.string.signin_network)
            10 -> getString(R.string.signin_config_error)
            else -> getString(R.string.signin_failed) + " (" + code + ")"
        }
    }

    private fun formatPoints(value: Long): String = String.format(Locale.US, "%,d", value)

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

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val TAB_HOME = 0
        private const val TAB_EARN = 1
        private const val TAB_SMOLL = 2
        private const val TAB_CASHOUT = 3
        private const val TAB_HELP = 4
        private const val TAB_PROFILE = 5
        private const val PENDING_CHECK_MS = 10 * 60 * 1000L // 10 minutes
    }
}
