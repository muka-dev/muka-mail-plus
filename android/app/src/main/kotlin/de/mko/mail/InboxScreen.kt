/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.Address
import de.mko.mail.core.InboxItem
import de.mko.mail.core.Mailbox
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    state: UiState,
    onSelect: (Folder?) -> Unit,
    onOpen: (InboxItem) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSignOut: () -> Unit,
    onZugkraft: () -> Unit = {},
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            FolderDrawer(
                state = state,
                onSelect = {
                    scope.launch { drawer.close() }
                    onSelect(it)
                },
                onZugkraft = {
                    scope.launch { drawer.close() }
                    onZugkraft()
                },
                onSignOut = onSignOut,
            )
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                state.folder?.let { folderName(it.mailbox) } ?: stringResource(R.string.all_inboxes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            state.folder?.let { Text(it.account.email, style = MaterialTheme.typography.bodySmall) }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Default.Menu, stringResource(R.string.open_menu))
                        }
                    },
                )
            },
        ) { padding ->
            PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                MessageList(state, onOpen, onLoadMore)
            }
        }
    }
}

@Composable
private fun MessageList(state: UiState, onOpen: (InboxItem) -> Unit, onLoadMore: () -> Unit) {
    val notice = when {
        state.error != null -> stringResource(state.error)
        state.failedAccounts.isNotEmpty() ->
            stringResource(R.string.error_accounts, state.failedAccounts.joinToString { it.email })
        state.loading || state.items.isNotEmpty() -> null
        state.accounts.isEmpty() -> stringResource(R.string.no_accounts)
        else -> stringResource(R.string.empty_folder)
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (notice != null) {
            item { Text(notice, Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.items, key = { it.message.id }) { item ->
            MessageRow(item, showAccount = state.folder == null, onClick = { onOpen(item) })
        }
        if (state.canLoadMore) {
            item {
                TextButton(onClick = onLoadMore, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.load_more))
                }
            }
        }
    }
}

@Composable
private fun MessageRow(item: InboxItem, showAccount: Boolean, onClick: () -> Unit) {
    val message = item.message
    val weight = if (message.flags.seen) FontWeight.Normal else FontWeight.Bold
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val sender = senderName(message.from.firstOrNull())
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(accountColor(item.account.id)),
            contentAlignment = Alignment.Center,
        ) {
            Text(sender.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sender, Modifier.weight(1f), fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(shortDate(message.sentAt), style = MaterialTheme.typography.labelMedium, color = muted)
                if (!message.flags.seen) {
                    val unread = stringResource(R.string.unread)
                    Box(
                        Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                            .semantics { contentDescription = unread },
                    )
                }
            }
            Text(
                message.subject?.ifBlank { null } ?: stringResource(R.string.no_subject),
                fontWeight = weight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            message.previewText?.trim()?.ifEmpty { null }?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            if (showAccount) {
                Text(item.account.email, style = MaterialTheme.typography.labelSmall, color = accountColor(item.account.id))
            }
        }
    }
}

@Composable
private fun FolderDrawer(state: UiState, onSelect: (Folder?) -> Unit, onZugkraft: () -> Unit, onSignOut: () -> Unit) {
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp)) {
            val inboxUnread = state.accounts.sumOf { entry -> entry.mailboxes.filter { it.isInbox }.sumOf { it.unread } }
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.all_inboxes)) },
                icon = { Icon(Icons.Default.Email, contentDescription = null) },
                badge = { UnreadBadge(inboxUnread) },
                selected = state.folder == null,
                onClick = { onSelect(null) },
            )
            state.accounts.forEach { entry ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    entry.account.email,
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = accountColor(entry.account.id),
                )
                entry.mailboxes.forEach { mailbox ->
                    NavigationDrawerItem(
                        label = { Text(folderName(mailbox), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        badge = { UnreadBadge(mailbox.unread) },
                        selected = state.folder?.mailbox?.id == mailbox.id,
                        onClick = { onSelect(Folder(entry.account, mailbox)) },
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.zugkraft)) },
                icon = { Icon(Icons.Default.Person, contentDescription = null) },
                selected = false,
                onClick = onZugkraft,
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
private fun UnreadBadge(count: Int) {
    if (count > 0) Text("$count")
}

@Composable
private fun folderName(mailbox: Mailbox): String {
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

@Composable
fun senderName(address: Address?): String =
    address?.label?.ifBlank { null } ?: address?.email?.ifBlank { null } ?: stringResource(R.string.unknown_sender)

@Composable
private fun shortDate(seconds: Long): String {
    val millis = seconds * DateUtils.SECOND_IN_MILLIS
    val flags = if (DateUtils.isToday(millis)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
    return DateUtils.formatDateTime(LocalContext.current, millis, flags)
}

private val ACCOUNT_COLORS = listOf(0xFF1A73E8, 0xFFC5221F, 0xFF188038, 0xFF9334E6, 0xFFB06000, 0xFF007B83).map { Color(it) }

private fun accountColor(accountId: Int) = ACCOUNT_COLORS[accountId.mod(ACCOUNT_COLORS.size)]
