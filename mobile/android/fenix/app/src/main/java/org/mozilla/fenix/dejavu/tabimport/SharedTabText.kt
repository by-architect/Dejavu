/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.content.ClipData
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import java.io.InputStream
import mozilla.components.support.utils.toSafeIntent

internal fun Intent.sharedTabText(): String {
    val safe = toSafeIntent()
    val text = when (action) {
        Intent.ACTION_SEND -> safe.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        Intent.ACTION_SEND_MULTIPLE -> safe.getStringArrayListExtra(Intent.EXTRA_TEXT)?.joinToString("\n")
        else -> return ""
    }
    return text ?: clipData.linksText()
}

internal fun Intent.pickedTabLinks(openList: (Uri) -> InputStream?): List<BrowserLink>? {
    val text = toSafeIntent().getCharSequenceExtra(Intent.EXTRA_TEXT)
    val links = BrowserLinks.fromText(listOfNotNull(dataString, text, clipData.linksText()).joinToString("\n"))
    if (links.isNotEmpty()) return links

    val uri = data ?: clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
    if (uri?.scheme != ContentResolver.SCHEME_CONTENT) return emptyList()
    if (flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) return null
    return openList(uri)?.use(BrowserLinks::fromFile)
}

internal fun ClipData?.linksText(): String = if (this == null) {
    ""
} else {
    (0 until itemCount).joinToString("\n") { index ->
        val item = getItemAt(index)
        (item.text ?: item.uri)?.toString().orEmpty()
    }
}
