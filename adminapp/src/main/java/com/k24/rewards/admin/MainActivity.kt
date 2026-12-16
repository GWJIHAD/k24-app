package com.k24.rewards.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException as GoogleApiException
import com.google.android.material.button.MaterialButton
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * k24 Admin — owner-only control app.
 *
 * Gate: Google sign-in -> /admin/ads/me with the Firebase ID token only.
 * The server checks uid == OWNER_UID AND custom claim admin == true. If that
 * check fails the app shows "Not allowed" and loads NOTHING.
 *
 * This app has no earning UI. Tabs: Users, Cash-outs (Paid button), Settings,
 * Ad networks (add / edit / disable / delete). There is no console secret or
 * network key inside this APK.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var container: FrameLayout
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var firebaseReady = false
    private var firebaseSetupMessage: String? = null
    private var googleClient: GoogleSignInClient? = null
    private var auth: FirebaseAuth? = null

    private var signingIn = false
    private var checkingAccess = false
    private var me: AdminMe? = null
    private var pendingMessage: String? = null

    private var contentBox: LinearLayout? = null
    private val tabButtons = mutableListOf<MaterialButton>()
    private var currentTab = TAB_USERS
    private var userQuery = ""

    private val authStateListener = FirebaseAuth.AuthStateListener { fa -> onAuthState(fa) }

    private val googleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        handleGoogleResult(result)
    }

    /* -------------------------------- lifecycle ------------------------------ */

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SignatureCheck.isAllowed(this)) {
            showSignatureBlocked()
            return
        }
        container = FrameLayout(this).apply {
            setBackgroundColor(col(R.color.bg))
        }
        setContentView(container)
        firebaseReady = setupFirebase()
        showSignIn(if (firebaseReady) null else (firebaseSetupMessage ?: getString(R.string.signin_setup_missing)))
        if (firebaseReady) auth?.addAuthStateListener(authStateListener)
    }

    override fun onDestroy() {
        if (firebaseReady) {
            try {
                auth?.removeAuthStateListener(authStateListener)
            } catch (_: Throwable) {
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun showSignatureBlocked() {
        val view = TextView(this).apply {
            setBackgroundColor(col(R.color.bg))
            setTextColor(col(R.color.ink))
            setPadding(dp(28), dp(80), dp(28), dp(28))
            gravity = Gravity.CENTER_HORIZONTAL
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
            val webClientId = (if (hasServices) AppConfig.resourceString(this, "default_web_client_id") else "")
                .ifBlank { AppConfig.GOOGLE_WEB_CLIENT_ID }
            if (webClientId.isBlank() || webClientId.startsWith("PASTE_")) {
                firebaseSetupMessage = getString(R.string.signin_setup_missing)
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
            firebaseSetupMessage = "Firebase could not start: " + (t.localizedMessage ?: "unknown error")
            false
        }
    }

    /* --------------------------------- auth ---------------------------------- */

    private fun onAuthState(fa: FirebaseAuth) {
        val user = fa.currentUser
        if (user == null) {
            me = null
            checkingAccess = false
            signingIn = false
            contentBox = null
            tabButtons.clear()
            showSignIn(pendingMessage)
            return
        }
        pendingMessage = null
        if (me != null) return
        checkAccess(user)
    }

    private fun startGoogleSignIn() {
        if (!firebaseReady) {
            showSignIn(firebaseSetupMessage ?: getString(R.string.signin_setup_missing))
            return
        }
        if (signingIn) return
        val client = googleClient ?: return showSignIn("Google sign-in is not ready.")
        signingIn = true
        showSignIn(null)
        try {
            googleLauncher.launch(client.signInIntent)
        } catch (t: Throwable) {
            signingIn = false
            showSignIn("Google Play Services is missing or not working.")
        }
    }

    private fun handleGoogleResult(result: ActivityResult) {
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                .getResult(GoogleApiException::class.java)
            val idToken = account.idToken
            if (idToken.isNullOrBlank()) {
                signingIn = false
                showSignIn("Google did not return a sign-in token. Try again.")
                return
            }
            signingIn = true
            showSignIn(null)
            scope.launch {
                try {
                    val credential = GoogleAuthProvider.getCredential(idToken, null)
                    auth?.signInWithCredential(credential)?.await()
                } catch (t: Throwable) {
                    signingIn = false
                    showSignIn("Google sign-in failed: " + (t.localizedMessage ?: "unknown error"))
                }
            }
        } catch (e: GoogleApiException) {
            signingIn = false
            val message = when (e.statusCode) {
                12501 -> "Sign-in cancelled."
                7 -> "Network error. Check the internet and try again."
                10 -> "Google sign-in is not configured for this app yet (check SHA-1 and Web client ID in Firebase)."
                else -> "Google sign-in failed (code ${e.statusCode})."
            }
            showSignIn(message)
        } catch (t: Throwable) {
            signingIn = false
            showSignIn("Google sign-in failed. Try again.")
        }
    }

    /** Server is the only judge: owner uid AND admin === true claim. */
    private fun checkAccess(user: FirebaseUser) {
        if (checkingAccess) return
        checkingAccess = true
        showVerifying()
        scope.launch {
            try {
                val token = user.getIdToken(true).await().token
                    ?: throw AdminApiException("AUTH_REQUIRED", "No sign-in token. Sign in again.", 401)
                val adminMe = AdminApi.me(token)
                if (auth?.currentUser?.uid != user.uid) return@launch
                me = adminMe
                showMain(adminMe)
            } catch (e: AdminApiException) {
                if (auth?.currentUser?.uid != user.uid) return@launch
                if (e.code == "ADMIN_NOT_ALLOWED" || e.status == 403) {
                    signOutWith("Not allowed. This app is only for the owner Google account with the admin claim.")
                } else if (e.code == "AUTH_REQUIRED" || e.code == "AUTH_INVALID" || e.status == 401) {
                    signOutWith("Session expired. Sign in again.")
                } else {
                    showAccessError(e.message ?: "Could not check owner access.")
                }
            } catch (t: Throwable) {
                if (auth?.currentUser?.uid == user.uid) {
                    showAccessError("Could not check owner access. Check the internet and try again.")
                }
            } finally {
                checkingAccess = false
            }
        }
    }

    private suspend fun currentToken(forceRefresh: Boolean = false): String {
        val user = auth?.currentUser
            ?: throw AdminApiException("AUTH_REQUIRED", "Not signed in.", 401)
        return user.getIdToken(forceRefresh).await().token
            ?: throw AdminApiException("AUTH_REQUIRED", "No sign-in token. Sign in again.", 401)
    }

    private fun signOutWith(message: String?) {
        pendingMessage = message
        me = null
        contentBox = null
        tabButtons.clear()
        try {
            auth?.signOut()
        } catch (_: Throwable) {
        }
        try {
            googleClient?.signOut()
        } catch (_: Throwable) {
        }
        showSignIn(message)
    }

    /** Handles 401/403 from any admin call. Other errors return false. */
    private fun handleApiFailure(e: AdminApiException): Boolean {
        if (e.code == "ADMIN_NOT_ALLOWED" || e.status == 403) {
            signOutWith("Not allowed. This app is only for the owner Google account with the admin claim.")
            return true
        }
        if (e.code == "AUTH_REQUIRED" || e.code == "AUTH_INVALID" || e.status == 401) {
            signOutWith("Session expired. Sign in again.")
            return true
        }
        return false
    }

    /* ---------------------------------- screens ------------------------------- */

    private fun showSignIn(message: String?) {
        container.removeAllViews()
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(52), dp(24), dp(28))
        }
        box.addView(TextView(this).apply {
            text = "k24 Admin"
            textSize = 36f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(col(R.color.navy))
        })
        box.addView(TextView(this).apply {
            text = "Owner-only control panel"
            textSize = 14f
            setTextColor(col(R.color.ink_2))
            setPadding(0, dp(4), 0, dp(10))
        })

        val card = cardView()
        val shown = when {
            !message.isNullOrBlank() -> message
            !firebaseReady -> firebaseSetupMessage ?: getString(R.string.signin_setup_missing)
            else -> null
        }
        if (!shown.isNullOrBlank()) {
            card.addView(TextView(this).apply {
                text = shown
                textSize = 13f
                setTextColor(col(R.color.navy))
                setBackgroundResource(R.drawable.bg_soft)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setLineSpacing(0f, 1.15f)
            })
        }
        card.addView(actionButton("Sign in with Google", primary = true).apply {
            isEnabled = firebaseReady && !signingIn
            setOnClickListener { startGoogleSignIn() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        })
        if (signingIn) {
            card.addView(ProgressBar(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = dp(12)
                }
            })
        }
        card.addView(TextView(this).apply {
            text = "Only the owner Gmail with the server admin claim can open this app. Everyone else sees \"Not allowed\" and no data is loaded."
            textSize = 12f
            setTextColor(col(R.color.ink_3))
            setPadding(0, dp(16), 0, 0)
            setLineSpacing(0f, 1.15f)
        })
        box.addView(card)
        scroll.addView(box)
        container.addView(scroll)
    }

    private fun showVerifying() {
        container.removeAllViews()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(120), dp(28), dp(28))
        }
        box.addView(ProgressBar(this))
        box.addView(TextView(this).apply {
            text = "Checking owner access…"
            textSize = 15f
            setTextColor(col(R.color.ink_2))
            setPadding(0, dp(16), 0, 0)
        })
        container.addView(box)
    }

    private fun showAccessError(message: String) {
        container.removeAllViews()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(80), dp(24), dp(24))
        }
        box.addView(TextView(this).apply {
            text = "Cannot check owner access"
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(col(R.color.ink))
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(col(R.color.ink_2))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(20))
            setLineSpacing(0f, 1.15f)
        })
        box.addView(actionButton("Check again", primary = true).apply {
            setOnClickListener {
                val user = auth?.currentUser
                if (user == null) showSignIn(null) else checkAccess(user)
            }
        })
        box.addView(actionButton("Sign out").apply {
            setOnClickListener { signOutWith(null) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        })
        container.addView(box)
    }

    private fun showMain(admin: AdminMe) {
        container.removeAllViews()
        tabButtons.clear()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(col(R.color.bg))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(4))
        }
        header.addView(TextView(this).apply {
            text = "k24 Admin"
            textSize = 22f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(col(R.color.navy))
        })
        header.addView(TextView(this).apply {
            text = admin.email.ifBlank { admin.uid }
            textSize = 11f
            setTextColor(col(R.color.ink_3))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(actionButton("Sign out").apply {
            setOnClickListener { signOutWith(null) }
        })
        root.addView(header)

        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setBackgroundColor(col(R.color.bg))
        }
        val labels = listOf("Users", "Cash-outs", "Settings", "Networks")
        labels.forEachIndexed { index, label ->
            val btn = actionButton(label, primary = false).apply {
                textSize = 12f
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener { selectTab(index) }
            }
            tabRow.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            })
            tabButtons.add(btn)
        }
        root.addView(tabRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        contentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(28))
        }
        scroll.addView(contentBox)
        root.addView(scroll)
        container.addView(root)
        selectTab(TAB_USERS)
    }

    /* ---------------------------------- tabs ---------------------------------- */

    private fun selectTab(tab: Int) {
        if (me == null) return
        currentTab = tab
        for (i in tabButtons.indices) {
            val selected = i == tab
            tabButtons[i].backgroundTintList = ColorStateList.valueOf(col(if (selected) R.color.navy else R.color.navy_soft))
            tabButtons[i].setTextColor(col(if (selected) R.color.white else R.color.navy))
        }
        reloadTab()
    }

    private fun reloadTab() {
        val tab = currentTab
        val box = contentBox ?: return
        if (me == null) return
        box.removeAllViews()
        box.addView(bodyText("Loading…"))
        scope.launch {
            try {
                val token = currentToken(false)
                if (me == null || tab != currentTab) return@launch
                val usersPath = if (userQuery.isBlank()) "/users" else "/users?q=" + Uri.encode(userQuery)
                val data = when (tab) {
                    TAB_USERS -> AdminApi.get(token, usersPath)
                    TAB_PAYOUTS -> AdminApi.get(token, "/payouts?status=requested")
                    TAB_SETTINGS -> AdminApi.get(token, "/settings")
                    TAB_NETWORKS -> AdminApi.get(token, "/settings")
                    else -> JSONObject()
                }
                if (me == null || tab != currentTab) return@launch
                when (tab) {
                    TAB_USERS -> renderUsers(data)
                    TAB_PAYOUTS -> renderPayouts(data)
                    TAB_SETTINGS -> renderSettings(data)
                    TAB_NETWORKS -> renderNetworks(data)
                }
            } catch (e: AdminApiException) {
                if (!handleApiFailure(e) && tab == currentTab && me != null) {
                    renderLoadError(e.message ?: "Could not load.")
                }
            } catch (t: Throwable) {
                if (tab == currentTab && me != null) {
                    renderLoadError("Could not load: " + (t.localizedMessage ?: "unknown error"))
                }
            }
        }
    }

    private fun renderLoadError(message: String) {
        val box = contentBox ?: return
        box.removeAllViews()
        box.addView(bodyText(message))
        box.addView(actionButton("Try again", primary = true).apply {
            setOnClickListener { reloadTab() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        })
    }

    private fun runAction(
        successLabel: String,
        call: suspend (String) -> JSONObject,
        onSuccess: (JSONObject) -> Unit = {}
    ) {
        scope.launch {
            try {
                val token = currentToken(false)
                val result = call(token)
                if (me == null) return@launch
                toast(successLabel)
                onSuccess(result)
            } catch (e: AdminApiException) {
                if (!handleApiFailure(e)) toast(e.message ?: "Action failed.")
            } catch (t: Throwable) {
                toast("Action failed: " + (t.localizedMessage ?: "unknown error"))
            }
        }
    }

    private fun beginTab(title: String): LinearLayout {
        val box = contentBox ?: LinearLayout(this)
        box.removeAllViews()
        box.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(col(R.color.ink))
            setPadding(0, dp(4), 0, dp(4))
        })
        return box
    }

    /* ---------------------------------- users --------------------------------- */

    private fun renderUsers(data: JSONObject) {
        val box = beginTab("Users")
        val users = data.optJSONArray("users") ?: JSONArray()

        // Search by the 12-character Device ID the user sends to the owner.
        val searchInput = EditText(this).apply {
            hint = "Device ID (12 chars), name or email"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(userQuery)
            setTextColor(col(R.color.ink))
            setHintTextColor(col(R.color.ink_3))
            textSize = 14f
            maxLines = 1
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        box.addView(searchInput, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        box.addView(buttonRow(
            actionButton("Search", primary = true).apply {
                setOnClickListener {
                    userQuery = searchInput.text.toString().trim()
                    reloadTab()
                }
            },
            actionButton("Clear").apply {
                setOnClickListener {
                    userQuery = ""
                    reloadTab()
                }
            },
            actionButton("Refresh").apply { setOnClickListener { reloadTab() } }
        ))
        val countLine = if (userQuery.isBlank()) {
            "${users.length()} user(s)"
        } else {
            "${users.length()} result(s) for \"$userQuery\""
        }
        box.addView(hintText(countLine))

        if (users.length() == 0) {
            box.addView(bodyText(
                if (userQuery.isBlank()) "No users yet. They appear after the first sign-in in the user app."
                else "No user matches this Device ID / name / email. Check the code and try again."
            ))
            return
        }
        for (i in 0 until users.length()) {
            val u = users.optJSONObject(i) ?: continue
            val name = u.str("name").ifBlank { "(no name)" }
            val email = u.str("email").ifBlank { "(no email)" }
            val uid = u.str("uid")
            val deviceId = u.str("deviceId")
            val deviceCode = u.str("deviceCode")
            val accountCount = u.optInt("deviceAccountCount", 0)
            val accountLimit = u.optInt("deviceAccountLimit", 1)
            val allowLogout = u.optBoolean("allowLogout", false)
            val points = u.optLong("points", 0L)
            val taka = u.optDouble("taka", 0.0)
            val earningBlocked = u.optBoolean("earningBlocked", false)
            val card = cardView()

            card.addView(titleText(name))
            card.addView(TextView(this).apply {
                text = email
                textSize = 13f
                setTextColor(col(R.color.ink_2))
                setPadding(0, dp(2), 0, 0)
            })
            val codeLine = when {
                deviceCode.length == 12 -> formatDeviceCode(deviceCode)
                deviceId.isNotBlank() -> "(no code yet - user must open the new app once)"
                else -> "not bound"
            }
            val accountsLine = if (deviceId.isBlank()) "—" else "$accountCount/$accountLimit"
            card.addView(bodyText(
                "Device ID: $codeLine\n" +
                    "Accounts on device: $accountsLine\n" +
                    "Allow logout: ${if (allowLogout) "ON" else "OFF"}\n" +
                    "Earning blocked: ${if (earningBlocked) "YES - " + u.str("earningBlockedReason").ifBlank { "device risk" } else "no"}\n" +
                    "Points: ${formatNumber(points)} (৳ ${String.format(Locale.US, "%.2f", taka)})\n" +
                    "UID: $uid\n" +
                    "Last seen: ${shortTime(u.str("lastSeen"))}"
            ))

            val flags = ArrayList<String>()
            val bannedUntil = u.str("bannedUntil")
            if (bannedUntil.isNotBlank()) flags.add("VPN blocked until " + shortTime(bannedUntil))
            val holdUntil = u.str("holdUntil")
            if (holdUntil.isNotBlank()) flags.add("IP hold until " + shortTime(holdUntil))
            if (flags.isNotEmpty()) {
                card.addView(TextView(this).apply {
                    text = flags.joinToString("\n")
                    textSize = 12f
                    setTextColor(col(R.color.bad))
                    setPadding(0, dp(6), 0, 0)
                })
            }

            card.addView(actionButton(if (allowLogout) "Allow logout: ON (tap to turn OFF)" else "Allow logout: OFF (tap to turn ON)").apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(if (allowLogout) "Turn logout OFF?" else "Allow logout?")
                        .setMessage(
                            if (allowLogout) {
                                "$name ($email) will no longer see the logout button. The server will reject logout for this user."
                            } else {
                                "$name ($email) can then log out in the user app and log in again as many times as they want.\n\nDevice ID: $codeLine"
                            }
                        )
                        .setPositiveButton(if (allowLogout) "Turn OFF" else "Allow") { _, _ ->
                            runAction(
                                if (allowLogout) "Logout OFF for this user" else "Logout ON for this user",
                                { token ->
                                    AdminApi.post(
                                        token,
                                        "/users/${Uri.encode(uid)}/allow-logout",
                                        JSONObject().put("allow", !allowLogout)
                                    )
                                },
                                { reloadTab() }
                            )
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            })

            if (deviceId.isNotBlank() || earningBlocked) {
                card.addView(actionButton("Reset lock / earning block").apply {
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Reset device lock")
                            .setMessage(
                                "Reset the device lock and earning block for $name ($email)?\n\n" +
                                    "This user leaves the phone lock, so the phone gets one free account slot (max $accountLimit per phone). " +
                                    "Another account on the same phone keeps its slot. " +
                                    "The user must sign in again in the user app."
                            )
                            .setPositiveButton("Reset") { _, _ ->
                                runAction(
                                    "Device lock and earning block reset",
                                    { token -> AdminApi.post(token, "/users/${Uri.encode(uid)}/reset-device", JSONObject()) },
                                    { reloadTab() }
                                )
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                })
            }
            box.addView(card)
        }
    }

    /** "ABCD1234EFGH" -> "ABCD 1234 EFGH" (same grouping as the user app). */
    private fun formatDeviceCode(code: String): String {
        val clean = code.uppercase().filter { it.isLetterOrDigit() }
        if (clean.length != 12) return code
        return listOf(clean.take(4), clean.substring(4, 8), clean.substring(8, 12)).joinToString(" ")
    }

    /* -------------------------------- payouts -------------------------------- */

    private fun renderPayouts(data: JSONObject) {
        val box = beginTab("Cash-outs")
        val rows = data.optJSONArray("payouts") ?: JSONArray()
        box.addView(buttonRow(
            actionButton("Refresh").apply { setOnClickListener { reloadTab() } },
            hintText("${rows.length()} pending")
        ))
        if (rows.length() == 0) {
            box.addView(bodyText("No pending cash-outs."))
            return
        }
        for (i in 0 until rows.length()) {
            val p = rows.optJSONObject(i) ?: continue
            val id = p.str("id")
            val email = p.str("email").ifBlank { "(no email)" }
            val taka = p.optLong("taka", 0L)
            val bkash = p.str("bkashNumber")
            val card = cardView()
            card.addView(titleText(email))
            card.addView(bodyText("UID: ${p.str("uid")}\nbKash: $bkash\nAmount: ৳ $taka\nRequested: ${shortTime(p.str("requestedAt"))}"))
            card.addView(actionButton("Paid", primary = true).apply {
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Mark as paid")
                        .setMessage("Send ৳ $taka to bKash $bkash FIRST.\n\nOnly press Paid after the money is sent to $email.")
                        .setPositiveButton("Paid") { _, _ ->
                            runAction(
                                "Payout marked paid",
                                { token ->
                                    AdminApi.post(
                                        token,
                                        "/payouts/${Uri.encode(id)}/status",
                                        JSONObject().put("status", "paid")
                                    )
                                },
                                { reloadTab() }
                            )
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            })
            box.addView(card)
        }
    }

    /* -------------------------------- settings ------------------------------- */

    private fun renderSettings(data: JSONObject) {
        val box = beginTab("Settings")
        val settings = data.optJSONObject("settings") ?: JSONObject()
        val sources = data.optJSONObject("sources") ?: JSONObject()
        val admin = me

        box.addView(bodyText("Signed in as: ${admin?.email ?: ""}\nUID: ${admin?.uid ?: ""}\nServer: ${AppConfig.SERVER_BASE_URL}"))

        val card = cardView()
        card.addView(titleText("bKash number"))
        val bkashInput = EditText(this).apply {
            hint = "01XXXXXXXXX"
            inputType = InputType.TYPE_CLASS_PHONE
            setText(settings.str("bkashNumber"))
            setTextColor(col(R.color.ink))
            setHintTextColor(col(R.color.ink_3))
            textSize = 15f
        }
        card.addView(bkashInput)
        card.addView(hintText("Source: ${sourceLabel(sources.str("bkashNumber"))}. A BKASH_NUMBER variable in Railway wins over this value."))
        card.addView(actionButton("Save settings", primary = true).apply {
            setOnClickListener {
                val value = bkashInput.text.toString().trim()
                runAction(
                    "Settings saved",
                    { token -> AdminApi.post(token, "/settings", JSONObject().put("bkashNumber", value)) },
                    { reloadTab() }
                )
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        })
        box.addView(card)

        box.addView(bodyText("Ad networks are on the Networks tab. Values saved here live in Firestore under settings/ads_app. Railway environment variables win for OGAds key, OGAds postback secret and bKash number."))
    }

    /* -------------------------------- networks ------------------------------- */

    private fun renderNetworks(data: JSONObject) {
        val box = beginTab("Ad networks")
        val settings = data.optJSONObject("settings") ?: JSONObject()
        val nets = settings.optJSONArray("networks") ?: JSONArray()

        box.addView(buttonRow(
            actionButton("Add network", primary = true).apply { setOnClickListener { showNetworkDialog(null) } },
            actionButton("Refresh").apply { setOnClickListener { reloadTab() } }
        ))
        box.addView(hintText("The server reads this list. OGAds is entry 1. If an env variable is set for OGAds key/secret, it wins over the saved value."))

        if (nets.length() == 0) {
            box.addView(bodyText("No networks yet."))
            return
        }
        for (i in 0 until nets.length()) {
            val n = nets.optJSONObject(i) ?: continue
            val id = n.str("id")
            val enabled = n.optBoolean("enabled", true)
            val apiKey = n.str("apiKey")
            val secret = n.str("postbackSecret")
            val url = n.str("postbackUrl")
            val card = cardView()

            card.addView(titleText(n.str("name").ifBlank { id } + "  ·  " + (if (enabled) "ENABLED" else "DISABLED")))
            card.addView(hintText("id: $id  ·  postback path: /postback/$id"))
            card.addView(bodyText(
                "API key: ${mask(apiKey)}  (${sourceLabel(n.str("apiKeySource"))})\n" +
                    "Postback secret: ${mask(secret)}  (${sourceLabel(n.str("postbackSecretSource"))})"
            ))
            card.addView(TextView(this).apply {
                text = "Postback URL (paste in this network):\n$url"
                textSize = 11f
                setTextColor(col(R.color.navy))
                setBackgroundResource(R.drawable.bg_soft)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setTextIsSelectable(true)
                setLineSpacing(0f, 1.1f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            })

            val hasKey = apiKey.isNotBlank()
            val hasSecret = secret.isNotBlank()
            card.addView(hintText("API key: ${if (hasKey) "set" else "missing"}  ·  secret: ${if (hasSecret) "set" else "missing"} (min 16 characters)"))

            card.addView(buttonRow(
                actionButton("Copy URL").apply {
                    setOnClickListener {
                        if (url.isBlank()) {
                            toast("No postback URL.")
                        } else {
                            copyToClipboard("postback_url", url)
                            toast("Postback URL copied.")
                        }
                    }
                },
                actionButton("Edit").apply { setOnClickListener { showNetworkDialog(n) } }
            ))
            card.addView(buttonRow(
                actionButton(if (enabled) "Disable" else "Enable").apply {
                    setOnClickListener {
                        runAction(
                            if (enabled) "Network disabled" else "Network enabled",
                            { token ->
                                AdminApi.post(
                                    token,
                                    "/networks/${Uri.encode(id)}",
                                    JSONObject().put("enabled", !enabled)
                                )
                            },
                            { reloadTab() }
                        )
                    }
                },
                actionButton("Delete").apply {
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Delete network")
                            .setMessage("Delete \"${n.str("name").ifBlank { id }}\"?\n\nIts postback URL will stop working. At least one network must stay.")
                            .setPositiveButton("Delete") { _, _ ->
                                runAction(
                                    "Network deleted",
                                    { token -> AdminApi.post(token, "/networks/${Uri.encode(id)}/delete", JSONObject()) },
                                    { reloadTab() }
                                )
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            ))
            box.addView(card)
        }
    }

    private fun showNetworkDialog(existing: JSONObject?) {
        val editing = existing != null
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
        }
        val nameInput = EditText(this).apply {
            hint = "Network name (2-40 characters)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(if (editing) existing?.str("name") ?: "" else "")
            setTextColor(col(R.color.ink))
            setHintTextColor(col(R.color.ink_3))
        }
        val keyInput = EditText(this).apply {
            hint = if (editing) "Leave blank to keep current API key" else "API key (required)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(col(R.color.ink))
            setHintTextColor(col(R.color.ink_3))
        }
        val secretInput = EditText(this).apply {
            hint = if (editing) "Leave blank to keep current secret" else "Postback secret (at least 16 characters)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(col(R.color.ink))
            setHintTextColor(col(R.color.ink_3))
        }
        val enabledBox = CheckBox(this).apply {
            text = "Enabled"
            isChecked = if (editing) existing?.optBoolean("enabled", true) ?: true else true
            setTextColor(col(R.color.ink))
        }
        form.addView(fieldLabel("Network name"))
        form.addView(nameInput)
        form.addView(fieldLabel("API key"))
        form.addView(keyInput)
        form.addView(fieldLabel("Postback secret"))
        form.addView(secretInput)
        form.addView(enabledBox)
        if (editing) {
            form.addView(hintText("The API key and postback secret are stored only on the server. They are not shown again here."))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (editing) "Edit network" else "Add network")
            .setView(form)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = nameInput.text.toString().trim()
                val key = keyInput.text.toString().trim()
                val secret = secretInput.text.toString().trim()
                if (name.length < 2) {
                    toast("Network name must be 2 to 40 characters.")
                    return@setOnClickListener
                }
                if (!editing && key.length < 4) {
                    toast("API key is required.")
                    return@setOnClickListener
                }
                if (key.isNotBlank() && key.length < 4) {
                    toast("API key must be at least 4 characters.")
                    return@setOnClickListener
                }
                if (!editing && secret.length < 16) {
                    toast("Postback secret must be at least 16 characters.")
                    return@setOnClickListener
                }
                if (secret.isNotBlank() && secret.length < 16) {
                    toast("Postback secret must be at least 16 characters.")
                    return@setOnClickListener
                }
                val body = JSONObject()
                    .put("name", name)
                    .put("enabled", enabledBox.isChecked)
                if (key.isNotBlank()) body.put("apiKey", key)
                if (secret.isNotBlank()) body.put("postbackSecret", secret)
                val path = if (editing) {
                    "/networks/" + Uri.encode(existing!!.str("id"))
                } else {
                    "/networks"
                }
                runAction(
                    if (editing) "Network updated" else "Network added",
                    { token -> AdminApi.post(token, path, body) },
                    {
                        dialog.dismiss()
                        reloadTab()
                    }
                )
            }
        }
        dialog.show()
    }

    /* --------------------------------- helpers -------------------------------- */

    private fun actionButton(label: String, primary: Boolean = false): MaterialButton {
        return MaterialButton(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            setTextColor(col(if (primary) R.color.white else R.color.navy))
            backgroundTintList = ColorStateList.valueOf(col(if (primary) R.color.navy else R.color.navy_soft))
            cornerRadius = dp(20)
            minHeight = 0
            minWidth = 0
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
    }

    private fun cardView(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
    }

    private fun buttonRow(vararg views: View): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
            for (v in views) {
                addView(v, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) })
            }
        }
    }

    private fun titleText(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(col(R.color.ink))
        }
    }

    private fun bodyText(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(col(R.color.ink_2))
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(6), 0, 0)
        }
    }

    private fun hintText(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 11f
            setTextColor(col(R.color.ink_3))
            setLineSpacing(0f, 1.12f)
            setPadding(0, dp(5), 0, 0)
        }
    }

    private fun fieldLabel(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 12f
            setTextColor(col(R.color.ink_2))
            setPadding(0, dp(10), 0, dp(2))
        }
    }

    private fun sourceLabel(value: String): String {
        return when (value) {
            "env" -> "Railway env wins"
            "firestore" -> "saved on server"
            "default" -> "default"
            else -> "not set"
        }
    }

    private fun mask(value: String): String {
        if (value.isBlank()) return "(not set)"
        if (value.length <= 8) return "••••"
        return value.take(4) + "…" + value.takeLast(2)
    }

    private fun shortTime(value: String): String {
        if (value.isBlank()) return "—"
        return value.replace("T", " ").take(16)
    }

    private fun formatNumber(value: Long): String = String.format(Locale.US, "%,d", value)

    private fun copyToClipboard(label: String, value: String) {
        try {
            val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText(label, value))
        } catch (_: Throwable) {
            toast("Copy failed. Select the URL and copy it by hand.")
        }
    }

    private fun col(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAB_USERS = 0
        private const val TAB_PAYOUTS = 1
        private const val TAB_SETTINGS = 2
        private const val TAB_NETWORKS = 3
    }
}
