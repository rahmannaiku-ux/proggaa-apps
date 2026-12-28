package com.prooggaa.app.ui

import com.prooggaa.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val status: Int, val code: String, message: String) : Exception(message)

/** The website's /api/app/v1. */
class Api(private val session: Session) {
    /** Signs in; true when this is a mentor, who uses the website inside the app. */
    suspend fun login(phone: String, password: String, takeover: Boolean, restore: Boolean): Boolean {
        val body = JSONObject()
            .put("phone", phone)
            .put("password", password)
            .put("deviceId", session.deviceId)
            .put("confirmTakeover", takeover)
            .put("confirmRestore", restore)
        val reply = post("auth/login", body)
        session.token = reply.getString("token")
        session.fromWeb = false
        return reply.optBoolean("staff")
    }

    /** `register-code`, `reset-code` or `reset`. */
    suspend fun auth(step: String, body: JSONObject) {
        post("auth/$step", body)
    }

    suspend fun register(phone: String, otp: String, password: String) {
        val body = JSONObject().put("phone", phone).put("otp", otp).put("password", password).put("deviceId", session.deviceId)
        session.token = post("auth/register", body).getString("token")
        session.fromWeb = false
    }

    suspend fun logout() {
        runCatching { post("auth/logout", JSONObject()) }
        session.token = null
        session.fromWeb = false
    }

    suspend fun home(): JSONObject = call("home")

    suspend fun courses(): JSONObject = call("courses")

    suspend fun course(id: String): JSONObject = call("courses/$id")

    suspend fun screen(path: String): JSONObject = call("screen/$path")

    suspend fun action(name: String, args: JSONArray): JSONObject = post("action/$name", JSONObject().put("args", args))

    /** Uploads one file the way the website does; returns its address. */
    suspend fun upload(context: String, name: String, mime: String, bytes: ByteArray): String {
        val boundary = "proggaa-${System.nanoTime()}"
        val safe = name.replace(Regex("[\"\\r\\n]"), "_")
        val reply = call("upload", "multipart/form-data; boundary=$boundary", timeout = 120_000) { out ->
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"context\"\r\n\r\n$context\r\n".toByteArray())
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$safe\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
            out.write(bytes)
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        return reply.getString("url")
    }

    /** A file's full address, and the header that lets this person see it (our own site only). */
    fun file(url: String): Pair<String, Map<String, String>> {
        val full = if (url.startsWith("/") && !url.startsWith("//")) BuildConfig.API_BASE + url else url
        val token = session.token
        val ours = full.startsWith("${BuildConfig.API_BASE}/")
        return full to if (ours && token != null) mapOf("Authorization" to "Bearer $token") else emptyMap()
    }

    suspend fun bytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        val (full, headers) = file(url)
        if (!full.startsWith("https://")) return@withContext null
        runCatching {
            val connection = URL(full).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
                if (connection.responseCode == 200) connection.inputStream.use { it.readBytes() } else null
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private suspend fun post(path: String, body: JSONObject): JSONObject =
        call(path, "application/json") { it.write(body.toString().toByteArray()) }

    private suspend fun call(
        path: String,
        type: String? = null,
        timeout: Int = 20_000,
        body: ((OutputStream) -> Unit)? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val connection = URL("${BuildConfig.API_BASE}/api/app/v1/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = timeout
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "ProggaaApp/Android/${BuildConfig.VERSION_NAME}")
            session.token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type)
                connection.outputStream.use(body)
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (status != 200 || json == null) {
                // The app API says {error: code, message}; the upload route says {error: message}.
                val code = json?.optString("error").orEmpty()
                val message = json?.optString("message")?.takeIf { it.isNotEmpty() }
                    ?: code.takeIf { it.contains(' ') }
                    ?: "Something went wrong ($status)."
                throw ApiException(status, code, message)
            }
            session.fromWeb = false
            json
        } catch (e: IOException) {
            throw ApiException(0, "offline", "Can't reach Proggaa. Check your connection.")
        } finally {
            connection.disconnect()
        }
    }
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
