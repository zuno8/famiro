package famiro.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

enum class ScreenState { LOCKED, UNLOCKED, NOT_SYNCED, NOT_VISIBLE }

interface LockScreen {
    suspend fun open(): Boolean
    suspend fun read(): ScreenState
    suspend fun tapToggle(): Boolean
    suspend fun dismiss()
}

data class Outcome(val state: DoorState, val error: String? = null)

interface Door {
    suspend fun status(): Outcome
    suspend fun ensure(target: DoorState): Outcome
}

data class DoorTiming(
    val pollMs: Long = 1_000,
    val budgetMs: Long = 12_000,
    val cooldownMs: Long = 15_000,
)

class DoorController(
    private val screen: LockScreen,
    private val clock: () -> Long,
    private val timing: DoorTiming = DoorTiming(),
) : Door {
    private enum class Stage(val error: String) {
        OPENING(ErrorCode.APP_UNAVAILABLE),
        READING(ErrorCode.NOT_SYNCED),
        TAPPED(ErrorCode.NOT_CONFIRMED),
    }

    private var lastActuation: Long? = null

    override suspend fun status(): Outcome = within { stage ->
        if (!screen.open()) return@within Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
        stage(Stage.READING)
        Outcome(synced())
    }

    override suspend fun ensure(target: DoorState): Outcome {
        require(target != DoorState.UNKNOWN)
        if (coolingDown()) return Outcome(DoorState.UNKNOWN, ErrorCode.BUSY)
        return within { stage ->
            if (!screen.open()) return@within Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
            stage(Stage.READING)
            val start = synced()
            if (start == target) return@within Outcome(start)
            if (!screen.tapToggle()) {
                screen.dismiss()
                val shown = synced()
                if (shown == target) return@within Outcome(shown)
                if (!screen.tapToggle()) return@within Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
            }
            lastActuation = clock()
            stage(Stage.TAPPED)
            reached(target)
            Outcome(target)
        }
    }

    private suspend fun within(block: suspend (stage: (Stage) -> Unit) -> Outcome): Outcome {
        var current = Stage.OPENING
        return withTimeoutOrNull(timing.budgetMs) { block { current = it } }
            ?: Outcome(DoorState.UNKNOWN, current.error)
    }

    private fun coolingDown(): Boolean {
        val last = lastActuation ?: return false
        return clock() - last < timing.cooldownMs
    }

    private suspend fun synced(): DoorState {
        while (true) {
            screen.read().toDoorState()?.let { return it }
            delay(timing.pollMs)
        }
    }

    private suspend fun reached(target: DoorState) {
        while (true) {
            delay(timing.pollMs)
            if (screen.read().toDoorState() == target) return
        }
    }

    private fun ScreenState.toDoorState(): DoorState? = when (this) {
        ScreenState.LOCKED -> DoorState.LOCKED
        ScreenState.UNLOCKED -> DoorState.UNLOCKED
        ScreenState.NOT_SYNCED, ScreenState.NOT_VISIBLE -> null
    }
}
