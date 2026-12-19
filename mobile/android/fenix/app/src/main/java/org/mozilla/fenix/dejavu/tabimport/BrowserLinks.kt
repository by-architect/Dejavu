/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import java.io.InputStream
import java.net.IDN
import java.net.URI
import mozilla.components.support.base.utils.MAX_URI_LENGTH
import org.jsoup.Jsoup
import org.mozilla.fenix.dejavu.backup.BackupZip
import org.mozilla.fenix.dejavu.workspaces.pageKey

internal data class BrowserLink(val url: String, val title: String)

/** Links copied or shared from a tab picker, or saved in a text list or an HTML bookmarks export. */
internal object BrowserLinks {
    private const val MAX_BYTES = 8L * 1024 * 1024
    private const val MAX_TITLE = 512
    private const val MAX_PORT = 65535
    private val webLink = Regex("""(?:^|[\s(<"])(https?://[^\s<>"]+)""", RegexOption.IGNORE_CASE)

    fun fromFile(input: InputStream): List<BrowserLink>? {
        val bytes = BackupZip.readLimited(input, MAX_BYTES) ?: return null
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        if (!text.startsWith('<') || webLink.matchesAt(text, 0)) return fromText(text)
        return Jsoup.parse(text).select("a[href]").asSequence()
            .mapNotNull { link(it.attr("href").trim(), it.text()) }
            .distinctBy { pageKey(it.url) }
            .toList()
    }

    fun fromText(text: String): List<BrowserLink> = webLink.findAll(text)
        .mapNotNull { match ->
            val url = match.groupValues[1].trimEnd(',', '.', ';')
            link(if (match.value.startsWith('(')) url.removeSuffix(")") else url, "")
        }
        .distinctBy { pageKey(it.url) }
        .toList()

    private fun link(url: String, title: String): BrowserLink? {
        if (url.length > MAX_URI_LENGTH) return null
        val parsed = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority = parsed.rawAuthority ?: return null
        val suffix = url.substringAfter("://").removePrefix(authority)
        val uri = if (authority.any { it > '\u007f' }) {
            runCatching {
                val host = authority.substringBefore(':')
                val ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
                URI("$scheme://$ascii" + authority.removePrefix(host) + suffix)
            }.getOrNull() ?: return null
        } else {
            parsed
        }
        if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.port > MAX_PORT) return null
        val address = "$scheme://" + uri.rawAuthority.lowercase() + suffix
        return BrowserLink(address, title.trim().take(MAX_TITLE).ifBlank { uri.host.lowercase() })
    }
}
