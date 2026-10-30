package famiro.cli

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

class RestException(message: String) : Exception(message)

class Session(val uid: String, val idToken: String, val refreshToken: String)

class Doc(val name: String, val fields: Map<String, String>)

class FirestoreRest(private val project: String, private val apiKey: String, private val database: String = "famiro") {
    private val http = HttpClient.newHttpClient()
    private val base = "https://firestore.googleapis.com/v1/projects/$project/databases/$database/documents"

    fun signUp(): Session {
        val body = post("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$apiKey", null, """{"returnSecureToken":true}""")
        return Session(body.str("localId"), body.str("idToken"), body.str("refreshToken"))
    }

    fun refresh(uid: String, refreshToken: String): Session {
        val form = "grant_type=refresh_token&refresh_token=$refreshToken"
        val request = HttpRequest.newBuilder(URI("https://securetoken.googleapis.com/v1/token?key=$apiKey"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build()
        val body = send(request)
        if (body.str("user_id") != uid) throw RestException("token belongs to another user")
        return Session(uid, body.str("id_token"), body.str("refresh_token"))
    }

    fun get(session: Session, path: String): Doc = toDoc(send(authed(session, "$base/$path").GET().build()))

    fun create(session: Session, collection: String, fields: Map<String, String>, expireAt: Instant) {
        val doc = buildJsonObject {
            putJsonObject("fields") {
                fields.forEach { (k, v) -> putJsonObject(k) { put("stringValue", v) } }
                putJsonObject("expireAt") { put("timestampValue", expireAt.toString()) }
            }
        }
        post("$base/$collection", session, doc.toString())
    }

    fun whereEquals(session: Session, collection: String, field: String, value: String): List<Doc> {
        val query = buildJsonObject {
            putJsonObject("structuredQuery") {
                put("from", buildJsonArray { add(buildJsonObject { put("collectionId", collection) }) })
                putJsonObject("where") {
                    putJsonObject("fieldFilter") {
                        putJsonObject("field") { put("fieldPath", field) }
                        put("op", "EQUAL")
                        putJsonObject("value") { put("stringValue", value) }
                    }
                }
            }
        }
        val request = authed(session, "$base:runQuery").POST(HttpRequest.BodyPublishers.ofString(query.toString())).build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) throw RestException("query ${response.statusCode()}: ${response.body()}")
        return Json.parseToJsonElement(response.body()).jsonArray
            .mapNotNull { it.jsonObject["document"]?.jsonObject }
            .map(::toDoc)
    }

    fun delete(session: Session, name: String) {
        val request = HttpRequest.newBuilder(URI("https://firestore.googleapis.com/v1/$name"))
            .header("Authorization", "Bearer ${session.idToken}")
            .DELETE()
            .build()
        send(request)
    }

    private fun post(url: String, session: Session?, json: String): JsonObject {
        val builder = session?.let { authed(it, url) } ?: HttpRequest.newBuilder(URI(url))
        return send(builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build())
    }

    private fun authed(session: Session, url: String): HttpRequest.Builder =
        HttpRequest.newBuilder(URI(url)).header("Authorization", "Bearer ${session.idToken}")

    private fun send(request: HttpRequest): JsonObject {
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() !in 200..299) throw RestException("${request.method()} ${response.statusCode()}: ${response.body()}")
        return if (response.body().isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(response.body()).jsonObject
    }

    private fun toDoc(json: JsonObject): Doc {
        val fields = json["fields"]?.jsonObject.orEmpty()
            .mapNotNull { (k, v) -> stringValue(v)?.let { k to it } }
            .toMap()
        return Doc(json.str("name"), fields)
    }

    private fun stringValue(value: JsonElement): String? = value.jsonObject["stringValue"]?.jsonPrimitive?.content

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.content ?: throw RestException("missing $key")
}
