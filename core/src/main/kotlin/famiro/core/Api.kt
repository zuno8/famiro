package famiro.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** An answer from famiro-api: the status, the JSON body, and its error code when refused. */
class ApiAnswer(val status: Int, val body: JsonObject) {
    val ok: Boolean get() = status == 200
    val error: String? get() = body["error"]?.jsonPrimitive?.content

    fun string(key: String): String? = body[key]?.jsonPrimitive?.content

    fun long(key: String): Long? = body[key]?.jsonPrimitive?.longOrNull
}

/** famiro-api, the server that issues licenses and every relay sign-in. Null means the server could not be reached. */
class FamiroApi(private val base: String) {
    suspend fun checkout(token: String, home: String, platforms: Map<String, Int>, locale: String): ApiAnswer? =
        post("/checkout", token, buildJsonObject {
            put("home", home)
            put("platforms", JsonObject(platforms.mapValues { JsonPrimitive(it.value) }))
            put("locale", locale)
        })

    suspend fun license(token: String, home: String, session: String?, move: Boolean): ApiAnswer? =
        post("/license", token, buildJsonObject {
            put("home", home)
            put("move", move)
            session?.let { put("session", it) }
        })

    suspend fun registerHub(token: String, home: String, turnstile: String): ApiAnswer? =
        post("/hub", token, buildJsonObject {
            put("home", home)
            put("turnstile", turnstile)
        })

    suspend fun grant(token: String): ApiAnswer? = post("/grant", token, JsonObject(emptyMap()))

    suspend fun publishOffer(token: String, id: String, sealed: String): ApiAnswer? =
        post("/offer/publish", token, buildJsonObject {
            put("id", id)
            put("sealed", sealed)
        })

    suspend fun revoke(token: String, homeId: String, clientId: String): ApiAnswer? =
        post("/revoke", token, buildJsonObject {
            put("home", homeId)
            put("client", clientId)
        })

    suspend fun pair(pass: String, homeId: String, request: String, platform: String): ApiAnswer? =
        post("/token", null, buildJsonObject {
            put("pass", pass)
            put("home", homeId)
            put("request", request)
            put("platform", platform)
        })

    suspend fun offer(id: String, turnstile: String): ApiAnswer? =
        post("/offer", null, buildJsonObject {
            put("id", id)
            put("turnstile", turnstile)
        })

    private suspend fun post(path: String, token: String?, body: JsonElement): ApiAnswer? = withContext(Dispatchers.IO) {
        if (base.isEmpty()) return@withContext null
        try {
            val connection = URL(base + path).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            ApiAnswer(status, parse(text))
        } catch (e: IOException) {
            null
        }
    }

    private fun parse(text: String): JsonObject = try {
        WireJson.parseToJsonElement(text).jsonObject
    } catch (e: SerializationException) {
        JsonObject(emptyMap())
    } catch (e: IllegalArgumentException) {
        JsonObject(emptyMap())
    }

    companion object {
        private const val TIMEOUT_MS = 20_000
    }
}
