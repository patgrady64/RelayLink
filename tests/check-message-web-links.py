"""Source-level integration regression checks; real link gestures are device tests."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/pgdevhouse/callerlens'
ui = (base / 'MessagesScreen.kt').read_text()
org = (base / 'ConversationOrganizationUI.kt').read_text()
links = (base / 'messaging/MessageWebLinks.kt').read_text()
checks = {
    'Native Android web matcher operates on original message text': 'SpannableString(body)' in links and 'Linkify.addLinks(text, Linkify.WEB_URLS)' in links,
    'Only recognized web link character ranges are annotated': 'getSpanStart(span)' in links and 'getSpanEnd(span)' in links and 'addLink(' in org and 'start = link.start' in org and 'end = link.end' in org,
    'HTTP and HTTPS only, with nonempty host': 'uri.takeIf { it.scheme in setOf("http", "https") && !it.host.isNullOrBlank() }' in links,
    'Bare detected domains prefer HTTPS; email and non-web paths excluded': '"https://$visible"' in links and 'body[start - 1] in "@/"' in links,
    'Balanced closing delimiters and query punctuation retained': 'visible.count { it == last } > visible.count { it == opening }' in links and '!hasQueryOrFragment' in links,
    'Links underlined without replacing palette foreground': 'TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))' in org,
    'Browser intent launched from link interaction listener only': 'linkInteractionListener = LinkInteractionListener { onWebLink(link.url) }' in org and 'openMessageWebLink(context, url)' in ui and 'Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)' in links,
    'Chrome explicitly targeted even when another app is default': 'intent.setPackage(packageName)' in links and 'launch("com.android.chrome")' in links,
    'Chrome failure attempts fallback and no browser shows toast': '!launch("com.android.chrome") && !launch(null)' in links and 'ActivityNotFoundException' in links and 'SecurityException' in links and 'No browser available' in links,
    'Both SMS and MMS text use linked selectable renderer': 'SelectableMessageText(message.body' in ui and 'SelectableMessageText(part.bytes.toString(Charsets.UTF_8), query = query, linksEnabled = linksEnabled)' in ui,
    'Selection and management mode do not activate links': ui.count('linksEnabled = selectedKeys.isEmpty() && !managementBusy') == 2 and 'onWebLink = if (linksEnabled) openLink else null' in ui,
    'Long-press selection, text sizing and search highlights remain in place': 'SelectionContainer {' in ui and 'style = messageBodyStyle()' in ui and 'searchMatchRanges(value, query)' in org,
    'Inbox and search previews do not intercept opening conversation': 'Text(highlightedMessage(value, query), modifier = modifier' in org,
    'No new manifest permission or browser dependency needed': 'com.android.chrome' not in (root / 'app/src/main/AndroidManifest.xml').read_text() and 'androidx.browser' not in (root / 'app/build.gradle.kts').read_text(),
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} message web-link source checks passed')
