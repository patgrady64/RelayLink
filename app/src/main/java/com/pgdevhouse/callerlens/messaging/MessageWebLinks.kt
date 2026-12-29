package com.pgdevhouse.callerlens.messaging

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.widget.Toast

internal data class MessageWebLink(val start: Int, val end: Int, val url: String)

/** Detect links locally using Android's web URL matcher, not a network lookup. */
internal fun messageWebLinks(body: String): List<MessageWebLink> {
    val text = SpannableString(body)
    Linkify.addLinks(text, Linkify.WEB_URLS)
    return text.getSpans(0, text.length, URLSpan::class.java).mapNotNull { span ->
        val start = text.getSpanStart(span)
        val end = text.getSpanEnd(span)
        if (start < 0 || end <= start || end > body.length) return@mapNotNull null

        // Don't turn an email address or the tail of another URI scheme into a web link.
        if (start > 0 && body[start - 1] in "@/") return@mapNotNull null
        var visible = body.substring(start, end)
        // Keep balanced delimiters (e.g. Wikipedia article URLs), not surrounding prose.
        // Don't shorten signed/query/fragment URLs just because they end in punctuation.
        val hasQueryOrFragment = '?' in visible || '#' in visible
        while (visible.isNotEmpty()) {
            val last = visible.last()
            val opening = when (last) {
                ')' -> '('
                ']' -> '['
                '}' -> '{'
                else -> null
            }
            if ((!hasQueryOrFragment && last in ".,!;:\"'") || (opening != null &&
                visible.count { it == last } > visible.count { it == opening })) {
                visible = visible.dropLast(1)
            } else break
        }
        if (visible.isEmpty()) return@mapNotNull null

        val url = when {
            visible.startsWith("https://", ignoreCase = true) ||
                visible.startsWith("http://", ignoreCase = true) -> visible
            span.url.startsWith("http://", ignoreCase = true) ||
                span.url.startsWith("https://", ignoreCase = true) -> "https://$visible"
            else -> return@mapNotNull null
        }
        val uri = webUri(url) ?: return@mapNotNull null
        MessageWebLink(start, start + visible.length, uri.toString())
    }.sortedBy { it.start }
}

private fun webUri(url: String): Uri? {
    val uri = Uri.parse(url).normalizeScheme()
    return uri.takeIf { it.scheme in setOf("http", "https") && !it.host.isNullOrBlank() }
}

/** Only a deliberate tap calls this. Prefer Chrome even when another app is the default. */
internal fun openMessageWebLink(context: Context, url: String) {
    val uri = webUri(url) ?: return
    fun launch(packageName: String?): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        if (packageName != null) intent.setPackage(packageName)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
    if (!launch("com.android.chrome") && !launch(null)) {
        Toast.makeText(context, "No browser available to open this link", Toast.LENGTH_SHORT).show()
    }
}
