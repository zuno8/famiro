package famiro.hub

import android.content.Context
import android.content.SharedPreferences
import famiro.core.Allowlist
import famiro.core.B64
import famiro.core.Crypto
import famiro.core.KeyPair
import famiro.core.LicenseStore
import famiro.core.PairedClient
import famiro.core.Pairing
import famiro.core.Platform
import famiro.core.SeqStore
import org.json.JSONArray
import org.json.JSONObject

class HubStore(context: Context, account: String) : SeqStore, Allowlist, LicenseStore {
    private val prefs = adopt(context, account)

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

    var registered: Boolean
        get() = prefs.getBoolean(KEY_REGISTERED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_REGISTERED, value).commit()
        }

    var checkoutStartedAt: Long
        get() = prefs.getLong(KEY_CHECKOUT_AT, 0)
        set(value) {
            prefs.edit().putLong(KEY_CHECKOUT_AT, value).commit()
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

    private fun seqKey(clientId: String) = "seq.$clientId"

    private fun usedKey(clientId: String) = "used.$clientId"

    companion object {
        private const val LEGACY = "famiro"

        private fun name(account: String) = "famiro.account.$account"

        fun forget(context: Context, account: String) {
            context.deleteSharedPreferences(name(account))
        }

        @Synchronized
        private fun adopt(context: Context, account: String): SharedPreferences {
            val prefs = context.getSharedPreferences(name(account), Context.MODE_PRIVATE)
            val legacy = context.getSharedPreferences(LEGACY, Context.MODE_PRIVATE)
            if (legacy.contains(KEY_HOME) && prefs.all.isEmpty()) {
                val copy = prefs.edit()
                legacy.all.forEach { (key, value) ->
                    when (value) {
                        is String -> copy.putString(key, value)
                        is Long -> copy.putLong(key, value)
                        is Int -> copy.putInt(key, value)
                        is Boolean -> copy.putBoolean(key, value)
                        is Float -> copy.putFloat(key, value)
                    }
                }
                copy.commit()
                legacy.edit().clear().commit()
            }
            return prefs
        }

        private const val KEY_PRIVATE = "hub.private"
        private const val KEY_HOME = "hub.home"
        private const val KEY_CLIENTS = "clients"
        private const val KEY_REVOKED = "revoked"
        private const val REVOKED_MAX = 20
        private const val KEY_LICENSE = "license"
        private const val KEY_CHECKOUT = "checkout.session"
        private const val KEY_CHECKOUT_AT = "checkout.startedAt"
        private const val KEY_REGISTERED = "relay.registered"
    }
}
