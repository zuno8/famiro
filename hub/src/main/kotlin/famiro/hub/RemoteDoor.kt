package famiro.hub

import android.os.RemoteException
import famiro.core.Door
import famiro.core.DoorState
import famiro.core.ErrorCode
import famiro.core.Outcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

class RemoteDoor(private val door: () -> IDoor?) : Door {
    override suspend fun status(): Outcome = run(DoorState.UNKNOWN)

    override suspend fun ensure(target: DoorState): Outcome = run(target)

    private suspend fun run(target: DoorState): Outcome {
        val door = door() ?: return UNAVAILABLE
        val answer = CompletableDeferred<Outcome>()
        val result = object : IDoorResult.Stub() {
            override fun done(state: String, error: String?) {
                answer.complete(Outcome(DoorState.valueOf(state), error))
            }
        }
        try {
            door.run(target.name, result)
        } catch (e: RemoteException) {
            return UNAVAILABLE
        }
        return withTimeoutOrNull(ANSWER_MS) { answer.await() } ?: UNAVAILABLE
    }

    companion object {
        private const val ANSWER_MS = 15_000L
        private val UNAVAILABLE = Outcome(DoorState.UNKNOWN, ErrorCode.APP_UNAVAILABLE)
    }
}
