/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Application
import android.net.ConnectivityManager
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mko.mail.core.Account
import de.mko.mail.core.AccountFolders
import de.mko.mail.core.Credentials
import de.mko.mail.core.HttpException
import de.mko.mail.core.InboxItem
import de.mko.mail.core.LoginFlow
import de.mko.mail.core.LoginSession
import de.mko.mail.core.MailApi
import de.mko.mail.core.MailRepository
import de.mko.mail.core.Mailbox
import de.mko.mail.core.isOffline
import de.mko.mail.core.MessageBody
import de.mko.mail.core.parseServerUrl
import de.mko.mail.core.toDocument
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class Folder(val account: Account, val mailbox: Mailbox)

data class Reader(
    val item: InboxItem,
    val document: String? = null,
    val failed: Boolean = false,
    val body: MessageBody? = null,
)

data class UiState(
    val signedIn: Boolean,
    val waitingForBrowser: Boolean = false,
    val accounts: List<AccountFolders> = emptyList(),
    val folder: Folder? = null,
    val items: List<InboxItem> = emptyList(),
    val loading: Boolean = false,
    val canLoadMore: Boolean = false,
    val failedAccounts: List<Account> = emptyList(),
    val offline: Boolean = false,
    @StringRes val error: Int? = null,
    val reader: Reader? = null,
    val hidden: Set<Int> = emptySet(),
    val pendingDelete: InboxItem? = null,
) {
    val visibleItems get() = if (hidden.isEmpty()) items else items.filter { it.message.id !in hidden }

    val unreadInInbox: Int
        get() {
            val inboxes = accounts.filter { folder == null || it.account.id == folder.account.id }.flatMap { it.mailboxes }.filter { it.isInbox }
            val hiddenUnread = items.count { it.message.id in hidden && !it.message.flags.seen }
            return maxOf(inboxes.sumOf { it.unread } - hiddenUnread, visibleItems.count { !it.message.flags.seen })
        }

    fun isTrash(item: InboxItem) =
        accounts.flatMap { it.mailboxes }.any { it.id == item.message.mailboxId && "trash" in it.specialUse }
}

class MailViewModel(application: Application) : AndroidViewModel(application) {
    private val http = httpClient
    private val loginFlow = LoginFlow(http, application.getString(R.string.app_name))
    private val store = CredentialStore(application)
    private val cache = RoomMailCache(MailDatabase.get(application))
    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    private var credentials: Credentials? = store.load()
    private var loginJob: Job? = null
    private var listJob: Job? = null
    private var readerJob: Job? = null
    private var prefetchJob: Job? = null
    private var deleteJob: Job? = null

    private val mutableState = MutableStateFlow(UiState(signedIn = credentials != null))
    val state = mutableState.asStateFlow()

    init {
        if (credentials != null) refresh() else viewModelScope.launch { cache.clear() }
    }

    fun signIn(address: String, openBrowser: (String) -> Boolean) {
        val server = parseServerUrl(address) ?: return showLoginError(R.string.error_address)
        loginJob?.cancel()
        mutableState.value = UiState(signedIn = false, waitingForBrowser = true)
        loginJob = viewModelScope.launch {
            val session = try {
                loginFlow.start(server)
            } catch (_: IOException) {
                return@launch showLoginError(R.string.error_login)
            }
            if (!openBrowser(session.loginUrl.toString())) return@launch showLoginError(R.string.error_no_browser)
            val result = withTimeoutOrNull(LOGIN_TIMEOUT_MS) { awaitConfirmation(session) }
                ?: return@launch showLoginError(R.string.error_login_expired)
            cache.clear()
            store.save(result)
            credentials = result
            mutableState.value = UiState(signedIn = true)
            refresh()
        }
    }

    fun cancelSignIn() {
        loginJob?.cancel()
        mutableState.value = UiState(signedIn = false)
    }

    fun signOut() {
        val old = credentials ?: return
        endSession(error = null)
        viewModelScope.launch {
            try {
                loginFlow.revoke(old)
            } catch (_: IOException) {
                // The device has already forgotten the password; it stays revocable in the Nextcloud settings.
            }
        }
    }

    fun select(folder: Folder?) {
        mutableState.update { it.copy(folder = folder, items = emptyList(), canLoadMore = false) }
        refresh()
    }

    fun refresh() = load { repository ->
        val cached = repository.cachedFolders()
        if (cached.isNotEmpty()) {
            mutableState.update { it.copy(accounts = cached) }
            showMessages(repository, cached, refresh = false)
        }
        val folders = repository.folders()
        mutableState.update { it.copy(accounts = folders, offline = false) }
        if (cached.isEmpty()) showMessages(repository, folders, refresh = false)
        showMessages(repository, folders, refresh = true)
        prefetch(repository, folders)
    }

    private fun prefetch(repository: MailRepository, folders: List<AccountFolders>) {
        if (connectivity.isActiveNetworkMetered) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            try {
                repository.prefetchBodies(folders)
            } catch (_: IOException) {
                // The next refresh continues with the missing messages and reports problems.
            }
        }
    }

    private suspend fun showMessages(repository: MailRepository, folders: List<AccountFolders>, refresh: Boolean) {
        val folder = state.value.folder
        if (folder == null) {
            val page = repository.unifiedInbox(folders, refresh)
            mutableState.update { it.copy(items = page.items, failedAccounts = page.failedAccounts) }
        } else {
            val items = repository.page(folder.account, folder.mailbox, refresh)
            mutableState.update {
                it.copy(items = items, canLoadMore = items.size == MailRepository.PAGE_SIZE, failedAccounts = emptyList())
            }
        }
    }

    fun loadMore() {
        val folder = state.value.folder ?: return
        val oldest = state.value.items.lastOrNull()?.message?.sentAt ?: return
        load { repository ->
            val older = repository.page(folder.account, folder.mailbox, before = oldest)
            mutableState.update { it.copy(items = it.items + older, canLoadMore = older.size == MailRepository.PAGE_SIZE) }
        }
    }

    fun open(item: InboxItem) {
        val repository = repository() ?: return
        mutableState.update { it.copy(reader = Reader(item)) }
        readerJob?.cancel()
        readerJob = viewModelScope.launch {
            try {
                val body = repository.body(item.message.id)
                mutableState.update { it.copy(reader = Reader(item, body.toDocument(), body = body)) }
                if (!item.message.flags.seen) {
                    repository.setSeen(item.message, seen = true)
                    showSeen(item, seen = true)
                }
            } catch (e: IOException) {
                if (isSignedOut(e)) return@launch endSession(R.string.error_signed_out)
                mutableState.update { it.copy(reader = it.reader?.copy(failed = it.reader.document == null)) }
            }
        }
    }

    fun closeReader() {
        mutableState.update { it.copy(reader = null) }
    }

    fun setSeen(item: InboxItem, seen: Boolean) {
        val repository = repository() ?: return
        showSeen(item, seen)
        viewModelScope.launch {
            try {
                repository.setSeen(item.message, seen)
            } catch (e: IOException) {
                if (isSignedOut(e)) return@launch endSession(R.string.error_signed_out)
                showSeen(item, !seen)
                mutableState.update { it.copy(error = R.string.error_change) }
            }
        }
    }

    fun delete(item: InboxItem) {
        commitDelete()
        mutableState.update { it.copy(reader = null, hidden = it.hidden + item.message.id, pendingDelete = item) }
        deleteJob = viewModelScope.launch {
            delay(UNDO_MS)
            commitDelete()
        }
    }

    fun undoDelete() {
        deleteJob?.cancel()
        mutableState.update { it.copy(hidden = it.hidden - setOfNotNull(it.pendingDelete?.message?.id), pendingDelete = null) }
    }

    private fun commitDelete() {
        val item = state.value.pendingDelete ?: return
        val repository = repository() ?: return
        mutableState.update { it.copy(pendingDelete = null) }
        viewModelScope.launch {
            try {
                repository.delete(item.message)
                val current = state.value.items.firstOrNull { it.message.id == item.message.id }
                if (current != null) showSeen(current, seen = true)
                mutableState.update { it.copy(items = it.items.filter { other -> other.message.id != item.message.id }) }
            } catch (e: IOException) {
                if (isSignedOut(e)) return@launch endSession(R.string.error_signed_out)
                mutableState.update { it.copy(hidden = it.hidden - item.message.id, error = R.string.error_change) }
            }
        }
        deleteJob?.cancel()
    }

    private suspend fun awaitConfirmation(session: LoginSession): Credentials {
        while (true) {
            delay(POLL_INTERVAL_MS)
            try {
                loginFlow.poll(session)?.let { return it }
            } catch (_: IOException) {
                // Android may cut the network while the browser is in front; the next poll retries.
            }
        }
    }

    private fun load(block: suspend (MailRepository) -> Unit) {
        val repository = repository() ?: return
        listJob?.cancel()
        mutableState.update { it.copy(loading = true, error = null) }
        listJob = viewModelScope.launch {
            try {
                block(repository)
                mutableState.update { it.copy(loading = false) }
            } catch (e: IOException) {
                if (isSignedOut(e)) return@launch endSession(R.string.error_signed_out)
                mutableState.update { it.afterFailedLoad(offline = e.isOffline()) }
            }
        }
    }

    private fun UiState.afterFailedLoad(offline: Boolean) = copy(
        loading = false,
        offline = offline,
        failedAccounts = if (offline) emptyList() else failedAccounts,
        error = if (offline && items.isNotEmpty()) null else R.string.error_loading,
    )

    private fun repository() = credentials?.let { MailRepository(MailApi(http, it), cache) }

    private fun showSeen(item: InboxItem, seen: Boolean) = mutableState.update { current ->
        val id = item.message.id
        val shown = current.items.firstOrNull { it.message.id == id }?.message ?: item.message
        val change = if (shown.flags.seen == seen) 0 else if (seen) -1 else 1
        current.copy(
            items = current.items.map {
                if (it.message.id == id) it.copy(message = shown.copy(flags = shown.flags.copy(seen = seen))) else it
            },
            accounts = current.accounts.map { entry ->
                entry.copy(
                    mailboxes = entry.mailboxes.map {
                        if (it.id == shown.mailboxId) it.copy(unread = (it.unread + change).coerceAtLeast(0)) else it
                    },
                )
            },
        )
    }

    private fun isSignedOut(e: IOException) = e is HttpException && e.code == MailRepository.UNAUTHORIZED

    private fun endSession(@StringRes error: Int?) {
        store.clear()
        credentials = null
        listJob?.cancel()
        readerJob?.cancel()
        prefetchJob?.cancel()
        deleteJob?.cancel()
        viewModelScope.launch { cache.clear() }
        mutableState.value = UiState(signedIn = false, error = error)
    }

    private fun showLoginError(@StringRes error: Int) {
        mutableState.value = UiState(signedIn = false, error = error)
    }

    private companion object {
        const val UNDO_MS = 5_000L
        const val POLL_INTERVAL_MS = 2_000L
        const val LOGIN_TIMEOUT_MS = 20 * 60 * 1_000L
    }
}
