package famiro.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class ChannelTest {
    private val hub = KeyPair.generate()
    private val client = KeyPair.generate()
    private val homeId = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
    private val clientSide = Channel.forClient(client, homeId, hub.publicKey)
    private val hubSide = Channel.forHub(hub, homeId, client.publicKey)

    @Test
    fun hubOpensWhatClientSeals() {
        val envelope = clientSide.seal(Direction.C2H, "hello".toByteArray())
        assertContentEquals("hello".toByteArray(), hubSide.open(envelope, Direction.C2H))
    }

    @Test
    fun clientOpensWhatHubSeals() {
        val envelope = hubSide.seal(Direction.H2C, "state".toByteArray())
        assertContentEquals("state".toByteArray(), clientSide.open(envelope, Direction.H2C))
    }

    @Test
    fun tamperedCiphertextIsRejected() {
        val envelope = clientSide.seal(Direction.C2H, "lock".toByteArray())
        val bytes = B64.decode(envelope.ct).also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFailsWith<ProtocolException> { hubSide.open(envelope.copy(ct = B64.encode(bytes)), Direction.C2H) }
    }

    @Test
    fun relabeledDirectionIsRejected() {
        val envelope = hubSide.seal(Direction.H2C, "state".toByteArray())
        assertFailsWith<ProtocolException> { hubSide.open(envelope.copy(dir = "c2h"), Direction.C2H) }
    }

    @Test
    fun anotherClientCannotImpersonate() {
        val stranger = KeyPair.generate()
        val forged = Channel.forClient(stranger, homeId, hub.publicKey).seal(Direction.C2H, "unlock".toByteArray())
        assertFailsWith<ProtocolException> { hubSide.open(forged.copy(client = hubSide.clientId), Direction.C2H) }
    }

    @Test
    fun otherHomeIsRejected() {
        val envelope = clientSide.seal(Direction.C2H, "lock".toByteArray())
        val other = B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES))
        assertFailsWith<ProtocolException> { hubSide.open(envelope.copy(home = other), Direction.C2H) }
    }

    @Test
    fun allZeroPublicKeyIsRejected() {
        assertFailsWith<ProtocolException> { Channel.forHub(hub, homeId, ByteArray(32)) }
    }
}
