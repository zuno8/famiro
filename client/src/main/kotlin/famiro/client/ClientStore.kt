package famiro.client

import android.content.Context
import famiro.core.B64
import famiro.core.ClientSession
import famiro.core.KeyPair

class Paired(val homeId: String, val hubPublic: ByteArray, val keys: KeyPair) {
    fun session() = ClientSession(keys, homeId, hubPublic)
}

class ClientStore(context: Context) {
    private val prefs = context.getSharedPreferences("famiro", Context.MODE_PRIVATE)

    fun paired(): Paired? {
        val home = prefs.getString(KEY_HOME, null) ?: return null
        val hub = prefs.getString(KEY_HUB, null) ?: return null
        val sealed = prefs.getString(KEY_PRIVATE, null) ?: return null
        return Paired(home, B64.decode(hub), KeyPair.fromPrivate(KeyVault.open(sealed)))
    }

    fun save(paired: Paired) {
        prefs.edit()
            .putString(KEY_HOME, paired.homeId)
            .putString(KEY_HUB, B64.encode(paired.hubPublic))
            .putString(KEY_PRIVATE, KeyVault.seal(paired.keys.privateKey))
            .commit()
    }

    fun forget() {
        prefs.edit().clear().commit()
        KeyVault.forget()
    }

    fun offset(): Long = prefs.getLong(KEY_OFFSET, 0)

    fun lastReply(): Long? = prefs.getLong(KEY_LAST_REPLY, 0).takeIf { it > 0 }

    fun saveReply(offsetMs: Long, at: Long) {
        prefs.edit().putLong(KEY_OFFSET, offsetMs).putLong(KEY_LAST_REPLY, at).apply()
    }

    @Synchronized
    fun nextSeq(): Long {
        val seq = ClientSession.nextSeq(prefs.getLong(KEY_SEQ, 0), System.currentTimeMillis())
        prefs.edit().putLong(KEY_SEQ, seq).commit()
        return seq
    }

    companion object {
        private const val KEY_HOME = "home"
        private const val KEY_HUB = "hub"
        private const val KEY_PRIVATE = "private"
        private const val KEY_SEQ = "seq"
        private const val KEY_OFFSET = "offset"
        private const val KEY_LAST_REPLY = "reply.last"
    }
}
