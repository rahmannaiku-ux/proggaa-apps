package com.prooggaa.nativeapp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val status: Int, val code: String, message: String) : Exception(message)

/** The website's /api/app/v1. */
class Api(private val session: Session) {
    suspend fun login(phone: String, password: String, takeover: Boolean, restore: Boolean) {
        val body = JSONObject()
            .put("phone", phone)
            .put("password", password)
            .put("deviceId", session.deviceId)
            .put("confirmTakeover", takeover)
            .put("confirmRestore", restore)
        session.token = call("auth/login", body).getString("token")
    }

    suspend fun logout() {
        runCatching { call("auth/logout", JSONObject()) }
        session.token = null
    }

    suspend fun home(): JSONObject = call("home")

    suspend fun courses(): JSONObject = call("courses")

    suspend fun course(id: String): JSONObject = call("courses/$id")

    suspend fun screen(path: String): JSONObject = call("screen/$path")

    suspend fun action(name: String, args: JSONArray): JSONObject = call("action/$name", JSONObject().put("args", args))

    private suspend fun call(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL("${BuildConfig.API_BASE}/api/app/v1/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = false
            session.token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status != 200 || json == null) {
                throw ApiException(
                    status,
                    json?.optString("error").orEmpty(),
                    json?.optString("message")?.takeIf { it.isNotEmpty() } ?: "Something went wrong ($status).",
                )
            }
            json
        } catch (e: IOException) {
            throw ApiException(0, "offline", "Can't reach Proggaa. Check your connection.")
        } finally {
            connection.disconnect()
        }
    }
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
