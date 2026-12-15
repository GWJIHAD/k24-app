package com.k24.rewards

/**
 * The only file with app configuration. Nothing here is a server secret.
 *
 * The project values (project id, auth domain, storage bucket, sender id) are
 * already filled for the existing Firebase project "k24-consol".
 *
 * You must replace the three PASTE_ values after you add the Android app in
 * the Firebase console and download google-services.json. See README.md.
 */
object AppConfig {

    const val SERVER_BASE_URL = "https://cloud-console-server-production.up.railway.app"

    // Firebase project: k24-consol (already filled).
    const val FIREBASE_PROJECT_ID = "k24-consol"
    const val FIREBASE_AUTH_DOMAIN = "k24-consol.firebaseapp.com"
    const val FIREBASE_STORAGE_BUCKET = "k24-consol.firebasestorage.app"
    const val FIREBASE_GCM_SENDER_ID = "417249442161"

    // PASTE THESE THREE. The app shows a Bangla setup message until all three are real.
    // 1. FIREBASE_API_KEY      = current_key.api_key[0].current_key in google-services.json
    // 2. FIREBASE_APP_ID       = client[0].client_info.mobilesdk_app_id in google-services.json
    // 3. GOOGLE_WEB_CLIENT_ID  = oauth_client with client_type 3, its client_id
    const val FIREBASE_API_KEY = "PASTE_ANDROID_API_KEY"
    const val FIREBASE_APP_ID = "PASTE_ANDROID_APP_ID"
    const val GOOGLE_WEB_CLIENT_ID = "PASTE_WEB_CLIENT_ID.apps.googleusercontent.com"

    /** True only when the three pasted values are filled with real values. */
    val isFirebaseConfigured: Boolean
        get() = listOf(FIREBASE_API_KEY, FIREBASE_APP_ID, GOOGLE_WEB_CLIENT_ID).none { value ->
            value.isBlank() || value.startsWith("PASTE_")
        }
}
