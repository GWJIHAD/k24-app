package com.k24.rewards

import android.app.Activity
import android.util.Base64
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Standard Play Integrity request (StandardIntegrityManager, play:integrity 1.6.0).
 *
 * 1. The server issues a one-time nonce for this signed-in user.
 * 2. requestHash = base64url(SHA-256(nonce)) without padding.
 * 3. Google Play returns a signed token containing that requestHash.
 * 4. The server decodes the token with the Play Integrity API, checks the
 *    requestHash/package/time and consumes the nonce. Tokens cannot be reused.
 *
 * Returns null when a token cannot be obtained (for example Google Play
 * Services is missing). The server then decides: when Play Integrity is
 * enforced it answers 403 INTEGRITY_REQUIRED with a Bangla message.
 */
object IntegrityHelper {

    suspend fun fetchToken(activity: Activity, idToken: String): String? {
        return try {
            val nonce = ApiClient.integrityNonce(idToken)
            val rawNonce = nonce.nonce
            if (rawNonce.isBlank()) return null
            val requestHash = base64UrlSha256(rawNonce)

            val manager = IntegrityManagerFactory.createStandard(activity.applicationContext)
            val prepareRequest = StandardIntegrityManager.PrepareIntegrityTokenRequest.builder()
                .setCloudProjectNumber(nonce.cloudProjectNumber)
                .build()
            val provider = withContext(Dispatchers.IO) {
                manager.prepareIntegrityToken(prepareRequest).await()
            }
            val tokenRequest = StandardIntegrityManager.StandardIntegrityTokenRequest.builder()
                .setRequestHash(requestHash)
                .build()
            val response = withContext(Dispatchers.IO) { provider.request(tokenRequest).await() }
            response.token().ifBlank { null }
        } catch (t: Throwable) {
            null
        }
    }

    private fun base64UrlSha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
