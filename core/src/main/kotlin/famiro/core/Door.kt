package famiro.core

import kotlinx.coroutines.delay

enum class ScreenState { LOCKED, UNLOCKED, NOT_SYNCED, NOT_VISIBLE }

interface LockScreen {
    suspend fun open(): Boolean
    suspend fun read(): ScreenState
    suspend fun tapToggle(): Boolean
    suspend fun dismiss()
}

data class Outcome(val state: DoorState, val error: String? = null)

data class DoorTiming(
    val pollMs: Long = 2_000,
    val syncTimeoutMs: Long = 40_000,
    val confirmTimeoutMs: Long = 22_000,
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
        val start = synced() ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED)
        if (start == target) return Outcome(start)

        waitOutCooldown()
        val state = synced() ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED)
        if (state == target) return Outcome(state)
        if (!screen.tapToggle()) {
            screen.dismiss()
            val shown = synced() ?: return Outcome(DoorState.UNKNOWN, ErrorCode.NOT_SYNCED)
            if (shown == target) return Outcome(shown)
            if (!screen.tapToggle()) return Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
        }
        lastActuation = clock()
        return if (reached(target)) Outcome(target) else Outcome(DoorState.UNKNOWN, ErrorCode.NOT_CONFIRMED)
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

    private suspend fun reached(target: DoorState): Boolean {
        val deadline = clock() + timing.confirmTimeoutMs
        while (clock() < deadline) {
            delay(timing.pollMs)
            if (screen.read().toDoorState() == target) return true
        }
        return false
    }

    private fun ScreenState.toDoorState(): DoorState? = when (this) {
        ScreenState.LOCKED -> DoorState.LOCKED
        ScreenState.UNLOCKED -> DoorState.UNLOCKED
        ScreenState.NOT_SYNCED, ScreenState.NOT_VISIBLE -> null
    }
}
