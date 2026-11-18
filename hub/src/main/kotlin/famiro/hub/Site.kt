package famiro.hub

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import java.util.Locale

object Site {
    private const val BASE = "https://famiro.sugulabs.com"

    private val prefix: String get() = if (Locale.getDefault().language == "ja") "$BASE/ja" else BASE

    val terms: String get() = "$prefix/terms"

    val privacy: String get() = "$prefix/privacy"
}

@Composable
fun legalLinks(template: Int, color: Color, linked: Boolean = true): AnnotatedString {
    val text = stringResource(template, LINK_TERMS, LINK_PRIVACY)
    val links = listOf(
        LINK_TERMS to (stringResource(R.string.terms).replace(' ', NO_BREAK) to Site.terms),
        LINK_PRIVACY to (stringResource(R.string.privacy).replace(' ', NO_BREAK) to Site.privacy),
    )
    val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
    return buildAnnotatedString {
        var rest = text
        while (rest.isNotEmpty()) {
            val next = links.mapNotNull { (marker, link) -> rest.indexOf(marker).takeIf { it >= 0 }?.let { Triple(it, marker, link) } }.minByOrNull { it.first }
            if (next == null) {
                append(rest)
                break
            }
            val (at, marker, link) = next
            append(rest.substring(0, at))
            if (linked) withLink(LinkAnnotation.Url(link.second, style)) { append(link.first) } else append(link.first)
            rest = rest.substring(at + marker.length)
        }
    }
}

private const val NO_BREAK = '\u00A0'
private const val LINK_TERMS = "\u0000terms\u0000"
private const val LINK_PRIVACY = "\u0000privacy\u0000"
