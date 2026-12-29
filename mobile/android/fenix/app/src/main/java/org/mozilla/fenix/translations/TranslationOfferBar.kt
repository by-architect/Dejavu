/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.translations

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.lib.state.ext.observeAsComposableState
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.TranslationOffer
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.ui.iconPainter
import org.mozilla.fenix.utils.Settings

@Composable
internal fun TranslationOfferBar(
    page: TranslationOffer,
    browserStore: BrowserStore,
    settings: Settings,
    onExpand: () -> Unit,
    onClose: () -> Unit,
) {
    val store =
        remember(page) {
            TranslationsDialogStore(
                TranslationsDialogState(),
                listOf(TranslationsDialogMiddleware(browserStore, settings, page.tabId)),
            )
        }
    val state by store.observeAsComposableState { it }
    val translate = rememberTranslationRequest(store, page.tabId, isCurrent = { page.isCurrent(browserStore.state) })
    TranslationOfferBar(
        state = state,
        onTranslate = translate,
        onExpand = { if (page.isCurrent(browserStore.state)) onExpand() },
        onClose = onClose,
    )
}

@Composable
internal fun TranslationOfferBar(
    state: TranslationsDialogState,
    onTranslate: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 2.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier.weight(1f)
                        .heightIn(min = 48.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.translation_toolbar_expand_action),
                            onClick = onExpand,
                        )
                        .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.translations_bottom_sheet_title),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val from = state.initialFrom?.localizedDisplayName
                    val to = state.initialTo?.localizedDisplayName
                    if (from != null && to != null) {
                        LanguagePair(from, to)
                    }
                }
                Icon(
                    painter = iconPainter(iconsR.drawable.mozac_ic_chevron_up_20),
                    contentDescription = null,
                )
            }
            if (state.isTranslationInProgress) {
                DownloadIndicator(
                    text = stringResource(R.string.translations_bottom_sheet_translating_in_progress),
                    contentDescription =
                        stringResource(R.string.translations_bottom_sheet_translating_in_progress_content_description),
                    modifier = Modifier.widthIn(max = 144.dp),
                    icon = iconPainter(iconsR.drawable.mozac_ic_sync_24),
                )
            } else {
                DejavuDialogButton(
                    text = stringResource(R.string.translations_bottom_sheet_positive_button),
                    onClick =
                        if (state.error == null && state.positiveButtonType == PositiveButtonType.Enabled) onTranslate
                        else onExpand,
                    style = DejavuButtonStyle.Primary,
                    modifier = Modifier.widthIn(max = 144.dp),
                )
            }
            TranslationCloseButton(onClose)
        }
    }
}

@Composable
private fun LanguagePair(from: String, to: String) {
    val style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(from, Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(
            painter = iconPainter(iconsR.drawable.mozac_ic_forward_24),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(to, Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
