package famiro.hub

import famiro.core.FamiroApi
import famiro.core.Licensing
import famiro.core.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class ActivationError { FAILED, MOVE_LIMIT }

data class Activation(val paid: Boolean, val until: String? = null, val busy: Boolean = false, val error: ActivationError? = null)

class Activator(
    private val account: Account,
    private val api: FamiroApi,
    private val licensing: Licensing,
    private val store: HubStore,
    private val home: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(Activation(licensing.paid, licensing.until))
    val state: StateFlow<Activation> = _state

    suspend fun checkout(): String? = busy {
        val token = account.token() ?: return@busy fail()
        val counts = store.clients().groupingBy { it.platform }.eachCount()
        val platforms = listOf(Platform.IOS, Platform.ANDROID, Platform.OTHER).associateWith { counts[it] ?: 0 }
        val locale = if (Locale.getDefault().language == "ja") "ja" else "en"
        val answer = api.checkout(token, home, platforms, locale) ?: return@busy fail()
        val url = answer.string("url")
        val session = answer.string("session")
        when {
            answer.ok && url != null && session != null -> {
                store.checkoutSession = session
                store.checkoutStartedAt = now()
                url
            }
            answer.error == "already_paid" -> {
                claim(token, move = true)
                null
            }
            else -> fail()
        }
    }

    /** The license call moments: after a pending checkout, and once a day while the license is free or missing. */
    val pendingCheckout: Boolean get() = store.checkoutSession != null

    val dailyCheck: Boolean get() = !licensing.paid || licensing.until != null

    suspend fun sync(move: Boolean) {
        busy {
            val token = account.token() ?: return@busy
            claim(token, move)
        }
    }

    private suspend fun claim(token: String, move: Boolean) {
        val session = store.checkoutSession
        val answer = api.license(token, home, session, move)
        val license = answer?.string("license")
        when {
            answer == null -> _state.value = _state.value.copy(error = ActivationError.FAILED)
            answer.ok && license != null -> {
                licensing.install(license)
                store.checkoutSession = null
            }
            answer.error == "not_paid" -> when {
                session == null -> licensing.clear()
                now() - store.checkoutStartedAt > CHECKOUT_LIFETIME_MS -> store.checkoutSession = null
            }
            answer.error == "moved" -> licensing.clear()
            answer.error == "move_limit" -> _state.value = _state.value.copy(error = ActivationError.MOVE_LIMIT)
            else -> _state.value = _state.value.copy(error = ActivationError.FAILED)
        }
    }

    private fun <T> fail(): T? {
        _state.value = _state.value.copy(error = ActivationError.FAILED)
        return null
    }

    private suspend fun <T> busy(block: suspend () -> T): T {
        _state.value = Activation(licensing.paid, licensing.until, busy = true)
        try {
            return block()
        } finally {
            _state.value = _state.value.copy(paid = licensing.paid, until = licensing.until, busy = false)
        }
    }
}

private const val CHECKOUT_LIFETIME_MS = 24 * 60 * 60 * 1000L
