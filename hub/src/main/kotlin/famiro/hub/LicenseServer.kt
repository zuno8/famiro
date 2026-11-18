package famiro.hub

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface LicenseResult {
    data class Issued(val license: String) : LicenseResult
    data object NotPaid : LicenseResult
    data object Moved : LicenseResult
    data class MoveLimit(val next: Long) : LicenseResult
    data object Failed : LicenseResult
}

sealed interface CheckoutResult {
    data class Open(val url: String, val session: String) : CheckoutResult
    data object AlreadyPaid : CheckoutResult
    data object Failed : CheckoutResult
}

class LicenseServer(private val base: String) {
    suspend fun checkout(token: String, home: String, platforms: Map<String, Int>, locale: String): CheckoutResult {
        val body = JSONObject().put("home", home).put("platforms", JSONObject(platforms)).put("locale", locale)
        val (status, json) = post("/checkout", token, body) ?: return CheckoutResult.Failed
        return when {
            status == 200 -> CheckoutResult.Open(json.getString("url"), json.getString("session"))
            json.optString("error") == "already_paid" -> CheckoutResult.AlreadyPaid
            else -> CheckoutResult.Failed
        }
    }

    suspend fun license(token: String, home: String, session: String?, move: Boolean): LicenseResult {
        val body = JSONObject().put("home", home).put("move", move)
        session?.let { body.put("session", it) }
        val (status, json) = post("/license", token, body) ?: return LicenseResult.Failed
        if (status == 200) return LicenseResult.Issued(json.getString("license"))
        return when (json.optString("error")) {
            "not_paid" -> LicenseResult.NotPaid
            "moved" -> LicenseResult.Moved
            "move_limit" -> LicenseResult.MoveLimit(json.optLong("next"))
            else -> LicenseResult.Failed
        }
    }

    private suspend fun post(path: String, token: String, body: JSONObject): Pair<Int, JSONObject>? = withContext(Dispatchers.IO) {
        if (base.isEmpty()) return@withContext null
        try {
            val connection = URL(base + path).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            status to (runCatching { JSONObject(text) }.getOrNull() ?: JSONObject())
        } catch (e: IOException) {
            null
        }
    }

    companion object {
        private const val TIMEOUT_MS = 20_000
    }
}
