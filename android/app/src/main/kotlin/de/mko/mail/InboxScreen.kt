/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.DayGroup
import de.mko.mail.core.InboxItem
import de.mko.mail.core.dayGroup
import de.mko.mail.core.latestUnreadSenders
import de.mko.mail.core.shortNames
import java.time.LocalDate
import java.time.ZoneId

private const val MAX_SENDER_LENGTH = 28

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    state: UiState,
    onSelect: (Folder?) -> Unit,
    onOpen: (InboxItem) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSignOut: () -> Unit,
    onCompose: (() -> Unit)? = null,
    onZugkraft: () -> Unit = {},
    onSeen: (InboxItem, Boolean) -> Unit = { _, _ -> },
    onDelete: (InboxItem) -> Unit = {},
    onUndoDelete: () -> Unit = {},
) {
    var showFolders by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { UndoDelete(state, onUndoDelete) },
        bottomBar = { Dock(onFolders = { showFolders = true }, onCompose = onCompose) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        ) {
            MessageList(
                state = state,
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
                onSelect = onSelect,
                onOpen = onOpen,
                onLoadMore = onLoadMore,
                onSeen = onSeen,
                onDelete = onDelete,
            )
        }
    }
    if (showFolders) {
        FolderSheet(state, onSelect, onZugkraft, onSignOut, onDismiss = { showFolders = false })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageList(
    state: UiState,
    contentPadding: PaddingValues,
    onSelect: (Folder?) -> Unit,
    onOpen: (InboxItem) -> Unit,
    onLoadMore: () -> Unit,
    onSeen: (InboxItem, Boolean) -> Unit,
    onDelete: (InboxItem) -> Unit,
) {
    val items = state.visibleItems
    val names = remember(state.accounts) { state.accounts.map { it.account }.shortNames() }
    val groups = remember(items) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        items.groupBy { dayGroup(it.message.sentAt, today, zone) }.toSortedMap()
    }
    val notice = notice(state)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item(key = "headline") { Headline(state, notice) }
        if (state.accounts.size > 1) {
            stickyHeader(key = "accounts") { AccountChips(state, names, onSelect) }
        }
        if (items.isEmpty() && !state.loading && state.error == null) {
            item(key = "empty") {
                val text = if (state.accounts.isEmpty()) R.string.no_accounts else R.string.empty_folder
                EmptyState(Icons.Default.Email, stringResource(text))
            }
        }
        groups.forEach { (group, messages) ->
            item(key = group.name) { GroupTitle(group) }
            items(messages, key = { it.message.id }) { item ->
                MessageRow(
                    item = item,
                    accountName = names[item.account.id].takeIf { state.folder == null && names.size > 1 },
                    onClick = { onOpen(item) },
                    onSeen = { onSeen(item, it) },
                    onDelete = { onDelete(item) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (state.canLoadMore) {
            item(key = "more") {
                TextButton(onClick = onLoadMore, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.load_more))
                }
            }
        }
    }
}

@Composable
private fun Headline(state: UiState, notice: String?) {
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            headline(state),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        listOfNotNull(state.folder?.account?.email, notice).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun headline(state: UiState): String {
    val folder = state.folder
    if (folder != null && !folder.mailbox.isInbox) return folderName(folder.mailbox)
    if (state.accounts.isEmpty()) return stringResource(R.string.all_inboxes)
    val unread = state.unreadInInbox
    val senders = state.visibleItems.latestUnreadSenders().map {
        if (it.length > MAX_SENDER_LENGTH) it.take(MAX_SENDER_LENGTH).trimEnd() + "…" else it
    }
    return when {
        unread == 0 -> stringResource(R.string.digest_all_read)
        senders.isEmpty() -> pluralStringResource(R.plurals.digest_unread, unread, unread)
        senders.size == 1 -> pluralStringResource(R.plurals.digest_unread_from, unread, unread, senders[0])
        else -> stringResource(R.string.digest_unread_from_two, unread, senders[0], senders[1])
    }
}

@Composable
private fun notice(state: UiState): String? = when {
    state.offline && state.items.isNotEmpty() -> stringResource(R.string.offline)
    state.error != null -> stringResource(state.error)
    state.failedAccounts.isNotEmpty() ->
        stringResource(R.string.error_accounts, state.failedAccounts.joinToString { it.email })
    else -> null
}

@Composable
private fun AccountChips(state: UiState, names: Map<Int, String>, onSelect: (Folder?) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip(
                selected = state.folder == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.all_accounts)) },
                shape = CircleShape,
            )
        }
        items(state.accounts, key = { it.account.id }) { entry ->
            val inbox = entry.mailboxes.firstOrNull { it.isInbox }
            val tone = accountTone(entry.account.id)
            FilterChip(
                selected = state.folder?.account?.id == entry.account.id,
                onClick = { inbox?.let { onSelect(Folder(entry.account, it)) } },
                enabled = inbox != null,
                label = {
                    val name = names[entry.account.id] ?: entry.account.email
                    Text(if (inbox != null && inbox.unread > 0) "$name  ${inbox.unread}" else name)
                },
                leadingIcon = { AccountDot(entry.account.id) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = tone.container,
                    selectedLabelColor = tone.content,
                ),
            )
        }
    }
}

@Composable
private fun GroupTitle(group: DayGroup) {
    val text = when (group) {
        DayGroup.TODAY -> R.string.day_today
        DayGroup.YESTERDAY -> R.string.day_yesterday
        DayGroup.LAST_SEVEN_DAYS -> R.string.day_last_seven
        DayGroup.OLDER -> R.string.day_older
    }
    Text(
        stringResource(text),
        Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Dock(onFolders: () -> Unit, onCompose: (() -> Unit)?) {
    val background = MaterialTheme.colorScheme.background
    Box(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to background.copy(alpha = 0f), 0.6f to background))
            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
        ) {
            Row(Modifier.widthIn(max = 480.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onFolders) {
                    Icon(Icons.Default.Menu, stringResource(R.string.open_menu))
                }
                if (onCompose != null) {
                    Row(
                        Modifier.weight(1f).clip(CircleShape).clickable(onClick = onCompose).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.compose),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Create, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UndoDelete(state: UiState, onUndo: () -> Unit) {
    val host = remember { SnackbarHostState() }
    val undo = stringResource(R.string.undo)
    val pending = state.pendingDelete
    val text = stringResource(if (pending != null && state.isTrash(pending)) R.string.deleted_forever else R.string.deleted)
    LaunchedEffect(pending?.message?.id) {
        if (pending == null) return@LaunchedEffect
        if (host.showSnackbar(text, undo, duration = SnackbarDuration.Indefinite) == SnackbarResult.ActionPerformed) onUndo()
    }
    SnackbarHost(host)
}
