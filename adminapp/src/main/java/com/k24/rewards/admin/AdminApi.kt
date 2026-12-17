package com.k24.rewards.admin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class AdminApiException(
    val code: String,
    message: String,
    val status: Int
) : Exception(message)

data class AdminMe(val uid: String, val email: String)

fun JSONObject.str(key: String): String {
    val value = opt(key)
    return if (value == null || value === JSONObject.NULL) "" else value.toString()
}

/**
 * Admin server client. It sends ONLY `Authorization: Bearer <Firebase ID token>`.
 * There is no console secret, API key, postback secret or service account in
 * this app. The server checks uid == owner uid AND custom claim admin == true.
 */
object AdminApi {

    private val baseUrl: String = AppConfig.SERVER_BASE_URL.trimEnd('/')

    suspend fun me(token: String): AdminMe {
        val json = get(token, "/me")
        return AdminMe(json.str("uid"), json.str("email"))
    }

    // All calls block on HTTP sockets, so they always run on the IO dispatcher.
    // Calling them on the main thread throws NetworkOnMainThreadException.
    suspend fun get(token: String, path: String): JSONObject = withContext(Dispatchers.IO) {
        request("GET", "/admin/ads" + path, token, null)
    }

    suspend fun post(token: String, path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        request("POST", "/admin/ads" + path, token, body)
    }

    private fun request(method: String, path: String, token: String, body: JSONObject?): JSONObject {
        val connection = try {
            URL(baseUrl + path).openConnection() as HttpURLConnection
        } catch (t: Throwable) {
            throw AdminApiException("NETWORK", "Server address is not valid.", 0)
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15000
            connection.readTimeout = 25000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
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
                    .ifBlank { "Server error (HTTP $status)." }
                throw AdminApiException(code, message, status)
            }
            if (text.isBlank()) {
                throw AdminApiException("BAD_RESPONSE", "The server sent an empty answer.", status)
            }
            return json
        } catch (e: AdminApiException) {
            throw e
        } catch (t: Throwable) {
            throw AdminApiException("NETWORK", "Cannot reach the server. Check the internet and try again.", 0)
        } finally {
            connection.disconnect()
        }
    }
}
