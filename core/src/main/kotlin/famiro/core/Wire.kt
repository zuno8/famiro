package famiro.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val PROTOCOL_VERSION = 1

val WireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable
data class Envelope(
    val v: Int,
    val home: String,
    val client: String,
    val dir: String,
    val n: String,
    val ct: String,
)

@Serializable
enum class Op {
    @SerialName("status") STATUS,
    @SerialName("lock") LOCK,
    @SerialName("unlock") UNLOCK,
}

@Serializable
enum class DoorState {
    @SerialName("locked") LOCKED,
    @SerialName("unlocked") UNLOCKED,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
enum class ResultCode {
    @SerialName("ok") OK,
    @SerialName("error") ERROR,
}

object ErrorCode {
    const val NOT_SYNCED = "not_synced"
    const val APP_UNAVAILABLE = "app_unavailable"
    const val NOT_CONFIRMED = "not_confirmed"
    const val COOLDOWN = "cooldown"
    const val BUSY = "busy"
}

@Serializable
data class Command(val op: Op, val seq: Long, val ts: Long)

@Serializable
data class Reply(
    val seq: Long,
    val result: ResultCode,
    val state: DoorState,
    val error: String? = null,
    val ts: Long,
)

@Serializable
data class PairingRequest(val home: String, val pub: String, val name: String, val mac: String)

object Mailbox {
    const val COLLECTION = "mailbox"
    const val TTL_MS = 5 * 60_000L

    fun pairing(homeId: String) = "${homeId}_p"

    fun command(homeId: String, clientId: String) = "${homeId}_c_$clientId"

    fun reply(homeId: String, clientId: String) = "${homeId}_r_$clientId"
}
