package com.k24.rewards

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** An error from the server, or a network error with httpStatus = 0. */
class ApiException(
    val code: String,
    message: String,
    val httpStatus: Int,
    val retryAt: String? = null
) : Exception(message)

data class UserInfo(
    val uid: String,
    val name: String,
    val email: String,
    val points: Long,
    val totalPaidTaka: Double,
    val deviceId: String,
    val deviceCode: String,
    val allowLogout: Boolean,
    val holdUntil: String?,
    val bannedUntil: String?,
    val earningBlocked: Boolean,
    val earningBlockedMessage: String
)

data class IntegrityNonce(
    val nonce: String,
    val cloudProjectNumber: Long
)

/** The Gmail already bound to this phone (server-side device lock). */
data class DeviceWho(
    val bound: Boolean,
    val email: String,
    val deviceCode: String
)

data class SessionInfo(
    val state: String,
    val remainingSeconds: Long,
    val sessionStartAt: String?,
    val breakUntil: String?,
    val serverNowMs: Long
)

data class PayoutInfo(
    val id: String,
    val taka: Long,
    val status: String,
    val requestedAt: String?
)

data class Offer(
    val id: String,
    val title: String,
    val description: String,
    val network: String,
    val url: String,
    val estPoints: Long,
    val steps: List<String> = emptyList()
)

data class RedeemCodeInfo(
    val code: String,
    val points: Long,
    val taka: Long,
    val status: String,
    val source: String,
    val createdAt: String,
    val expiresAt: String,
    val shareUrl: String
)

data class RewardedStart(
    val sessionId: String,
    val token: String,
    val durationSec: Int,
    val points: Long,
    val pageUrl: String,
    val note: String
)

data class RewardedStatus(
    val status: String,
    val points: Long,
    val userPoints: Long,
    val taka: Long,
    val redeemCode: String
)

data class LockerStart(
    val sessionId: String,
    val token: String,
    val link: String,
    val pageUrl: String,
    val expiresInSec: Long,
    val rewardPoints: Long,
    val rewardSeconds: Int,
    val note: String
)

data class LockerStatus(
    val status: String,
    val link: String,
    val redeemCode: String,
    val userPoints: Long
)

data class RedeemClaimResult(
    val points: Long,
    val taka: Long,
    val userPoints: Long,
    val message: String
)

data class BindResult(val user: UserInfo, val session: SessionInfo)

data class HeartbeatResult(
    val user: UserInfo,
    val session: SessionInfo,
    val payouts: List<PayoutInfo>,
    val newCodes: List<RedeemCodeInfo> = emptyList()
)

data class OffersResult(
    val offers: List<Offer>,
    val session: SessionInfo,
    val notice: String
)

data class CashoutResult(
    val taka: Long,
    val points: Long,
    val message: String
)

object ApiClient {

    private val baseUrl: String = AppConfig.SERVER_BASE_URL.trimEnd('/')

    suspend fun integrityNonce(idToken: String): IntegrityNonce = withContext(Dispatchers.IO) {
        val json = request("POST", "/api/integrity/nonce", idToken, null, null, JSONObject(), null)
        val nonce = json.str("nonce")
        if (nonce.isBlank()) {
            throw ApiException("BAD_RESPONSE", "সার্ভার থেকে ডিভাইস যাচাইয়ের তথ্য পাওয়া যায়নি।", 500)
        }
        val projectNumber = json.optLong("cloudProjectNumber", AppConfig.CLOUD_PROJECT_NUMBER)
        IntegrityNonce(nonce, if (projectNumber > 0L) projectNumber else AppConfig.CLOUD_PROJECT_NUMBER)
    }

    /** Called before Google sign-in. No auth token is sent. */
    suspend fun deviceWho(androidId: String, fingerprint: DeviceFingerprint): DeviceWho = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("androidId", androidId)
            .put(
                "fingerprint",
                JSONObject()
                    .put("model", fingerprint.model)
                    .put("screen", fingerprint.screen)
                    .put("timezone", fingerprint.timezone)
                    .put("locale", fingerprint.locale)
            )
        val json = request("POST", "/api/device/who", null, null, null, body, null)
        DeviceWho(
            bound = json.optBoolean("bound", false),
            email = json.str("email"),
            deviceCode = json.str("deviceCode")
        )
    }

    suspend fun bind(
        idToken: String,
        name: String,
        androidId: String,
        fingerprint: DeviceFingerprint,
        cloneDetected: Boolean,
        integrityToken: String?,
        deviceRisk: DeviceRisk
    ): BindResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("androidId", androidId)
            .put("name", name)
            .put("clone", cloneDetected)
            .put(
                "fingerprint",
                JSONObject()
                    .put("model", fingerprint.model)
                    .put("screen", fingerprint.screen)
                    .put("timezone", fingerprint.timezone)
                    .put("locale", fingerprint.locale)
            )
            .put(
                "deviceRisk",
                JSONObject()
                    .put("rooted", deviceRisk.rooted)
                    .put("emulator", deviceRisk.emulator)
            )
        if (!integrityToken.isNullOrBlank()) body.put("integrityToken", integrityToken)
        val json = request("POST", "/api/device/bind", idToken, null, null, body, null)
        val user = parseUser(json.optJSONObject("user"))
        val session = parseSession(json.optJSONObject("session"))
        if (user.deviceId.isBlank()) {
            throw ApiException("BAD_RESPONSE", "সার্ভার থেকে সঠিক উত্তর পাওয়া যায়নি।", 500)
        }
        BindResult(user, session)
    }

    suspend fun heartbeat(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        includePayouts: Boolean
    ): HeartbeatResult = withContext(Dispatchers.IO) {
        val path = if (includePayouts) "/api/session/heartbeat?payouts=1" else "/api/session/heartbeat"
        val json = request("POST", path, idToken, deviceId, fingerprintHash, JSONObject(), null)
        HeartbeatResult(
            user = parseUser(json.optJSONObject("user")),
            session = parseSession(json.optJSONObject("session")),
            payouts = parsePayouts(json.optJSONArray("payouts")),
            newCodes = parseRedeemCodes(json.optJSONArray("codes"))
        )
    }

    suspend fun offers(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        userAgent: String
    ): OffersResult = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/offers", idToken, deviceId, fingerprintHash, null, userAgent)
        OffersResult(
            offers = parseOffers(json.optJSONArray("offers")),
            session = parseSession(json.optJSONObject("session")),
            notice = json.str("notice")
        )
    }

    suspend fun cashout(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        bkashNumber: String,
        integrityToken: String?
    ): CashoutResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("bkashNumber", bkashNumber)
        if (!integrityToken.isNullOrBlank()) body.put("integrityToken", integrityToken)
        val json = request("POST", "/api/cashout", idToken, deviceId, fingerprintHash, body, null)
        val payout = json.optJSONObject("payout")
        CashoutResult(
            taka = payout?.optLong("taka", 0L) ?: 0L,
            points = json.optLong("points", 0L),
            message = json.str("message")
        )
    }

    /** Server-side logout gate. The server answers 403 LOGOUT_NOT_ALLOWED when allowLogout is off. */
    suspend fun logout(idToken: String): String = withContext(Dispatchers.IO) {
        val json = request("POST", "/api/logout", idToken, null, null, JSONObject(), null)
        json.str("message")
    }

    /* --------------------- rewarded video / link locker ---------------------- */

    suspend fun rewardedStart(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        lockerSessionId: String?
    ): RewardedStart = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (!lockerSessionId.isNullOrBlank()) body.put("lockerSessionId", lockerSessionId)
        val json = request("POST", "/api/rewarded/start", idToken, deviceId, fingerprintHash, body, null)
        RewardedStart(
            sessionId = json.str("sessionId"),
            token = json.str("token"),
            durationSec = json.optInt("durationSec", 15),
            points = json.optLong("points", 0L),
            pageUrl = json.str("pageUrl"),
            note = json.str("note")
        )
    }

    suspend fun rewardedStatus(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        sessionId: String
    ): RewardedStatus = withContext(Dispatchers.IO) {
        val path = "/api/rewarded/status?sid=" + android.net.Uri.encode(sessionId)
        val json = request("GET", path, idToken, deviceId, fingerprintHash, null, null)
        RewardedStatus(
            status = json.str("status"),
            points = json.optLong("points", 0L),
            userPoints = json.optLong("userPoints", 0L),
            taka = json.optLong("taka", 0L),
            redeemCode = json.str("redeemCode")
        )
    }

    suspend fun lockerStart(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        link: String
    ): LockerStart = withContext(Dispatchers.IO) {
        val body = JSONObject().put("link", link)
        val json = request("POST", "/api/locker/start", idToken, deviceId, fingerprintHash, body, null)
        LockerStart(
            sessionId = json.str("sessionId"),
            token = json.str("token"),
            link = json.str("link"),
            pageUrl = json.str("pageUrl"),
            expiresInSec = json.optLong("expiresInSec", 1800L),
            rewardPoints = json.optLong("rewardPoints", 0L),
            rewardSeconds = json.optInt("rewardSeconds", 15),
            note = json.str("message")
        )
    }

    suspend fun lockerStatus(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        sessionId: String,
        token: String
    ): LockerStatus = withContext(Dispatchers.IO) {
        val path = "/api/locker/status?sid=" + android.net.Uri.encode(sessionId) +
            "&token=" + android.net.Uri.encode(token)
        val json = request("GET", path, idToken, deviceId, fingerprintHash, null, null)
        LockerStatus(
            status = json.str("status"),
            link = json.str("link"),
            redeemCode = json.str("redeemCode"),
            userPoints = json.optLong("userPoints", 0L)
        )
    }

    /* ------------------------------ redeem codes ----------------------------- */

    suspend fun redeemMy(
        idToken: String,
        deviceId: String,
        fingerprintHash: String
    ): List<RedeemCodeInfo> = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/redeem/my", idToken, deviceId, fingerprintHash, null, null)
        parseRedeemCodes(json.optJSONArray("codes"))
    }

    suspend fun redeemClaim(
        idToken: String,
        deviceId: String,
        fingerprintHash: String,
        code: String
    ): RedeemClaimResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("code", code)
        val json = request("POST", "/api/redeem/claim", idToken, deviceId, fingerprintHash, body, null)
        RedeemClaimResult(
            points = json.optLong("points", 0L),
            taka = json.optLong("taka", 0L),
            userPoints = json.optLong("userPoints", 0L),
            message = json.str("message")
        )
    }

    /* ------------------------------ HTTP and JSON ----------------------------- */

    private fun request(
        method: String,
        path: String,
        idToken: String?,
        deviceId: String?,
        fingerprintHash: String?,
        body: JSONObject?,
        userAgent: String?
    ): JSONObject {
        val connection = try {
            URL(baseUrl + path).openConnection() as HttpURLConnection
        } catch (t: Throwable) {
            throw ApiException("NETWORK", "সার্ভারের ঠিকানা সঠিক নয়।", 0)
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15000
            connection.readTimeout = 25000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            if (!idToken.isNullOrBlank()) connection.setRequestProperty("Authorization", "Bearer $idToken")
            if (!deviceId.isNullOrBlank()) connection.setRequestProperty("X-Device-Id", deviceId)
            if (!fingerprintHash.isNullOrBlank()) {
                connection.setRequestProperty("X-Device-Fingerprint", fingerprintHash)
            }
            if (!userAgent.isNullOrBlank()) connection.setRequestProperty("User-Agent", userAgent)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = try {
                if (text.isBlank()) JSONObject() else JSONObject(text)
            } catch (t: Throwable) {
                JSONObject()
            }

            if (status !in 200..299) {
                val code = json.str("code").ifBlank { "HTTP_$status" }
                val message = json.str("error").ifBlank { json.str("message") }
                    .ifBlank { "সার্ভারে সমস্যা হয়েছে (HTTP $status)।" }
                throw ApiException(code, message, status, json.str("retryAt").ifBlank { null })
            }
            if (text.isBlank()) {
                throw ApiException("BAD_RESPONSE", "সার্ভার থেকে সঠিক উত্তর পাওয়া যায়নি।", status)
            }
            return json
        } catch (e: ApiException) {
            throw e
        } catch (t: Throwable) {
            throw ApiException("NETWORK", "ইন্টারনেট বা সার্ভারের সাথে যোগাযোগ করা যাচ্ছে না।", 0)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseUser(json: JSONObject?): UserInfo {
        if (json == null) {
            return UserInfo(
                uid = "", name = "", email = "", points = 0L, totalPaidTaka = 0.0,
                deviceId = "", deviceCode = "", allowLogout = false,
                holdUntil = null, bannedUntil = null, earningBlocked = false, earningBlockedMessage = ""
            )
        }
        return UserInfo(
            uid = json.str("uid"),
            name = json.str("name"),
            email = json.str("email"),
            points = json.optLong("points", 0L),
            totalPaidTaka = json.optDouble("totalPaidTaka", 0.0),
            deviceId = json.str("deviceId"),
            deviceCode = json.str("deviceCode"),
            allowLogout = json.optBoolean("allowLogout", false),
            holdUntil = json.str("holdUntil").ifBlank { null },
            bannedUntil = json.str("bannedUntil").ifBlank { null },
            earningBlocked = json.optBoolean("earningBlocked", false),
            earningBlockedMessage = json.str("earningBlockedMessage")
        )
    }

    private fun parseSession(json: JSONObject?): SessionInfo {
        if (json == null) return SessionInfo("", 0L, null, null, 0L)
        return SessionInfo(
            state = json.str("state"),
            remainingSeconds = json.optLong("remainingSeconds", 0L),
            sessionStartAt = json.str("sessionStartAt").ifBlank { null },
            breakUntil = json.str("breakUntil").ifBlank { null },
            serverNowMs = json.optLong("serverNowMs", 0L)
        )
    }

    private fun parsePayouts(array: JSONArray?): List<PayoutInfo> {
        if (array == null) return emptyList()
        val list = ArrayList<PayoutInfo>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            list.add(
                PayoutInfo(
                    id = item.str("id"),
                    taka = item.optLong("taka", 0L),
                    status = item.str("status"),
                    requestedAt = item.str("requestedAt").ifBlank { null }
                )
            )
        }
        return list
    }

    private fun parseOffers(array: JSONArray?): List<Offer> {
        if (array == null) return emptyList()
        val list = ArrayList<Offer>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val url = item.str("url")
            // Only https links. They open in the app's own locked-down browser.
            if (!url.startsWith("https://", ignoreCase = true)) continue
            val steps = ArrayList<String>()
            val stepsArray = item.optJSONArray("steps")
            if (stepsArray != null) {
                for (j in 0 until stepsArray.length()) {
                    val s = stepsArray.optString(j, "").trim()
                    if (s.isNotEmpty()) steps.add(s)
                }
            }
            list.add(
                Offer(
                    id = item.str("id"),
                    title = item.str("title").ifBlank { "অফার" },
                    description = item.str("description"),
                    network = item.str("network"),
                    url = url,
                    estPoints = item.optLong("estPoints", 0L),
                    steps = steps
                )
            )
        }
        return list
    }

    private fun parseRedeemCodes(array: JSONArray?): List<RedeemCodeInfo> {
        if (array == null) return emptyList()
        val list = ArrayList<RedeemCodeInfo>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            list.add(
                RedeemCodeInfo(
                    code = item.str("code"),
                    points = item.optLong("points", 0L),
                    taka = item.optLong("taka", 0L),
                    status = item.str("status"),
                    source = item.str("source"),
                    createdAt = item.str("createdAt"),
                    expiresAt = item.str("expiresAt"),
                    shareUrl = item.str("shareUrl")
                )
            )
        }
        return list
    }

    private fun JSONObject.str(key: String): String {
        val value = opt(key)
        return if (value == null || value === JSONObject.NULL) "" else value.toString()
    }
}
