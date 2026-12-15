package com.k24.rewards.admin

import android.content.Context

/**
 * Public admin-app configuration. NOTHING here is a server secret: the admin
 * app never stores the console secret, a network key, a postback secret or a
 * service account. It talks to the server with the owner's Firebase ID token
 * only, and the server decides whether that token is the owner admin.
 *
 * Preferred setup: add the Android app for package `com.k24.rewards.admin` in
 * Firebase (project k24-consol) and paste google-services.json into
 * `adminapp/google-services.json`. The Google Services Gradle plugin then
 * supplies the Firebase config and web client ID at build time.
 *
 * Manual fallback (only when there is no google-services.json): replace the
 * three PASTE_ values below. See README.md.
 */
object AppConfig {

    const val SERVER_BASE_URL = "https://cloud-console-server-production.up.railway.app"

    // Firebase project: k24-consol (already filled). Not secret.
    const val FIREBASE_PROJECT_ID = "k24-consol"
    const val FIREBASE_AUTH_DOMAIN = "k24-consol.firebaseapp.com"
    const val FIREBASE_STORAGE_BUCKET = "k24-consol.firebasestorage.app"
    const val FIREBASE_GCM_SENDER_ID = "417249442161"

    // Manual fallback values. Used only when google-services.json is absent.
    const val FIREBASE_API_KEY = "PASTE_ANDROID_API_KEY"
    const val FIREBASE_APP_ID = "PASTE_ANDROID_APP_ID"
    const val GOOGLE_WEB_CLIENT_ID = "PASTE_WEB_CLIENT_ID.apps.googleusercontent.com"

    val isFirebaseConfigured: Boolean
        get() = listOf(FIREBASE_API_KEY, FIREBASE_APP_ID, GOOGLE_WEB_CLIENT_ID).none { value ->
            value.isBlank() || value.startsWith("PASTE_")
        }

    fun hasGoogleServices(context: Context): Boolean {
        return resourceString(context, "google_app_id").isNotBlank()
    }

    fun resourceString(context: Context, name: String): String {
        return try {
            val id = context.resources.getIdentifier(name, "string", context.packageName)
            if (id == 0) "" else context.getString(id).trim()
        } catch (t: Throwable) {
            ""
        }
    }
}
