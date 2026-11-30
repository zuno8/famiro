package famiro.cli

import famiro.core.Mailbox
import famiro.core.SlotCount
import famiro.core.SlotRefused
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

class RestException(message: String) : Exception(message)

class Session(val uid: String, val idToken: String, val refreshToken: String)

class FirestoreRest(project: String, private val apiKey: String, database: String) {
    private val http = HttpClient.newHttpClient()
    private val base = "https://firestore.googleapis.com/v1/projects/$project/databases/$database/documents/${Mailbox.COLLECTION}"

    fun signUp(): Session {
        val request = HttpRequest.newBuilder(URI("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("""{"returnSecureToken":true}"""))
            .build()
        val body = json(send(request))
        return Session(body.str("localId"), body.str("idToken"), body.str("refreshToken"))
    }

    fun refresh(uid: String, refreshToken: String): Session {
        val request = HttpRequest.newBuilder(URI("https://securetoken.googleapis.com/v1/token?key=$apiKey"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString("grant_type=refresh_token&refresh_token=$refreshToken"))
            .build()
        val body = json(send(request))
        if (body.str("user_id") != uid) throw RestException("token belongs to another user")
        return Session(uid, body.str("id_token"), body.str("refresh_token"))
    }

    fun put(session: Session, id: String, envelope: String) {
        val doc = buildJsonObject {
            putJsonObject("fields") {
                putJsonObject("env") { put("stringValue", envelope) }
                putJsonObject("expireAt") {
                    put("timestampValue", Instant.now().plusMillis(Mailbox.TTL_MS).toString())
                }
            }
        }
        val request = authed(session, id)
            .header("Content-Type", "application/json")
            .method("PATCH", HttpRequest.BodyPublishers.ofString(doc.toString()))
            .build()
        send(request)
    }

    fun read(session: Session, id: String): String? {
        val response = http.send(authed(session, id).GET().build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() == 404) return null
        if (response.statusCode() != 200) throw RestException("GET ${response.statusCode()}: ${response.body()}")
        return json(response.body())["fields"]?.jsonObject?.get("env")?.jsonObject?.get("stringValue")?.jsonPrimitive?.content
    }

    fun count(session: Session, id: String): SlotCount? {
        val response = http.send(authed(session, id).GET().build(), HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() == 404) return null
        if (response.statusCode() != 200) throw RestException("GET ${response.statusCode()}: ${response.body()}")
        val fields = json(response.body())["fields"]?.jsonObject ?: return null
        return SlotCount.of(
            fields["day"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.content,
            fields["n"]?.jsonObject?.get("integerValue")?.jsonPrimitive?.content?.toLongOrNull(),
        )
    }

    fun write(session: Session, id: String, fields: Map<String, Any>) {
        val doc = buildJsonObject {
            putJsonObject("fields") {
                fields.forEach { (name, value) ->
                    putJsonObject(name) {
                        when (value) {
                            is Int -> put("integerValue", value.toString())
                            else -> put("stringValue", value.toString())
                        }
                    }
                }
            }
        }
        val request = authed(session, id)
            .header("Content-Type", "application/json")
            .method("PATCH", HttpRequest.BodyPublishers.ofString(doc.toString()))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() == 403) throw SlotRefused()
        if (response.statusCode() !in 200..299) throw RestException("PATCH ${response.statusCode()}: ${response.body()}")
    }

    private fun authed(session: Session, id: String): HttpRequest.Builder =
        HttpRequest.newBuilder(URI("$base/$id")).header("Authorization", "Bearer ${session.idToken}")

    private fun send(request: HttpRequest): String {
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) throw RestException("${request.method()} ${response.statusCode()}: ${response.body()}")
        return response.body()
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.content ?: throw RestException("missing $key")
}
