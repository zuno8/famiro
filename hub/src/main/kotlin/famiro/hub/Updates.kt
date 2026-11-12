package famiro.hub

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import famiro.core.Version
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val apk: String)

class Updates(private val context: Context, private val url: String) {
    private val _available = MutableStateFlow<Release?>(null)
    val available: StateFlow<Release?> = _available

    suspend fun check() {
        if (url.isEmpty()) return
        val latest = withContext(Dispatchers.IO) {
            try {
                val json = JSONObject(open(url).inputStream.bufferedReader().use { it.readText() })
                val assets = json.getJSONArray("assets")
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { it.getString("name").endsWith(".apk") }
                    ?.getString("browser_download_url")
                apk?.let { Release(json.getString("tag_name").removePrefix("v"), it) }
            } catch (e: IOException) {
                null
            } catch (e: JSONException) {
                null
            }
        }
        _available.value = latest?.takeIf { Version.newer(it.version, BuildConfig.VERSION_NAME) }
    }

    suspend fun install(): Boolean {
        val release = _available.value ?: return false
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        return withContext(Dispatchers.IO) {
            try {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(context.packageName)
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    open(release.apk).inputStream.use { input ->
                        session.openWrite("hub.apk", 0, -1).use { output -> input.copyTo(output) }
                    }
                    val intent = Intent(context, UpdateReceiver::class.java)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
                }
                true
            } catch (e: IOException) {
                false
            }
        }
    }

    private fun open(address: String): HttpURLConnection =
        (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
        }

    companion object {
        private const val TIMEOUT_MS = 30_000
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        @Suppress("DEPRECATION")
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
