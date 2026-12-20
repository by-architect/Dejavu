/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import mozilla.components.compose.base.theme.information
import mozilla.components.concept.engine.utils.ABOUT_HOME_URL
import mozilla.components.lib.state.ext.observeAsComposableState
import org.mozilla.fenix.R
import org.mozilla.fenix.components.components
import org.mozilla.fenix.dejavu.discover.Tip
import org.mozilla.fenix.dejavu.discover.TipGesture
import org.mozilla.fenix.dejavu.discover.tipTarget
import org.mozilla.fenix.dejavu.ui.iconPainter

private data class ShownShield(val look: ShieldLook, val marked: Boolean)

/**
 * The shield at the start of the address field, which tells at a glance how the page of the tab with [tabId], the
 * shown one when `null`, is protected (#327), see [ShieldLook]. Tapping it does [onClick], which opens the site's
 * shield with the connection, the trackers, uBlock Origin, secure DNS and the permissions of the site. A dot marks it
 * when the site's permissions were changed. Nothing shows on the homepage.
 */
@Composable
internal fun ShieldButton(tabId: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val store = components.core.store
    val shown by key(tabId) {
        store.observeAsComposableState { state ->
            state.tabOrShown(tabId)?.takeUnless { it.content.url.isBlank() || it.content.url == ABOUT_HOME_URL }
                ?.let { tab ->
                    ShownShield(
                        look = shieldLookOf(pageKindOf(tab.content.url, tab.content.securityInfo), tab.blocksTrackers),
                        marked = tab.content.permissionHighlights.permissionsChanged,
                    )
                }
        }
    }
    val shield = shown ?: return
    val label = stringResource(R.string.dejavu_shield)
    val state = stringResource(shield.look.description)
    val tint = if (shield.look == ShieldLook.NOT_SECURE) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val dot = MaterialTheme.colorScheme.information
    val halo = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .tipTarget(
                Tip.SITE_SHIELD,
                TipGesture.Tap,
                enabled = tabId == null && shield.look != ShieldLook.NEUTRAL && shield.look != ShieldLook.LOCAL_FILE,
                drawsItself = true,
            )
            .clip(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (state == label) label else "$label. $state" },
    ) {
        Icon(
            painter = iconPainter(shield.look.icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(SHIELD_ICON_SIZE)
                .drawWithContent {
                    drawContent()
                    if (shield.marked) {
                        val center = Offset(size.width - DOT_INSET.toPx(), DOT_INSET.toPx())
                        drawCircle(halo, (DOT_RADIUS + DOT_HALO).toPx(), center)
                        drawCircle(dot, DOT_RADIUS.toPx(), center)
                    }
                },
        )
    }
}

private val SHIELD_ICON_SIZE = 22.dp
private val DOT_RADIUS = 3.5.dp
private val DOT_HALO = 1.5.dp
private val DOT_INSET = 2.dp
