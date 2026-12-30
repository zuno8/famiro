package famiro.client

import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.Reply

enum class Problem { CODE_NOT_FOUND, REVOKED, OFFLINE, NOT_SYNCED, APP, NOT_CONFIRMED, BUSY, BAD_CODE, PAIR_FAILED, NETWORK }

data class UiState(
    val paired: Boolean,
    val door: DoorState = DoorState.UNKNOWN,
    val busy: Boolean = false,
    val problem: Problem? = null,
    val updatedAt: Long? = null,
    val paid: Boolean = false,
    val until: String? = null,
    val update: String? = null,
    val held: Boolean = false,
    val hub: String? = null,
    val lastReply: Long? = null,
)

fun UiState.after(reply: Reply?, now: Long): UiState {
    val refused = reply?.error == ErrorCode.NOT_PAID
    val base = copy(
        busy = false,
        problem = if (reply == null) Problem.OFFLINE else reply.error?.takeUnless { refused }?.let(::problemOf),
        paid = reply?.paid ?: paid,
        until = if (reply == null) until else reply.until,
        update = if (reply == null) update else reply.update,
        hub = reply?.hub ?: hub,
        lastReply = if (reply == null) lastReply else now,
    )
    if (refused) return base
    val door = reply?.state ?: DoorState.UNKNOWN
    return base.copy(door = door, updatedAt = if (door == DoorState.UNKNOWN) null else now)
}

private fun problemOf(code: String): Problem = when (code) {
    ErrorCode.NOT_SYNCED -> Problem.NOT_SYNCED
    ErrorCode.NOT_CONFIRMED -> Problem.NOT_CONFIRMED
    ErrorCode.BUSY -> Problem.BUSY
    else -> Problem.APP
}
