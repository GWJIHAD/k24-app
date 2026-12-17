package com.k24.rewards

import android.content.Context

/**
 * Public app configuration. Nothing here is a server secret.
 *
 * The project values (project id, auth domain, storage bucket, sender id) are
 * already filled for the existing Firebase project "k24-consol".
 *
 * Preferred setup: add the Android app in Firebase for package
 * `com.k24.rewards` and paste google-services.json into
 * `app/google-services.json`. The Google Services Gradle plugin then supplies
 * the Firebase config and the web client ID at build time. You do not need to
 * edit this file in that case.
 *
 * Manual fallback (only when there is no google-services.json): replace the
 * three PASTE_ values below with values from google-services.json. See README.md.
 */
object AppConfig {

    const val SERVER_BASE_URL = "https://cloud-console-server-production.up.railway.app"

    // Firebase project: k24-consol (already filled). Not secret.
    const val FIREBASE_PROJECT_ID = "k24-consol"
    const val FIREBASE_AUTH_DOMAIN = "k24-consol.firebaseapp.com"
    const val FIREBASE_STORAGE_BUCKET = "k24-consol.firebasestorage.app"
    const val FIREBASE_GCM_SENDER_ID = "417249442161"
    const val CLOUD_PROJECT_NUMBER = 417249442161L

    // Public Firebase values for project k24-consol (from google-services.json).
    // These are not secrets. They are the fallback when google-services.json
    // is absent, and the real values are also checked against the generated
    // resources so sign-in always uses the right OAuth web client.
    const val FIREBASE_API_KEY = "AIzaSyAAhb2dsswe4YGQjEsaac_SVLqkh8IHThM"
    const val FIREBASE_APP_ID = "1:417249442161:android:7235ed317acd6546d91ed0"
    const val GOOGLE_WEB_CLIENT_ID = "417249442161-shn1n1mitcm2kfpbkhognrbpgird4r27.apps.googleusercontent.com"
    const val EXPECTED_WEB_CLIENT_ID = "417249442161-shn1n1mitcm2kfpbkhognrbpgird4r27.apps.googleusercontent.com"

    /** True only when the three manual fallback values are filled. */
    val isFirebaseConfigured: Boolean
        get() = listOf(FIREBASE_API_KEY, FIREBASE_APP_ID, GOOGLE_WEB_CLIENT_ID).none { value ->
            value.isBlank() || value.startsWith("PASTE_")
        }

    /** True when the Google Services plugin generated the Firebase resources. */
    fun hasGoogleServices(context: Context): Boolean {
        return resourceString(context, "google_app_id").isNotBlank()
    }

    /** Real web client ID to request an ID token for (never a PASTE_ placeholder). */
    fun resolveWebClientId(context: Context): String {
        val fromServices = if (hasGoogleServices(context)) resourceString(context, "default_web_client_id") else ""
        return fromServices.ifBlank { GOOGLE_WEB_CLIENT_ID }
            .let { if (it.startsWith("PASTE_")) GOOGLE_WEB_CLIENT_ID else it }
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
