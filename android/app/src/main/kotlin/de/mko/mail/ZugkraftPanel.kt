/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.mko.mail.core.InquiryDraft
import de.mko.mail.core.KnownSender
import de.mko.mail.core.Tenant
import de.mko.mail.core.ZugkraftAccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZugkraftPanel(
    access: ZugkraftAccess,
    sender: SenderInfo,
    onTakeOver: (String, InquiryDraft) -> Unit,
    onLink: (String) -> Boolean,
) {
    var editing by rememberSaveable(sender.messageId) { mutableStateOf(false) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sender.known.forEach { hit ->
                AssistChip(onClick = { onLink(access.link(hit)) }, label = { Text(label(hit, access.tenants.size > 1)) })
            }
            if (sender.known.isEmpty() && access.tenants.isNotEmpty()) {
                AssistChip(
                    onClick = { editing = true },
                    enabled = !sender.sending,
                    label = { Text(stringResource(R.string.zugkraft_take_over)) },
                )
            }
        }
        if (sender.failed) {
            Text(
                stringResource(R.string.zugkraft_error_take_over),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (editing) {
        TakeOverDialog(
            tenants = access.tenants,
            draft = sender.draft,
            onConfirm = { tenant, draft ->
                editing = false
                onTakeOver(tenant, draft)
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun label(hit: KnownSender, showTenant: Boolean): String {
    val text = when (hit.kind) {
        KnownSender.CUSTOMER -> stringResource(R.string.zugkraft_customer, hit.name)
        KnownSender.PROSPECT -> stringResource(R.string.zugkraft_prospect, hit.name)
        KnownSender.INQUIRY -> stringResource(R.string.zugkraft_inquiry)
        else -> hit.name
    }
    return if (showTenant) stringResource(R.string.zugkraft_in_tenant, text, hit.tenant) else text
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TakeOverDialog(
    tenants: List<Tenant>,
    draft: InquiryDraft,
    onConfirm: (String, InquiryDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    var message by rememberSaveable { mutableStateOf(draft.message) }
    var tenant by rememberSaveable { mutableStateOf(tenants.singleOrNull()?.slug) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.zugkraft_take_over)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOfNotNull(draft.name, draft.contact).joinToString("\n"))
                if (tenants.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        tenants.forEach {
                            FilterChip(selected = it.slug == tenant, onClick = { tenant = it.slug }, label = { Text(it.name) })
                        }
                    }
                }
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text(stringResource(R.string.zugkraft_message)) },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
                )
                Text(stringResource(R.string.zugkraft_sends_only_this), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = tenant != null, onClick = { tenant?.let { onConfirm(it, draft.copy(message = message)) } }) {
                Text(stringResource(R.string.zugkraft_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
