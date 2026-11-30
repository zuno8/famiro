package famiro.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** The bot check famiro-api asks for: the site's Turnstile page in a WebView, handing its token back. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TurnstileDialog(pageUrl: String, onToken: (String) -> Unit, onDismiss: () -> Unit, buttons: @Composable RowScope.() -> Unit) {
    FamiroDialog(onDismiss = onDismiss, buttons = buttons) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    setBackgroundColor(0)
                    val main = Handler(Looper.getMainLooper())
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun token(value: String) {
                                main.post { onToken(value) }
                            }
                        },
                        "FamiroTurnstile",
                    )
                    loadUrl(pageUrl)
                }
            },
            modifier = Modifier.fillMaxWidth().height(80.dp),
        )
    }
}

/** The Turnstile page on the site that serves famiro-api: the API base without its /api. */
fun turnstilePage(apiBase: String, siteKey: String): String = "${apiBase.removeSuffix("/api")}/turnstile.html?k=$siteKey"
