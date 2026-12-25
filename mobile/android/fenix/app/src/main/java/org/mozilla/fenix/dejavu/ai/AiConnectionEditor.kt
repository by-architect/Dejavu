/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package org.mozilla.fenix.dejavu.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mozilla.fenix.R
import org.mozilla.fenix.dejavu.ui.DejavuButtonStyle
import org.mozilla.fenix.dejavu.ui.DejavuDialog
import org.mozilla.fenix.dejavu.ui.DejavuDialogButton

@Composable
internal fun AiConnectionEditor(
    saved: List<AiConnection>,
    client: AiClient,
    storage: AiConnections,
    onSave: (List<AiConnection>) -> Unit,
) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf(saved.firstOrNull() ?: AiConnection(AiProvider.OPENAI)) }
    var choosing by remember { mutableStateOf(false) }
    var oauth by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf<DeviceLogin?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val provider = profile.provider
    val valid = runCatching { profile.validate() }.isSuccess
    val others = saved.filterNot { it.id == profile.id }

    fun edit(value: AiConnection) {
        profile = value
        status = null
    }

    fun perform(failure: Int, work: suspend () -> Unit) {
        busy = true
        status = null
        scope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = if (error is AiHttpError) {
                    context.getString(R.string.dejavu_ai_http_error, error.status)
                } else context.getString(failure)
            } finally {
                busy = false
                login = null
            }
        }
    }

    fun save(profiles: List<AiConnection>) = perform(R.string.dejavu_ai_storage_failed) {
        storage.save(profiles)
        onSave(profiles)
    }

    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (saved.isNotEmpty()) {
            Text(stringResource(R.string.dejavu_ai_saved), style = MaterialTheme.typography.titleSmall)
            for (entry in saved) {
                TextButton(
                    onClick = {
                        oauth = false
                        edit(entry)
                    },
                    enabled = !busy,
                ) { Text("${entry.provider.label} · ${entry.model}") }
            }
            TextButton(
                enabled = !busy,
                onClick = {
                    oauth = false
                    edit(AiConnection(AiProvider.OPENAI))
                },
            ) { Text(stringResource(R.string.dejavu_ai_connect)) }
        }
        Box {
            OutlinedButton(onClick = { choosing = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(provider.label + "  ▾")
            }
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                for (choice in AiProvider.entries) {
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        onClick = {
                            choosing = false
                            oauth = false
                            if (choice != provider) edit(AiConnection(choice))
                        },
                    )
                }
            }
        }
        if (provider.editable) {
            val proxy = provider == AiProvider.PROXY
            val label = if (proxy) R.string.dejavu_ai_proxy_endpoint else R.string.dejavu_ai_endpoint
            val note = if (proxy) R.string.dejavu_ai_proxy_note else R.string.dejavu_ai_url_note
            Field(label, profile.endpoint, !busy) { edit(profile.changeEndpoint(it.trim())) }
            Text(stringResource(note), style = MaterialTheme.typography.bodySmall)
            if (profile.endpoint.startsWith("http://")) {
                Text(stringResource(R.string.dejavu_ai_local_warning), color = MaterialTheme.colorScheme.error)
            }
        } else {
            Text(profile.endpoint, style = MaterialTheme.typography.bodySmall)
        }
        Field(R.string.dejavu_ai_model, profile.model, !busy) { edit(profile.copy(model = it.trim())) }
        Field(R.string.dejavu_ai_key, profile.key, !busy, secret = true) { edit(profile.copy(key = it.trim())) }
        Text(stringResource(R.string.dejavu_ai_credentials), style = MaterialTheme.typography.bodySmall)
        if (provider.deviceLogin) {
            TextButton(onClick = { oauth = !oauth }, enabled = !busy) { Text(stringResource(R.string.dejavu_ai_oauth)) }
            if (oauth) {
                Text(stringResource(R.string.dejavu_ai_oauth_note), style = MaterialTheme.typography.bodySmall)
                Field(R.string.dejavu_ai_client, profile.clientId, !busy) { edit(profile.copy(clientId = it.trim())) }
                if (provider != AiProvider.GITHUB) {
                    Field(R.string.dejavu_ai_device, profile.deviceUrl, !busy) { edit(profile.copy(deviceUrl = it.trim())) }
                    Field(R.string.dejavu_ai_token, profile.tokenUrl, !busy) { edit(profile.copy(tokenUrl = it.trim())) }
                    Field(R.string.dejavu_ai_scope, profile.scope, !busy) { edit(profile.copy(scope = it)) }
                }
                OutlinedButton(
                    enabled = !busy && profile.clientId.isNotBlank() && validEndpoint(profile.endpoint, true) &&
                        validEndpoint(profile.deviceUrl, true) && validEndpoint(profile.tokenUrl, true),
                    onClick = {
                        perform(R.string.dejavu_ai_login_failed) {
                            profile = client.signIn(profile) { login = it }
                            status = context.getString(R.string.dejavu_ai_logged_in)
                        }
                    },
                ) { Text(stringResource(R.string.dejavu_ai_sign_in)) }
                login?.let { challenge ->
                    SelectionContainer {
                        Text(stringResource(R.string.dejavu_ai_code, challenge.code), style = MaterialTheme.typography.titleLarge)
                    }
                    TextButton(
                        onClick = {
                            runCatching { uri.openUri(challenge.url) }.onFailure {
                                status = context.getString(R.string.dejavu_ai_login_failed)
                            }
                        },
                    ) { Text(challenge.url) }
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = valid && !busy,
                onClick = {
                    perform(R.string.dejavu_ai_test_failed) {
                        client.test(profile)
                        status = context.getString(R.string.dejavu_ai_test_ok)
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.dejavu_ai_test)) }
            Button(
                enabled = valid && !busy,
                onClick = { save(listOf(profile) + others) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.dejavu_ai_use)) }
        }
        if (others.size < saved.size) {
            TextButton(enabled = !busy, onClick = { deleting = true }) {
                Text(stringResource(R.string.dejavu_ai_remove), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (deleting) {
        DejavuDialog(
            title = stringResource(R.string.dejavu_ai_remove),
            onDismissRequest = { deleting = false },
            buttons = {
                DejavuDialogButton(stringResource(R.string.dejavu_cancel), onClick = { deleting = false })
                DejavuDialogButton(
                    stringResource(R.string.dejavu_delete),
                    onClick = {
                        deleting = false
                        save(others)
                    },
                    style = DejavuButtonStyle.Danger,
                )
            },
        ) { Text(provider.label + " · " + profile.model) }
    }
}

@Composable
private fun Field(
    label: Int,
    value: String,
    enabled: Boolean,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        label = { Text(stringResource(label)) },
        modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Ascii),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        singleLine = true,
    )
}
