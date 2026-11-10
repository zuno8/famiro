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
    @SerialName("approve_reset") APPROVE_RESET,
    @SerialName("decline_reset") DECLINE_RESET,
    @SerialName("license") LICENSE,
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
    const val BUSY = "busy"
    const val REVOKED = "revoked"
    const val NO_REQUEST = "no_request"
    const val BAD_LICENSE = "bad_license"
}

@Serializable
data class Command(val op: Op, val seq: Long, val ts: Long, val ref: String? = null, val license: String? = null)

@Serializable
data class Reply(
    val seq: Long,
    val result: ResultCode,
    val state: DoorState,
    val error: String? = null,
    val ts: Long,
    val paid: Boolean = false,
    val hub: String? = null,
)

@Serializable
data class ResetRequest(val ref: String, val code: String, val ts: Long)

@Serializable
data class PairingRequest(val home: String, val pub: String, val name: String, val mac: String)

object Mailbox {
    const val COLLECTION = "mailbox"
    const val TTL_MS = 5 * 60_000L

    fun pairing(homeId: String) = "${homeId}_p"

    fun command(homeId: String, clientId: String) = "${homeId}_c_$clientId"

    fun reply(homeId: String, clientId: String) = "${homeId}_r_$clientId"

    fun request(homeId: String, clientId: String) = "${homeId}_q_$clientId"
}
