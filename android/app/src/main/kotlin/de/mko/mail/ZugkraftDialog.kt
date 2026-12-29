/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

private const val DEFAULT_SERVER = "pipe.m-ko.de"

@Composable
fun ZugkraftDialog(
    state: ZugkraftState,
    onConnect: (address: String, email: String, password: String, totp: String) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (state.access != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.zugkraft)) },
            text = { Text(stringResource(R.string.zugkraft_connected, state.access.tenants.joinToString { it.name })) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
            dismissButton = { TextButton(onClick = onDisconnect) { Text(stringResource(R.string.zugkraft_disconnect)) } },
        )
        return
    }
    var server by rememberSaveable { mutableStateOf(DEFAULT_SERVER) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var totp by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.zugkraft_connect_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.zugkraft_intro), style = MaterialTheme.typography.bodyMedium)
                Field(R.string.server_address, server, KeyboardType.Uri) { server = it }
                Field(R.string.zugkraft_email, email, KeyboardType.Email) { email = it }
                Field(R.string.zugkraft_password, password, KeyboardType.Password, PasswordVisualTransformation()) { password = it }
                Field(R.string.zugkraft_totp, totp, KeyboardType.Number) { totp = it }
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !state.connecting && email.isNotBlank() && password.isNotEmpty(),
                onClick = { onConnect(server, email, password, totp) },
            ) { Text(stringResource(R.string.zugkraft_connect)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Field(
    @StringRes label: Int,
    value: String,
    keyboard: KeyboardType,
    transformation: VisualTransformation = VisualTransformation.None,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(stringResource(label)) },
    singleLine = true,
    visualTransformation = transformation,
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    modifier = Modifier.fillMaxWidth(),
)
