/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.tabimport

import android.os.StrictMode
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mozilla.components.ui.icons.R as iconsR
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.settings.DejavuSettings
import org.mozilla.fenix.dejavu.settings.SettingsChoiceRow
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.dejavu.workspaces.MAX_ESSENTIALS
import org.mozilla.fenix.dejavu.workspaces.WorkspaceLock
import org.mozilla.fenix.dejavu.workspaces.WorkspaceRepository
import org.mozilla.fenix.ext.components

@Composable
internal fun BrowserImportDialog(links: List<BrowserLink>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val (repository, settings) = remember {
        context.components.strictMode.allowViolation(StrictMode::allowThreadDiskReads) {
            WorkspaceRepository.get(context) to DejavuSettings.get(context)
        }
    }
    val state by repository.state.collectAsState()
    val perContainer by settings.essentialsPerContainer.collectAsState()
    val showEssentials by settings.essentialsShown.collectAsState()
    val unlocked by WorkspaceLock.unlocked.collectAsState()
    val plan = remember(state, perContainer, unlocked) { BrowserTabImport.prepare(state, perContainer, unlocked) }
    val available = remember(plan, links) { plan?.newLinks(links).orEmpty() }
    if (plan == null || available.isEmpty()) {
        val message = when {
            links.isEmpty() -> R.string.dejavu_browser_import_empty
            plan == null -> R.string.dejavu_browser_import_workspace
            else -> R.string.dejavu_browser_import_duplicate
        }
        DejavuDialog(
            title = stringResource(R.string.dejavu_browser_import),
            onDismissRequest = onDismiss,
            buttons = { DejavuDialogButton(stringResource(R.string.dejavu_done), onDismiss) },
        ) {
            Text(stringResource(message))
        }
        return
    }

    ImportPreview(available, plan, showEssentials, onDismiss) { chosen, essentials ->
        val count = repository.update<Int?> { current ->
            val target = BrowserTabImport.prepare(
                current,
                settings.essentialsPerContainer.value,
                WorkspaceLock.unlocked.value,
            )
            if (target == null || target.workspace.id != plan.workspace.id) {
                current to null
            } else {
                target.add(chosen, essentials)
            }
        }
        val result = when (count) {
            null -> context.getString(R.string.dejavu_browser_import_workspace)
            0 -> context.getString(R.string.dejavu_browser_import_duplicate)
            else -> context.resources.getQuantityString(R.plurals.dejavu_browser_import_done, count, count)
        }
        Toast.makeText(context, result, Toast.LENGTH_LONG).show()
        onDismiss()
    }
}

@Composable
private fun ImportPreview(
    links: List<BrowserLink>,
    plan: BrowserTabImport,
    showEssentials: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<BrowserLink>, Boolean) -> Unit,
) {
    var excluded by remember { mutableStateOf(emptySet<String>()) }
    var preferEssentials by remember { mutableStateOf(showEssentials) }
    val essentials = preferEssentials && plan.room > 0
    val selected = remember(links, excluded) { links.filterNot { it.url in excluded } }
    DejavuDialog(
        title = stringResource(R.string.dejavu_browser_import),
        icon = iconsR.drawable.mozac_ic_import_data_24,
        onDismissRequest = onDismiss,
        buttons = {
            DejavuDialogButton(stringResource(R.string.dejavu_cancel), onDismiss)
            DejavuDialogButton(
                text = stringResource(R.string.dejavu_sidebery_import_button),
                enabled = selected.isNotEmpty(),
                onClick = { onImport(selected, essentials) },
                style = DejavuButtonStyle.Primary,
            )
        },
    ) {
        Destination(plan, selected.size, essentials) { preferEssentials = it }
        if (essentials && !showEssentials) {
            Text(stringResource(R.string.dejavu_browser_import_hidden))
        }
        if (plan.replacesStarters) {
            Text(stringResource(R.string.dejavu_browser_import_replace), modifier = Modifier.padding(top = 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = pluralStringResource(R.plurals.dejavu_selection_count, selected.size, selected.size),
                modifier = Modifier.weight(1f),
            )
            val all = selected.size == links.size
            TextButton(
                onClick = { excluded = if (all) links.mapTo(mutableSetOf()) { it.url } else emptySet() },
            ) {
                val label = if (all) R.string.dejavu_browser_import_clear else R.string.dejavu_selection_select_all
                Text(stringResource(label))
            }
        }
        LazyColumn(Modifier.heightIn(max = 256.dp)) {
            items(links, key = { it.url }) { link ->
                LinkRow(link, selected = link.url !in excluded) { checked ->
                    excluded = if (checked) excluded - link.url else excluded + link.url
                }
            }
        }
    }
}

@Composable
private fun Destination(plan: BrowserTabImport, count: Int, essentials: Boolean, onChoice: (Boolean) -> Unit) {
    Column(Modifier.selectableGroup()) {
        if (plan.room > 0) {
            SettingsChoiceRow(
                label = stringResource(R.string.dejavu_settings_essentials),
                selected = essentials,
                onClick = { onChoice(true) },
            )
        } else {
            Text(stringResource(R.string.dejavu_essentials_full, MAX_ESSENTIALS))
        }
        SettingsChoiceRow(
            label = stringResource(R.string.dejavu_browser_import_pins, plan.workspace.name),
            selected = !essentials,
            onClick = { onChoice(false) },
        )
    }
    if (essentials && count > plan.room) {
        Text(
            pluralStringResource(R.plurals.dejavu_browser_import_overflow, plan.room, plan.room, plan.workspace.name),
        )
    }
}

@Composable
private fun LinkRow(link: BrowserLink, selected: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Checkbox(checked = selected, onCheckedChange = null)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                text = link.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = link.url, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
