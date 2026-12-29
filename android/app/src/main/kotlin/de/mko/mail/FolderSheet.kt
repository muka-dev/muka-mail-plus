/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.AccountFolders
import de.mko.mail.core.Mailbox
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderSheet(
    state: UiState,
    onSelect: (Folder?) -> Unit,
    onZugkraft: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    fun closeThen(action: () -> Unit) {
        action()
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }
    var expanded by remember {
        mutableStateOf(state.folder?.account?.id ?: state.accounts.singleOrNull()?.account?.id)
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.all_inboxes)) },
                icon = { Icon(Icons.Default.Email, contentDescription = null) },
                selected = state.folder == null,
                onClick = { closeThen { onSelect(null) } },
            )
            state.accounts.forEach { entry ->
                val id = entry.account.id
                AccountHeader(entry, expanded = expanded == id, onClick = { expanded = if (expanded == id) null else id })
                if (expanded == id) {
                    entry.mailboxes.forEach { mailbox ->
                        NavigationDrawerItem(
                            label = { Text(folderName(mailbox), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            badge = { if (mailbox.unread > 0) Text("${mailbox.unread}") },
                            selected = state.folder?.mailbox?.id == mailbox.id,
                            onClick = { closeThen { onSelect(Folder(entry.account, mailbox)) } },
                        )
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.zugkraft)) },
                icon = { Icon(Icons.Default.Person, contentDescription = null) },
                selected = false,
                onClick = { closeThen(onZugkraft) },
            )
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.sign_out)) },
                icon = { Icon(Icons.AutoMirrored.Default.ExitToApp, contentDescription = null) },
                selected = false,
                onClick = onSignOut,
            )
        }
    }
}

@Composable
private fun AccountHeader(entry: AccountFolders, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).clickable(onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountDot(entry.account.id)
        Text(
            entry.account.email,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(if (expanded) R.string.hide_folders else R.string.show_folders),
        )
    }
}

@Composable
fun folderName(mailbox: Mailbox): String {
    val label = when (mailbox.specialUse.firstOrNull()) {
        "inbox" -> R.string.folder_inbox
        "sent" -> R.string.folder_sent
        "drafts" -> R.string.folder_drafts
        "trash" -> R.string.folder_trash
        "junk" -> R.string.folder_junk
        "archive" -> R.string.folder_archive
        else -> return mailbox.delimiter?.ifEmpty { null }?.let { mailbox.name.replace(it, " / ") } ?: mailbox.name
    }
    return stringResource(label)
}
