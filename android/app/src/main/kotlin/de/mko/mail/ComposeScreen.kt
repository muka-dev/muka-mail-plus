/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.Account
import de.mko.mail.core.Address
import de.mko.mail.core.DraftAttachment
import de.mko.mail.core.completeRecipient
import de.mko.mail.core.searchTerm

private const val MAX_SUGGESTIONS = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposeScreen(
    state: ComposeState,
    accounts: List<Account>,
    onEdit: ((ComposeState) -> ComposeState) -> Unit,
    onSender: (Account) -> Unit,
    onAttach: (List<Uri>) -> Unit,
    onRemove: (DraftAttachment) -> Unit,
    onSend: () -> Unit,
    onSaveDraft: () -> Unit,
    onDiscard: () -> Unit,
    suggestions: Suggestions? = null,
    onSuggest: (String) -> Unit = {},
    onAttachFromCloud: () -> Unit = {},
) {
    var attaching by remember { mutableStateOf(false) }
    var closing by rememberSaveable { mutableStateOf(false) }
    fun close() {
        if (state.changed) closing = true else onDiscard()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), onAttach)
    BackHandler(onBack = ::close)
    if (closing) {
        CloseDialog(
            onSaveDraft = {
                closing = false
                onSaveDraft()
            },
            onDiscard = onDiscard,
            onContinue = { closing = false },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = ::close) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                },
                actions = {
                    Box {
                        IconButton(onClick = { attaching = true }, enabled = !state.busy) {
                            Icon(painterResource(R.drawable.ic_attachment), stringResource(R.string.attach_file))
                        }
                        ChoiceMenu(
                            open = attaching,
                            choices = listOf(
                                R.string.attach_from_device to { picker.launch(arrayOf("*/*")) },
                                R.string.attach_from_cloud to onAttachFromCloud,
                            ),
                            onDismiss = { attaching = false },
                        )
                    }
                    IconButton(onClick = onSend, enabled = state.canSend) {
                        Icon(Icons.AutoMirrored.Default.Send, stringResource(R.string.send))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                state.error?.let { ErrorText(stringResource(it)) }
                SenderField(state.draft.account, accounts, enabled = !state.busy, onSender)
                RecipientFields(state, onEdit, suggestions, onSuggest)
                PlainField(
                    value = state.draft.subject,
                    onChange = { text -> onEdit { it.copy(draft = it.draft.copy(subject = text)) } },
                    label = R.string.subject,
                    enabled = !state.busy,
                )
                state.draft.attachments.filterNot { it.hidden }.forEach { attachment ->
                    RemovableChip(attachment.displayName, enabled = !state.busy) { onRemove(attachment) }
                }
                PlainField(
                    value = state.draft.text,
                    onChange = { text -> onEdit { it.copy(draft = it.draft.copy(text = text)) } },
                    label = R.string.message_text,
                    enabled = !state.busy,
                    singleLine = false,
                    modifier = Modifier.heightIn(min = 240.dp),
                )
                if (state.draft.quote != null) {
                    RemovableChip(stringResource(R.string.quote_included), enabled = !state.busy) { onEdit(ComposeState::withoutQuote) }
                }
            }
        }
    }
}

private fun ComposeState.withoutQuote() =
    copy(draft = draft.copy(quote = null, attachments = draft.attachments.filterNot { it.hidden }))

@Composable
private fun SenderField(sender: Account, accounts: List<Account>, enabled: Boolean, onSender: (Account) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = enabled && accounts.size > 1) { open = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.from), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(sender.email, Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            accounts.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.email) },
                    onClick = {
                        open = false
                        onSender(account)
                    },
                )
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun RecipientFields(
    state: ComposeState,
    onEdit: ((ComposeState) -> ComposeState) -> Unit,
    suggestions: Suggestions?,
    onSuggest: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(state.cc.isNotEmpty() || state.bcc.isNotEmpty()) }
    val enabled = !state.busy
    RecipientField(state.to, { text -> onEdit { it.copy(to = text) } }, R.string.to, enabled, suggestions, onSuggest) {
        if (!expanded) TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.cc_bcc)) }
    }
    if (expanded) {
        RecipientField(state.cc, { text -> onEdit { it.copy(cc = text) } }, R.string.cc, enabled, suggestions, onSuggest)
        RecipientField(state.bcc, { text -> onEdit { it.copy(bcc = text) } }, R.string.bcc, enabled, suggestions, onSuggest)
    }
    val invalid = state.invalidRecipients
    if (invalid.isNotEmpty()) {
        Text(
            stringResource(R.string.invalid_recipients, invalid.joinToString()),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecipientField(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    enabled: Boolean,
    suggestions: Suggestions?,
    onSuggest: (String) -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    var focused by remember { mutableStateOf(false) }
    fun change(next: TextFieldValue) {
        field = next
        if (next.text != value) onChange(next.text)
    }
    TextField(
        value = if (field.text == value) field else field.copy(text = value),
        onValueChange = { next ->
            val typed = next.text != value
            change(next)
            if (typed) searchTerm(next.text)?.let(onSuggest)
        },
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        enabled = enabled,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        trailingIcon = trailing,
        colors = plainFieldColors(),
    )
    val term = searchTerm(value)
    if (!focused || !enabled || suggestions == null || term?.startsWith(suggestions.term) != true) return
    suggestions.addresses.take(MAX_SUGGESTIONS).forEach { address ->
        SuggestionRow(address) {
            val completed = completeRecipient(value, address)
            change(TextFieldValue(completed, TextRange(completed.length)))
        }
    }
}

@Composable
private fun SuggestionRow(address: Address, onPick: () -> Unit) {
    val email = address.email.orEmpty()
    val name = address.label?.ifBlank { null }
    Column(Modifier.fillMaxWidth().clickable(onClick = onPick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(name ?: email, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (name != null && name != email) {
            Text(
                email,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlainField(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(label)) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = plainFieldColors(),
    )
}

@Composable
private fun plainFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
)

@Composable
private fun RemovableChip(label: String, enabled: Boolean, onRemove: () -> Unit) {
    InputChip(
        selected = false,
        onClick = onRemove,
        enabled = enabled,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.remove)) },
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun ErrorText(text: String) =
    Text(text, Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.error)

@Composable
private fun CloseDialog(onSaveDraft: () -> Unit, onDiscard: () -> Unit, onContinue: () -> Unit) = AlertDialog(
    onDismissRequest = onContinue,
    title = { Text(stringResource(R.string.close_title)) },
    confirmButton = { TextButton(onClick = onSaveDraft) { Text(stringResource(R.string.save_draft)) } },
    dismissButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) } },
)
