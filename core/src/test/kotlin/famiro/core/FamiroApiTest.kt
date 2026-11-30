package famiro.core

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FamiroApiTest {
    private val requests = mutableListOf<Triple<String, String?, JsonObject>>()
    private var status = 200
    private var answer = """{"token":"t"}"""
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api") { exchange ->
            val body = exchange.requestBody.readBytes().decodeToString()
            requests += Triple(exchange.requestURI.path, exchange.requestHeaders.getFirst("Authorization"), Json.parseToJsonElement(body).jsonObject)
            val bytes = answer.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val api = FamiroApi("http://127.0.0.1:${server.address.port}/api")

    @AfterTest
    fun stop() = server.stop(0)

    @Test
    fun pairSendsThePassWithoutASignIn() = runTest {
        val got = api.pair("pass", "home", "{}", Platform.IOS)!!
        assertEquals("t", got.string("token"))
        val (path, auth, body) = requests.single()
        assertEquals("/api/token", path)
        assertNull(auth)
        assertEquals(Json.parseToJsonElement("""{"pass":"pass","home":"home","request":"{}","platform":"ios"}"""), body)
    }

    @Test
    fun ownerCallsCarryTheIdToken() = runTest {
        api.license("id-token", "h", null, move = true)
        val (path, auth, body) = requests.single()
        assertEquals("/api/license", path)
        assertEquals("Bearer id-token", auth)
        assertEquals(Json.parseToJsonElement("""{"home":"h","move":true}"""), body)
    }

    @Test
    fun refusalsCarryTheirCode() = runTest {
        status = 429
        answer = """{"error":"move_limit","next":5}"""
        val got = api.license("t", "h", "cs_1", move = false)!!
        assertEquals(false, got.ok)
        assertEquals("move_limit", got.error)
        assertEquals(5L, got.long("next"))
    }

    @Test
    fun unreachableServerIsNull() = runTest {
        server.stop(0)
        assertNull(api.grant("t"))
        assertNull(FamiroApi("").grant("t"))
    }
}
