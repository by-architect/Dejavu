/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.browser.icons.IconRequest
import mozilla.components.concept.engine.manifest.Size
import mozilla.components.concept.fetch.Client
import mozilla.components.concept.fetch.Headers
import mozilla.components.concept.fetch.MutableHeaders
import mozilla.components.concept.fetch.Request
import mozilla.components.concept.fetch.isSuccess
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.MalformedURLException
import java.net.URL
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

private const val HTTPS = "https"
private const val HTTPS_PORT = 443
private const val PAGE_TIMEOUT_SECONDS = 10L
private const val HTML_ACCEPT = "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8"

/** The most of a front page read for its icon links, when its head goes on longer. */
private const val MAX_PAGE_BYTES = 256 * 1024

/** How many of the icons a front page links to are tried, before its /favicon.ico. */
private const val MAX_TRIED_ICONS = 3

/** The longest picture written into a page that is taken as its icon. */
private const val MAX_DATA_ICON_LENGTH = 32 * 1024

private val HEAD_END = Regex("</head|<body", RegexOption.IGNORE_CASE)
private const val HEAD_END_OVERLAP = 5
private val SKIPPED = Regex(
    "<!--.*?-->|<(script|style|template)\\b.*?</\\1\\s*>",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
private val TAG = Regex("""<(link|base)\b((?:[^>"']|"[^"]*"|'[^']*')*)>""", RegexOption.IGNORE_CASE)
private val ATTRIBUTE = Regex("""([^\s"'>/=]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?""")
private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|amp|quot|apos|lt|gt);")
private val NAMED_ENTITIES = mapOf("amp" to '&', "quot" to '"', "apos" to '\'', "lt" to '<', "gt" to '>')
private val SPACES = Regex("\\s+")
private val ICO_TYPES =
    setOf("image/vnd.microsoft.icon", "image/ico", "image/icon", "image/x-icon", "text/ico", "application/ico")

/** Firefox's order of icons, see IconResourceComparator: touch icons, then favicons, the largest of each first. */
private val ICON_ORDER = compareByDescending<IconRequest.Resource> { rankOf(it.type) }
    .thenByDescending { resource -> resource.sizes.maxOfOrNull { it.minLength } ?: 0 }
    .thenByDescending { it.mimeType in ICO_TYPES }
    .thenBy { it.url }

/**
 * The front page of the site the page at [url] is on, which its icon is fetched from, see [MissingIcons]: only for
 * pages on https, as Dejavu never fetches icons over http itself.
 */
internal fun frontPageOf(url: String): String? {
    val address = urlOrNull(null, url) ?: return null
    val host = address.host
    if (!address.protocol.equals(HTTPS, ignoreCase = true) || host.isNullOrEmpty()) return null
    val port = address.port.takeIf { it != -1 && it != HTTPS_PORT }?.let { ":$it" }.orEmpty()
    return "$HTTPS://${host.lowercase()}$port/"
}

/**
 * Finds the icon of the site whose front page is [frontPage] and loads it into the icon cache with [load], which tells
 * whether it loaded: the first one that loads of the icons the front page links to, in the order Firefox picks them,
 * or else the site's /favicon.ico. The front page is asked without cookies, so it is the one anybody gets, and only
 * its start is read, up to where its body starts.
 *
 * @return The icon that loaded, or `null` when none did.
 * @throws java.io.IOException when the site cannot be reached.
 */
internal suspend fun fetchSiteIcon(
    client: Client,
    frontPage: String,
    load: suspend (IconRequest.Resource) -> Boolean,
): IconRequest.Resource? {
    val (pageUrl, html) = withContext(Dispatchers.IO) { readFrontPage(client, frontPage) }
    val linked = iconLinksOf(html, pageUrl).sortedWith(ICON_ORDER).take(MAX_TRIED_ICONS)
    val fallback = listOfNotNull(fallbackIconOf(pageUrl), fallbackIconOf(frontPage)).take(1)
    return (linked + fallback).distinctBy { it.url }.firstOrNull { load(it) }
}

/**
 * The icons the page at [pageUrl] links to in [html], or in the start of it, that Dejavu loads: those on https, and
 * pictures written into the page itself. They are the links Firefox takes icons from when the page loads, resolved
 * like the page resolves them, against its base address.
 */
internal fun iconLinksOf(html: String, pageUrl: String): List<IconRequest.Resource> {
    val page = urlOrNull(null, pageUrl) ?: return emptyList()
    val tags = TAG.findAll(html.replace(SKIPPED, " "))
        .map { it.groupValues[1].lowercase() to attributesOf(it.groupValues[2]) }
        .toList()
    val base = tags.firstNotNullOfOrNull { (name, attributes) -> attributes["href"]?.takeIf { name == "base" } }
        ?.let { urlOrNull(page, it) }
        ?: page
    return tags.mapNotNull { (name, attributes) ->
        val type = iconTypeOf(attributes["rel"])?.takeIf { name == "link" } ?: return@mapNotNull null
        val url = attributes["href"]?.let { iconUrlOf(base, it) } ?: return@mapNotNull null
        IconRequest.Resource(
            url = url,
            type = type,
            sizes = attributes["sizes"].orEmpty().lowercase().split(SPACES).mapNotNull { Size.parse(it) },
            mimeType = attributes["type"]?.trim()?.lowercase()?.ifEmpty { null },
        )
    }.distinctBy { it.url }
}

/** Reads at most [limit] bytes of a page, and stops once its head ended, as the icons it links to are in its head. */
internal fun InputStream.readPageStart(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var tail = ""
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
        val text = tail + String(buffer, 0, count, Charsets.ISO_8859_1)
        if (HEAD_END.containsMatchIn(text)) break
        tail = text.takeLast(HEAD_END_OVERLAP)
    }
    return out.toByteArray()
}

/** The address the page at [url] ended up at after its redirects, and its start, or nothing when it is no page. */
private fun readFrontPage(client: Client, url: String): Pair<String, String> {
    val request = Request(
        url = url,
        headers = MutableHeaders("Accept" to HTML_ACCEPT),
        readTimeout = PAGE_TIMEOUT_SECONDS to TimeUnit.SECONDS,
        cookiePolicy = Request.CookiePolicy.OMIT,
    )
    return client.fetch(request).use { response ->
        val type = response.headers[Headers.Names.CONTENT_TYPE]?.lowercase()
        val html = if (response.isSuccess && (type == null || "html" in type)) {
            String(response.body.useStream { it.readPageStart(MAX_PAGE_BYTES) }, charsetOf(type))
        } else {
            ""
        }
        response.url.ifEmpty { url } to html
    }
}

private fun charsetOf(contentType: String?): Charset {
    val name = contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim()?.trim('"', '\'')
    if (name.isNullOrEmpty()) return Charsets.UTF_8
    return try {
        Charset.forName(name)
    } catch (e: IllegalArgumentException) {
        Charsets.UTF_8
    }
}

private fun fallbackIconOf(pageUrl: String): IconRequest.Resource? =
    urlOrNull(null, pageUrl)
        ?.let { urlOrNull(it, "/favicon.ico") }
        ?.takeIf { it.protocol.equals(HTTPS, ignoreCase = true) }
        ?.let { IconRequest.Resource(url = it.toString(), type = IconRequest.Resource.Type.FAVICON) }

/** The address the icon linked as [href] loads from, or `null` for an icon Dejavu does not load. */
private fun iconUrlOf(base: URL, href: String): String? {
    val link = href.trim()
    if (link.isEmpty()) return null
    if (link.startsWith("data:", ignoreCase = true)) {
        return link.takeIf { it.startsWith("data:image/", ignoreCase = true) && it.length <= MAX_DATA_ICON_LENGTH }
    }
    return urlOrNull(base, link)?.takeIf { it.protocol.equals(HTTPS, ignoreCase = true) }?.toString()
}

private fun iconTypeOf(rel: String?): IconRequest.Resource.Type? {
    val kinds = rel?.lowercase()?.split(SPACES)?.toSet() ?: return null
    return when {
        "apple-touch-icon" in kinds || "apple-touch-icon-precomposed" in kinds ->
            IconRequest.Resource.Type.APPLE_TOUCH_ICON
        "icon" in kinds -> IconRequest.Resource.Type.FAVICON
        "fluid-icon" in kinds -> IconRequest.Resource.Type.FLUID_ICON
        else -> null
    }
}

private fun rankOf(type: IconRequest.Resource.Type): Int = when (type) {
    IconRequest.Resource.Type.APPLE_TOUCH_ICON -> 2
    IconRequest.Resource.Type.FAVICON -> 1
    else -> 0
}

private fun attributesOf(text: String): Map<String, String> {
    val attributes = HashMap<String, String>()
    ATTRIBUTE.findAll(text).forEach { match ->
        val (name, doubleQuoted, singleQuoted, bare) = match.destructured
        attributes.getOrPut(name.lowercase()) { unescape(doubleQuoted.ifEmpty { singleQuoted.ifEmpty { bare } }) }
    }
    return attributes
}

private fun unescape(value: String): String {
    if ('&' !in value) return value
    return ENTITY.replace(value) { match ->
        val name = match.groupValues[1]
        val codePoint = when {
            name.startsWith("#x", ignoreCase = true) -> name.substring(2).toInt(radix = 16)
            name.startsWith("#") -> name.substring(1).toInt()
            else -> NAMED_ENTITIES.getValue(name).code
        }
        if (Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint)) else match.value
    }
}

private fun urlOrNull(base: URL?, spec: String): URL? = try {
    URL(base, spec.trim())
} catch (e: MalformedURLException) {
    null
}
