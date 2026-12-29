/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.browser.PageZoom

@Composable
internal fun PageZoomRow(zoom: PageZoom, tab: TabSessionState, store: BrowserStore) {
    val initial = zoom.percent(tab) ?: return
    var percent by remember(tab.id, tab.content.url, initial) { mutableIntStateOf(initial) }
    val label = stringResource(R.string.dejavu_menu_page_zoom)
    val reset = stringResource(R.string.menu_customize_reset_dialog_reset)
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { NumberFormat.getPercentInstance(locale) }
    fun format(value: Int) = formatter.format(value.toDouble() / PageZoom.DEFAULT)
    fun change(value: Int) {
        zoom.set(store.state, tab, value)
        percent = value
    }

    val index = PageZoom.LEVELS.indexOf(percent)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
                .padding(start = 12.dp, end = 4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        ZoomButton("−", PageZoom.LEVELS.getOrNull(index - 1), label, ::format, ::change)
        TextButton(onClick = { change(PageZoom.DEFAULT) }) {
            Text(
                format(percent),
                modifier = Modifier.clearAndSetSemantics { contentDescription = "${format(percent)}, $reset" },
            )
        }
        ZoomButton("+", PageZoom.LEVELS.getOrNull(index + 1), label, ::format, ::change)
    }
}

@Composable
private fun ZoomButton(symbol: String, target: Int?, label: String, format: (Int) -> String, change: (Int) -> Unit) {
    IconButton(onClick = { target?.let(change) }, enabled = target != null) {
        Text(
            symbol,
            style = MaterialTheme.typography.titleLarge,
            modifier =
                Modifier.clearAndSetSemantics {
                    contentDescription = if (target == null) "$label $symbol" else "$label $symbol ${format(target)}"
                },
        )
    }
}
