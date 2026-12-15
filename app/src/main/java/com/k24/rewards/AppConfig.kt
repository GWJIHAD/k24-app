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

    // Manual fallback values. Used only when google-services.json is absent.
    // PASTE THESE THREE:
    // 1. FIREBASE_API_KEY      = current_key.api_key[0].current_key in google-services.json
    // 2. FIREBASE_APP_ID       = client[0].client_info.mobilesdk_app_id in google-services.json
    // 3. GOOGLE_WEB_CLIENT_ID  = oauth_client with client_type 3, its client_id
    const val FIREBASE_API_KEY = "PASTE_ANDROID_API_KEY"
    const val FIREBASE_APP_ID = "PASTE_ANDROID_APP_ID"
    const val GOOGLE_WEB_CLIENT_ID = "PASTE_WEB_CLIENT_ID.apps.googleusercontent.com"

    /** True only when the three manual fallback values are filled. */
    val isFirebaseConfigured: Boolean
        get() = listOf(FIREBASE_API_KEY, FIREBASE_APP_ID, GOOGLE_WEB_CLIENT_ID).none { value ->
            value.isBlank() || value.startsWith("PASTE_")
        }

    /** True when the Google Services plugin generated the Firebase resources. */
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
