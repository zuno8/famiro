package famiro.hub

import android.content.Context
import famiro.core.Allowlist
import famiro.core.B64
import famiro.core.Crypto
import famiro.core.KeyPair
import famiro.core.LicenseStore
import famiro.core.LockoutStore
import famiro.core.PairedClient
import famiro.core.Pairing
import famiro.core.Platform
import famiro.core.SeqStore
import org.json.JSONArray
import org.json.JSONObject
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class HubStore(context: Context) : SeqStore, Allowlist, LockoutStore, LicenseStore {
    private val prefs = context.getSharedPreferences("famiro", Context.MODE_PRIVATE)

    val keyPair: KeyPair by lazy {
        prefs.getString(KEY_PRIVATE, null)?.let { KeyPair.fromPrivate(B64.decode(it)) }
            ?: KeyPair.generate().also { prefs.edit().putString(KEY_PRIVATE, B64.encode(it.privateKey)).apply() }
    }

    val homeId: String by lazy {
        prefs.getString(KEY_HOME, null)
            ?: B64.encode(Crypto.randomBytes(Pairing.HOME_ID_BYTES)).also { prefs.edit().putString(KEY_HOME, it).apply() }
    }

    fun clients(): List<PairedClient> = load(KEY_CLIENTS)

    fun revoked(): List<PairedClient> = load(KEY_REVOKED)

    fun revokedKey(clientId: String): ByteArray? = revoked().firstOrNull { it.clientId == clientId }?.publicKey

    fun client(clientId: String): PairedClient? = clients().firstOrNull { it.clientId == clientId }

    @Synchronized
    fun addClient(client: PairedClient) {
        val added = PairedClient(client.clientId, client.publicKey, client.name, client.addedAt ?: System.currentTimeMillis(), platform = client.platform)
        write(KEY_CLIENTS, clients().filterNot { it.clientId == client.clientId } + added)
        write(KEY_REVOKED, revoked().filterNot { it.clientId == client.clientId })
    }

    @Synchronized
    fun renameClient(clientId: String, name: String) {
        write(KEY_CLIENTS, clients().map { if (it.clientId == clientId) PairedClient(it.clientId, it.publicKey, name, it.addedAt, platform = it.platform) else it })
    }

    @Synchronized
    fun removeClient(clientId: String) {
        val removed = clients().filter { it.clientId == clientId }
        write(KEY_CLIENTS, clients().filterNot { it.clientId == clientId })
        write(KEY_REVOKED, (revoked().filterNot { it.clientId == clientId } + removed).takeLast(REVOKED_MAX))
        prefs.edit().remove(seqKey(clientId)).remove(usedKey(clientId)).apply()
    }

    fun markUsed(clientId: String) {
        prefs.edit().putLong(usedKey(clientId), System.currentTimeMillis()).apply()
    }

    override fun publicKey(clientId: String): ByteArray? = client(clientId)?.publicKey

    override fun last(clientId: String): Long? =
        prefs.getLong(seqKey(clientId), -1).takeIf { it >= 0 }

    override fun save(clientId: String, seq: Long) {
        prefs.edit().putLong(seqKey(clientId), seq).commit()
    }

    override var failures: Int
        get() = prefs.getInt(KEY_FAILURES, 0)
        set(value) {
            prefs.edit().putInt(KEY_FAILURES, value).commit()
        }

    override var lastFailure: Long
        get() = prefs.getLong(KEY_LAST_FAILURE, 0)
        set(value) {
            prefs.edit().putLong(KEY_LAST_FAILURE, value).commit()
        }

    override var license: String?
        get() = prefs.getString(KEY_LICENSE, null)
        set(value) {
            prefs.edit().putString(KEY_LICENSE, value).commit()
        }

    var checkoutSession: String?
        get() = prefs.getString(KEY_CHECKOUT, null)
        set(value) {
            prefs.edit().putString(KEY_CHECKOUT, value).commit()
        }

    fun clearAdminPassword() {
        prefs.edit().remove(KEY_ADMIN).remove(KEY_FAILURES).remove(KEY_LAST_FAILURE).commit()
    }

    fun hasAdminPassword(): Boolean = prefs.contains(KEY_ADMIN)

    fun setAdminPassword(password: String) {
        val salt = Crypto.randomBytes(16)
        prefs.edit().putString(KEY_ADMIN, "${B64.encode(salt)}.${B64.encode(hash(password, salt))}").apply()
    }

    fun checkAdminPassword(password: String): Boolean {
        if (password.isEmpty()) return false
        val (salt, expected) = prefs.getString(KEY_ADMIN, null)?.split(".")?.takeIf { it.size == 2 } ?: return false
        return Crypto.constantTimeEquals(hash(password, B64.decode(salt)), B64.decode(expected))
    }

    @Synchronized
    private fun load(key: String): List<PairedClient> {
        val array = JSONArray(prefs.getString(key, "[]"))
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val id = o.getString("id")
            PairedClient(
                id,
                B64.decode(o.getString("pub")),
                o.getString("name"),
                o.optLong("added").takeIf { it > 0 },
                prefs.getLong(usedKey(id), 0).takeIf { it > 0 },
                Platform.of(o.optString("platform")),
            )
        }
    }

    @Synchronized
    private fun write(key: String, clients: List<PairedClient>) {
        val array = JSONArray()
        clients.forEach {
            array.put(
                JSONObject()
                    .put("id", it.clientId)
                    .put("pub", B64.encode(it.publicKey))
                    .put("name", it.name)
                    .put("added", it.addedAt ?: 0)
                    .put("platform", it.platform),
            )
        }
        prefs.edit().putString(key, array.toString()).commit()
    }

    private fun hash(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ROUNDS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun seqKey(clientId: String) = "seq.$clientId"

    private fun usedKey(clientId: String) = "used.$clientId"

    companion object {
        private const val KEY_PRIVATE = "hub.private"
        private const val KEY_HOME = "hub.home"
        private const val KEY_CLIENTS = "clients"
        private const val KEY_REVOKED = "revoked"
        private const val REVOKED_MAX = 20
        private const val KEY_ADMIN = "admin"
        private const val KEY_LICENSE = "license"
        private const val KEY_CHECKOUT = "checkout.session"
        private const val KEY_FAILURES = "admin.failures"
        private const val KEY_LAST_FAILURE = "admin.lastFailure"
        private const val PBKDF2_ROUNDS = 120_000
    }
}
