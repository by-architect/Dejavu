/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.home

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mozilla.components.browser.icons.Icon.Source
import mozilla.components.browser.icons.compose.IconLoaderState
import mozilla.components.browser.icons.compose.Placeholder
import mozilla.components.browser.icons.compose.WithIcon
import mozilla.components.compose.base.utils.inComposePreview
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.components.components
import org.mozilla.fenix.dejavu.ui.iconPainter

/** The spinner's size, of the icon it stands in for. */
private const val LOADING_SCALE = 0.7f
private val LOADING_STROKE = 2.dp

/**
 * The icon of the site at [url], round. An icon the icon cache does not have yet, as for tabs synced from other devices
 * or imported that never loaded here, is fetched from the site while a spinner stands in for it, see [MissingIcons];
 * a globe stands in for a site without one, instead of a made up letter. The icon of a private tab is its own [icon]
 * when it has one, or else loaded like private browsing does ([isPrivate]): never with the cookies of normal browsing,
 * never kept on disk, and never fetched by itself.
 */
@Composable
internal fun SiteIcon(
    url: String,
    size: Dp,
    modifier: Modifier = Modifier,
    isPrivate: Boolean = false,
    icon: Bitmap? = null,
) {
    when {
        icon != null -> {
            val bitmap = remember(icon) { icon.asImageBitmap() }
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier.size(size).clip(CircleShape),
            )
        }
        inComposePreview -> DefaultSiteIcon(size, modifier)
        else -> CachedSiteIcon(url, size, modifier, isPrivate)
    }
}

/** The icon of the site at [url] from the icon cache, fetched from the site first when it has none there. */
@Composable
private fun CachedSiteIcon(url: String, size: Dp, modifier: Modifier, isPrivate: Boolean) {
    val context = LocalContext.current
    val fetch = remember(url, isPrivate) { if (isPrivate) null else MissingIcons.of(context).stateOf(url) }
    val found by remember(fetch) { derivedStateOf { fetch?.value is IconFetch.Found } }
    // A fetched icon is loaded again, from the icon cache now, while the spinner still stands in for it.
    key(found) {
        components.core.icons.LoadableImage(url = url, isPrivate = isPrivate) {
            Placeholder { if (found) LoadingSiteIcon(size, modifier) else DefaultSiteIcon(size, modifier) }
            WithIcon { loaded -> LoadedSiteIcon(loaded, url, fetch?.takeUnless { found }, size, modifier) }
        }
    }
}

/**
 * The icon [loaded] from the icon cache for the site at [url]. When the cache had none, it is fetched from the site
 * unless [fetch] is `null`, as it is for a private tab, a page not on https or an icon fetched already.
 */
@Composable
private fun LoadedSiteIcon(
    loaded: IconLoaderState.Icon,
    url: String,
    fetch: State<IconFetch>?,
    size: Dp,
    modifier: Modifier,
) {
    when {
        loaded.source != Source.GENERATOR -> Image(
            painter = loaded.painter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape),
        )
        fetch == null -> DefaultSiteIcon(size, modifier)
        else -> MissingSiteIcon(url, fetch, size, modifier)
    }
}

/**
 * Fetches the icon of the site at [url], which the icon cache has none for, see [MissingIcons]: a spinner shows while
 * the site is asked, and a globe when it has none.
 */
@Composable
private fun MissingSiteIcon(url: String, fetch: State<IconFetch>, size: Dp, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedEffect(url) { MissingIcons.of(context).fetch(url) }
    if (fetch.value is IconFetch.Missing) {
        DefaultSiteIcon(size, modifier)
    } else {
        LoadingSiteIcon(size, modifier)
    }
}

@Composable
private fun DefaultSiteIcon(size: Dp, modifier: Modifier) {
    Icon(
        painter = iconPainter(iconsR.drawable.mozac_ic_globe_24),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(size),
    )
}

/** Stands in for the icon of a site while it is fetched from the site, see [MissingIcons]. */
@Composable
private fun LoadingSiteIcon(size: Dp, modifier: Modifier) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size).clearAndSetSemantics {}) {
        CircularProgressIndicator(
            modifier = Modifier.size(size * LOADING_SCALE),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            strokeWidth = LOADING_STROKE,
        )
    }
}
