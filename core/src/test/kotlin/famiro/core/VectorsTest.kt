package famiro.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class VectorsTest {
    private val file = File("../docs/vectors.json")
    private val client = KeyPair.fromPrivate(ByteArray(32) { 0x11 })
    private val hub = KeyPair.fromPrivate(ByteArray(32) { 0x22 })
    private val homeId = B64.encode(ByteArray(16) { 0x33 })
    private val nonce = ByteArray(12) { 0x44 }
    private val secret = ByteArray(16) { 0x55 }
    private val clientId = Crypto.clientId(client.publicKey)
    private val keys = Crypto.sessionKeys(client.privateKey, hub.publicKey, B64.decode(homeId))
    private val command = """{"op":"unlock","seq":42,"ts":1763870000000}"""
    private val aad = "famiro/1|$homeId|$clientId|c2h"
    private val code = "ABCDE12345"
    private val offer = PairingOffer(homeId, hub.publicKey, secret)
    private val licenseSeed = ByteArray(32) { 0x01 }

    private fun deterministic(): Map<String, String> = mapOf(
        "clientPrivate" to B64.encode(client.privateKey),
        "hubPrivate" to B64.encode(hub.privateKey),
        "homeId" to homeId,
        "clientPublic" to B64.encode(client.publicKey),
        "hubPublic" to B64.encode(hub.publicKey),
        "clientId" to clientId,
        "c2h" to B64.encode(keys.of(Direction.C2H)),
        "h2c" to B64.encode(keys.of(Direction.H2C)),
        "nonce" to B64.encode(nonce),
        "command" to command,
        "aad" to aad,
        "commandSealed" to B64.encode(Crypto.seal(keys.of(Direction.C2H), nonce, aad.toByteArray(), command.toByteArray())),
        "secret" to B64.encode(secret),
        "pairName" to "Phone",
        "pairPlatform" to Platform.IOS,
        "pairMac" to B64.encode(Crypto.hmac(secret, "famiro/1 pair|$homeId|${B64.encode(client.publicKey)}|Phone|ios".toByteArray())),
        "offerUri" to offer.toUri(),
        "code" to code,
        "codeMailboxId" to PairingCode.mailboxId(code),
        "homeHash" to License.homeHash(homeId),
        "licenseSeed" to B64.encode(licenseSeed),
        "license" to License.sign(LicenseClaims("A".repeat(43), License.PRODUCT, 1_763_870_000_000L), licenseSeed),
    )

    private fun sealedByHub(): Map<String, String> {
        val channel = Channel.forHub(hub, homeId, client.publicKey)
        val reply = Reply(42, ResultCode.OK, DoorState.LOCKED, null, 1_763_870_003_000L, paid = true, hub = "0.2.0", invite = Invite(offer.toUri(), "ABCDE-12345"))
        val reset = ResetRequest("ref1", "0427", 1_763_870_000_000L)
        return mapOf(
            "codeOffer" to PairingCode.seal(offer, code),
            "reply" to WireJson.encodeToString(Envelope.serializer(), channel.seal(Direction.H2C, WireJson.encodeToString(Reply.serializer(), reply).toByteArray())),
            "replyPlain" to WireJson.encodeToString(Reply.serializer(), reply),
            "resetRequest" to WireJson.encodeToString(Envelope.serializer(), channel.seal(Direction.H2C, WireJson.encodeToString(ResetRequest.serializer(), reset).toByteArray())),
        )
    }

    @Test
    fun webClientVectorsMatchTheKotlinCore() {
        if (!file.exists()) {
            val all = (deterministic() + sealedByHub()).mapValues { JsonPrimitive(it.value) }
            file.writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), JsonObject(all)) + "\n")
        }
        val saved = Json.parseToJsonElement(file.readText()).jsonObject.mapValues { it.value.jsonPrimitive.content }
        deterministic().forEach { (name, value) -> assertEquals(value, saved[name], name) }
        assertEquals(offer.toUri(), PairingCode.open(saved.getValue("codeOffer"), code)?.toUri())
        val session = ClientSession(client, homeId, hub.publicKey)
        assertEquals(saved.getValue("replyPlain"), WireJson.encodeToString(Reply.serializer(), assertNotNull(session.reply(saved.getValue("reply"), 42))))
        assertEquals("0427", session.resetRequest(saved.getValue("resetRequest"), 1_763_870_000_000L)?.code)
    }
}
