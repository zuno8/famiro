package famiro.hub

import android.content.Context
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

data class AccountState(val uid: String?, val email: String?, val verified: Boolean)

enum class AccountError { WRONG_PASSWORD, EMAIL_IN_USE, WEAK_PASSWORD, INVALID_EMAIL, TOO_MANY, NETWORK, OTHER }

class AccountException(val error: AccountError) : Exception(error.name)

class Account private constructor(context: Context) {
    private val auth = FirebaseAuth.getInstance(Firebase.app(context))

    private val _state = MutableStateFlow(stateOf(auth.currentUser))
    val state: StateFlow<AccountState> = _state

    val signedIn: Boolean get() = _state.value.email != null

    suspend fun ensureSignedIn() {
        if (auth.currentUser == null) guard { auth.signInAnonymously().await() }
        publish()
    }

    suspend fun create(email: String, password: String) = guard {
        val credential = EmailAuthProvider.getCredential(email.trim(), password)
        val user = auth.currentUser
        if (user != null && user.isAnonymous) user.linkWithCredential(credential).await() else auth.createUserWithEmailAndPassword(email.trim(), password).await()
        auth.currentUser?.sendEmailVerification()?.await()
        publish()
    }

    suspend fun signIn(email: String, password: String) = guard {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
        publish()
    }

    suspend fun resetPassword(email: String) = guard { auth.sendPasswordResetEmail(email.trim()).await() }

    suspend fun verify(password: String) = guard { reauthenticate(password) }

    suspend fun changePassword(current: String, fresh: String) = guard {
        reauthenticate(current)
        auth.currentUser?.updatePassword(fresh)?.await()
    }

    private suspend fun reauthenticate(password: String) {
        val user = auth.currentUser ?: throw AccountException(AccountError.OTHER)
        val email = user.email ?: throw AccountException(AccountError.OTHER)
        user.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()
    }

    suspend fun resendVerification() = guard { auth.currentUser?.sendEmailVerification()?.await() }

    suspend fun reload() = guard {
        auth.currentUser?.reload()?.await()
        publish()
    }

    suspend fun signOut() = guard {
        auth.signOut()
        auth.signInAnonymously().await()
        publish()
    }

    suspend fun delete(password: String) = guard {
        reauthenticate(password)
        auth.currentUser?.delete()?.await()
        auth.signInAnonymously().await()
        publish()
    }

    suspend fun token(): String? = guard { auth.currentUser?.takeUnless { it.isAnonymous }?.getIdToken(true)?.await()?.token }

    private fun publish() {
        _state.value = stateOf(auth.currentUser)
    }

    private fun stateOf(user: FirebaseUser?): AccountState =
        if (user == null || user.isAnonymous) AccountState(null, null, false) else AccountState(user.uid, user.email, user.isEmailVerified)

    private suspend fun <T> guard(block: suspend () -> T): T = try {
        block()
    } catch (e: FirebaseNetworkException) {
        throw AccountException(AccountError.NETWORK)
    } catch (e: FirebaseTooManyRequestsException) {
        throw AccountException(AccountError.TOO_MANY)
    } catch (e: FirebaseAuthException) {
        throw AccountException(errorOf(e.errorCode))
    }

    companion object {
        @Volatile private var instance: Account? = null

        fun of(context: Context): Account =
            instance ?: synchronized(this) { instance ?: Account(context.applicationContext).also { instance = it } }
    }

    private fun errorOf(code: String): AccountError = when (code) {
        "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_USER_NOT_FOUND" -> AccountError.WRONG_PASSWORD
        "ERROR_EMAIL_ALREADY_IN_USE", "ERROR_CREDENTIAL_ALREADY_IN_USE" -> AccountError.EMAIL_IN_USE
        "ERROR_WEAK_PASSWORD" -> AccountError.WEAK_PASSWORD
        "ERROR_INVALID_EMAIL" -> AccountError.INVALID_EMAIL
        "ERROR_TOO_MANY_REQUESTS" -> AccountError.TOO_MANY
        else -> AccountError.OTHER
    }
}
