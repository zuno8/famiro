package famiro.ui

import java.util.Locale

object Site {
    private const val BASE = "https://famiro.sugulabs.com"

    private val prefix: String get() = if (Locale.getDefault().language == "ja") "$BASE/ja" else BASE

    val terms: String get() = "$prefix/terms"

    val privacy: String get() = "$prefix/privacy"
}
