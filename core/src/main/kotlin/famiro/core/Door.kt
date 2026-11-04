package famiro.core

import kotlinx.coroutines.delay

enum class ScreenState { LOCKED, UNLOCKED, NOT_SYNCED, NOT_VISIBLE }

interface LockScreen {
    suspend fun open(): Boolean
    suspend fun read(): ScreenState
    suspend fun tapToggle(): Boolean
}

data class Outcome(val state: DoorState, val error: String? = null)

data class DoorTiming(
    val pollMs: Long = 2_000,
    val syncTimeoutMs: Long = 40_000,
    val confirmTimeoutMs: Long = 22_000,
    val attempts: Int = 3,
    val cooldownMs: Long = 15_000,
)

class DoorController(
    private val screen: LockScreen,
    private val clock: () -> Long,
    private val timing: DoorTiming = DoorTiming(),
) {
    private var lastActuation: Long? = null

    suspend fun status(): Outcome {
        if (!screen.open()) return Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
        val state = synced() ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED)
        return Outcome(state)
    }

    suspend fun ensure(target: DoorState): Outcome {
        require(target != DoorState.UNKNOWN)
        if (!screen.open()) return Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
        var state = synced() ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED)
        if (state == target) return Outcome(state)

        repeat(timing.attempts) {
            waitOutCooldown()
            state = synced() ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED)
            if (state == target) return Outcome(state)
            screen.tapToggle()
            lastActuation = clock()
            state = waitFor(target) ?: state
            if (state == target) return Outcome(state)
        }
        return Outcome(state, ErrorCode.NOT_CONFIRMED)
    }

    private suspend fun waitOutCooldown() {
        val last = lastActuation ?: return
        val remaining = timing.cooldownMs - (clock() - last)
        if (remaining > 0) delay(remaining)
    }

    private suspend fun synced(): DoorState? {
        val deadline = clock() + timing.syncTimeoutMs
        while (true) {
            screen.read().toDoorState()?.let { return it }
            if (clock() >= deadline) return null
            delay(timing.pollMs)
        }
    }

    private suspend fun waitFor(target: DoorState): DoorState? {
        val deadline = clock() + timing.confirmTimeoutMs
        var last: DoorState? = null
        while (clock() < deadline) {
            delay(timing.pollMs)
            last = screen.read().toDoorState() ?: last
            if (last == target) return last
        }
        return last
    }

    private fun ScreenState.toDoorState(): DoorState? = when (this) {
        ScreenState.LOCKED -> DoorState.LOCKED
        ScreenState.UNLOCKED -> DoorState.UNLOCKED
        ScreenState.NOT_SYNCED, ScreenState.NOT_VISIBLE -> null
    }
}
