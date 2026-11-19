package famiro.hub

import famiro.core.Licensing
import famiro.core.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class ActivationError { FAILED, MOVE_LIMIT }

data class Activation(val paid: Boolean, val busy: Boolean = false, val error: ActivationError? = null)

class Activator(
    private val account: Account,
    private val server: LicenseServer,
    private val licensing: Licensing,
    private val store: HubStore,
    private val home: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(Activation(licensing.paid))
    val state: StateFlow<Activation> = _state

    suspend fun checkout(): String? = busy {
        val token = account.token() ?: return@busy fail()
        val counts = store.clients().groupingBy { it.platform }.eachCount()
        val platforms = listOf(Platform.IOS, Platform.ANDROID, Platform.OTHER).associateWith { counts[it] ?: 0 }
        val locale = if (Locale.getDefault().language == "ja") "ja" else "en"
        when (val result = server.checkout(token, home, platforms, locale)) {
            is CheckoutResult.Open -> {
                store.checkoutSession = result.session
                store.checkoutStartedAt = now()
                result.url
            }
            CheckoutResult.AlreadyPaid -> {
                claim(token, move = true)
                null
            }
            CheckoutResult.Failed -> fail()
        }
    }

    suspend fun sync(move: Boolean) {
        busy {
            val token = account.token() ?: return@busy
            claim(token, move)
        }
    }

    val pendingCheckout: Boolean get() = store.checkoutSession != null

    private suspend fun claim(token: String, move: Boolean) {
        val session = store.checkoutSession
        when (val result = server.license(token, home, session, move)) {
            is LicenseResult.Issued -> {
                licensing.install(result.license)
                store.checkoutSession = null
            }
            LicenseResult.NotPaid -> when {
                session == null -> licensing.clear()
                now() - store.checkoutStartedAt > CHECKOUT_LIFETIME_MS -> store.checkoutSession = null
            }
            LicenseResult.Moved -> licensing.clear()
            is LicenseResult.MoveLimit -> _state.value = _state.value.copy(error = ActivationError.MOVE_LIMIT)
            LicenseResult.Failed -> _state.value = _state.value.copy(error = ActivationError.FAILED)
        }
    }

    private fun <T> fail(): T? {
        _state.value = _state.value.copy(error = ActivationError.FAILED)
        return null
    }

    private suspend fun <T> busy(block: suspend () -> T): T {
        _state.value = Activation(licensing.paid, busy = true)
        try {
            return block()
        } finally {
            _state.value = _state.value.copy(paid = licensing.paid, busy = false)
        }
    }
}

private const val CHECKOUT_LIFETIME_MS = 24 * 60 * 60 * 1000L
