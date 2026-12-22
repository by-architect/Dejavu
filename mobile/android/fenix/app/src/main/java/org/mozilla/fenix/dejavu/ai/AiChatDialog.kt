/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.home.BarIconButton
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton
import org.mozilla.fenix.ext.components

@Composable
internal fun AiChatDialog(onClose: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val profiles = remember { AiConnections(app) }
    val client = remember { AiClient(app.components.core.client) }
    val organizer = remember { AiOrganizer(app) }
    var saved by remember { mutableStateOf<List<AiConnection>?>(null) }
    var editing by remember { mutableStateOf(false) }
    var backups by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            saved = profiles.load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = true
        }
    }
    fun back() {
        if (applying) return
        if (editing) editing = false else onClose()
    }

    Dialog(
        onDismissRequest = ::back,
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight().imePadding(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = ::back, enabled = !applying) { Text(stringResource(R.string.dejavu_back)) }
                    Text(
                        stringResource(if (editing) R.string.dejavu_ai_connections else R.string.dejavu_ai_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (!editing && !applying) {
                        BarIconButton(
                            icon = R.drawable.dejavu_ic_history_24,
                            contentDescription = stringResource(R.string.dejavu_ai_backups),
                            onClick = { backups = true },
                        )
                    }
                }
                HorizontalDivider()
                val entries = saved
                when {
                    error -> Text(stringResource(R.string.dejavu_ai_storage_failed), Modifier.padding(16.dp))
                    entries == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    editing -> AiConnectionEditor(entries, client, profiles) {
                        saved = it
                        editing = false
                    }
                    entries.isEmpty() -> AiWelcome { editing = true }
                    else -> AiConversation(
                        connection = entries.first(),
                        client = client,
                        organizer = organizer,
                        onEdit = { editing = true },
                        applying = applying,
                        setApplying = { applying = it },
                    )
                }
            }
        }
        if (backups) AiBackupDialog(onClose = { backups = false }, onRestored = onClose)
    }
}

@Composable
private fun AiWelcome(onConnect: () -> Unit) {
    LazyColumn(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { Text(stringResource(R.string.dejavu_ai_intro), style = MaterialTheme.typography.headlineSmall) }
        item { Text(stringResource(R.string.dejavu_ai_examples)) }
        item { Text(stringResource(R.string.dejavu_ai_privacy), style = MaterialTheme.typography.bodyMedium) }
        item {
            Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.dejavu_ai_connect))
            }
        }
    }
}

@Composable
private fun AiConversation(
    connection: AiConnection,
    client: AiClient,
    organizer: AiOrganizer,
    onEdit: () -> Unit,
    applying: Boolean,
    setApplying: (Boolean) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val scroll = rememberLazyListState()
    var prompt by remember { mutableStateOf("") }
    var turns by remember { mutableStateOf(emptyList<AiTurn>()) }
    var proposal by remember { mutableStateOf<AiPlan?>(null) }
    var requesting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = !requesting && !applying
    fun outcome(message: String) {
        val turn = turns.last()
        turns = turns.dropLast(1) + turn.copy(reply = turn.reply + "\n\n" + message)
        proposal = null
    }

    fun send() {
        val input = prompt.trim()
        if (!ready || input.isEmpty()) return
        focus.clearFocus()
        requesting = true
        error = null
        scope.launch {
            try {
                val context = organizer.context()
                val (reply, plan) = withContext(Dispatchers.Default) {
                    val reply = client.chat(connection, context, turns, input)
                    reply to AiPreview(context, app::getString).plan(reply.actions)
                }
                turns = turns + AiTurn(input, reply.message)
                prompt = ""
                proposal = plan
                if (plan == null) outcome(app.getString(R.string.dejavu_ai_no_change))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if (failure is AiHttpError) {
                    app.getString(R.string.dejavu_ai_http_error, failure.status)
                } else app.getString(R.string.dejavu_ai_request_failed)
            } finally {
                requesting = false
            }
        }
    }
    LaunchedEffect(turns) {
        if (turns.isNotEmpty()) scroll.animateScrollToItem(turns.lastIndex)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedButton(onClick = onEdit, enabled = ready, modifier = Modifier.fillMaxWidth()) {
            Text(
                "${connection.provider.label} · ${connection.model}  ▾",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = scroll,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (turns.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.dejavu_ai_privacy),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                for (example in listOf(R.string.dejavu_ai_shop, R.string.dejavu_ai_unused, R.string.dejavu_ai_share)) {
                    item {
                        OutlinedButton(onClick = { prompt = app.getString(example) }, enabled = ready) {
                            Text(stringResource(example))
                        }
                    }
                }
            }
            items(turns) { turn ->
                Column(Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.align(Alignment.End).padding(start = 32.dp),
                    ) {
                        Text(turn.prompt, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    }
                    SelectionContainer { Text(turn.reply, Modifier.padding(vertical = 12.dp)) }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { if (it.length <= 4000) prompt = it },
                label = { Text(stringResource(R.string.dejavu_ai_ask)) },
                modifier = Modifier.weight(1f),
                enabled = ready,
                maxLines = 4,
            )
            Button(onClick = ::send, enabled = ready && prompt.isNotBlank()) {
                Text(stringResource(R.string.dejavu_ai_send))
            }
        }
    }
    proposal?.let { plan ->
        fun cancel() = outcome(app.getString(R.string.dejavu_ai_cancelled))
        DejavuDialog(
            title = stringResource(R.string.dejavu_ai_review),
            onDismissRequest = ::cancel,
            buttons = {
                DejavuDialogButton(stringResource(R.string.dejavu_cancel), ::cancel)
                DejavuDialogButton(
                    text = stringResource(R.string.dejavu_ai_apply),
                    style = DejavuButtonStyle.Primary,
                    onClick = {
                        val input = turns.last().prompt
                        proposal = null
                        setApplying(true)
                        scope.launch {
                            try {
                                organizer.apply(input, plan)
                                outcome(app.getString(R.string.dejavu_ai_applied))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                outcome(app.getString(R.string.dejavu_ai_apply_failed))
                            } finally {
                                setApplying(false)
                            }
                        }
                    },
                )
            },
        ) {
            Text(turns.last().prompt, style = MaterialTheme.typography.titleSmall)
            Text(plan.changes, modifier = Modifier.padding(vertical = 12.dp))
            Text(stringResource(R.string.dejavu_ai_review_note), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
