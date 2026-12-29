/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
data class AccountFolders(val account: Account, val mailboxes: List<Mailbox>, val failed: Boolean = false)

data class InboxItem(val account: Account, val message: Message)

data class InboxPage(val items: List<InboxItem>, val failedAccounts: List<Account>)

class MailRepository(private val api: MailApi, private val cache: MailCache = MemoryMailCache()) {
    suspend fun cachedFolders(): List<AccountFolders> = cache.folders()

    suspend fun folders(): List<AccountFolders> {
        val cached = cache.folders().associateBy { it.account.id }
        val folders = api.accounts().mapParallel { account ->
            try {
                AccountFolders(account, api.mailboxes(account.id).sortedWith(FOLDER_ORDER))
            } catch (e: IOException) {
                e.rethrowIfSignedOut()
                AccountFolders(account, cached[account.id]?.mailboxes.orEmpty(), failed = true)
            }
        }
        cache.saveFolders(folders)
        return folders
    }

    suspend fun unifiedInbox(folders: List<AccountFolders>, refresh: Boolean): InboxPage {
        val inboxes = folders.flatMap { entry -> entry.mailboxes.filter { it.isInbox }.map { entry.account to it } }
        val results = inboxes.mapParallel { (account, inbox) ->
            val synced = !refresh || refresh(inbox)
            try {
                InboxPage(page(account, inbox), if (synced) emptyList() else listOf(account))
            } catch (e: IOException) {
                e.rethrowIfSignedOut()
                InboxPage(emptyList(), listOf(account))
            }
        }
        return InboxPage(
            items = results.flatMap { it.items }.sortedByDescending { it.message.sentAt },
            failedAccounts = (folders.filter { it.failed }.map { it.account } + results.flatMap { it.failedAccounts }).distinct(),
        )
    }

    suspend fun page(
        account: Account,
        mailbox: Mailbox,
        refresh: Boolean = false,
        before: Long? = null,
    ): List<InboxItem> {
        if (refresh) refresh(mailbox)
        val cached = cache.messages(mailbox.id, PAGE_SIZE, before)
        val messages = when {
            cached.size == PAGE_SIZE || (before == null && cached.isNotEmpty()) -> cached
            else -> try {
                fetchPage(mailbox, before)
            } catch (e: IOException) {
                e.rethrowIfSignedOut()
                cached.ifEmpty { throw e }
            }
        }
        return messages.map { InboxItem(account, it) }
    }

    suspend fun body(messageId: Int): MessageBody =
        cache.body(messageId) ?: api.body(messageId).also { cache.saveBody(messageId, it) }

    suspend fun prefetchBodies(folders: List<AccountFolders>) {
        for (inbox in folders.flatMap { it.mailboxes }.filter { it.isInbox }) {
            for (id in cache.idsWithoutBody(inbox.id, PREFETCHED_PER_INBOX)) {
                try {
                    body(id)
                } catch (e: HttpException) {
                    e.rethrowIfSignedOut()
                }
            }
        }
    }

    suspend fun setSeen(message: Message, seen: Boolean) {
        api.setSeen(message.id, seen)
        cache.saveMessages(listOf(message.copy(flags = message.flags.copy(seen = seen))))
    }

    /** Moves the message to the trash, or removes it for good if it is already there. */
    suspend fun delete(message: Message) {
        try {
            api.delete(message.id)
        } catch (e: HttpException) {
            if (e.code != NO_LONGER_THERE) throw e
        }
        cache.deleteMessages(listOf(message.id))
    }

    private suspend fun fetchPage(mailbox: Mailbox, before: Long? = null): List<Message> {
        val messages = try {
            api.messages(mailbox.id, PAGE_SIZE, before)
        } catch (e: HttpException) {
            if (e.code != NOT_CACHED) throw e
            api.sync(mailbox.id)
            api.messages(mailbox.id, PAGE_SIZE, before)
        }
        cache.saveMessages(messages)
        return messages
    }

    private suspend fun refresh(mailbox: Mailbox): Boolean {
        if (attempt { sync(mailbox) }) return true
        // The server may have newer mail than this device even if it cannot reach the mail server.
        attempt { fetchPage(mailbox) }
        return false
    }

    private suspend fun sync(mailbox: Mailbox) {
        val known = cache.messages(mailbox.id, MailCache.MAX_MESSAGES_PER_MAILBOX).map { it.id }
        val changes = api.sync(mailbox.id, known, cache.syncedAt(mailbox.id))
        val removed = changes.removedIds.toSet()
        // Without a known message the server sends a short first page, so leave the cache empty for a full one.
        val saved = if (removed.containsAll(known)) emptyList() else changes.added + changes.changed
        cache.saveSync(mailbox.id, saved, changes.removedIds, changes.syncedAt)
        if (removed.isNotEmpty() && cache.messages(mailbox.id, PAGE_SIZE).size in 1 until PAGE_SIZE) fetchPage(mailbox)
    }

    private suspend fun attempt(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: IOException) {
        e.rethrowIfSignedOut()
        false
    }

    private fun IOException.rethrowIfSignedOut() {
        if (this is HttpException && code == UNAUTHORIZED) throw this
    }

    private suspend fun <T, R> List<T>.mapParallel(transform: suspend (T) -> R): List<R> =
        coroutineScope { map { async { transform(it) } }.awaitAll() }

    companion object {
        const val PAGE_SIZE = 50
        const val PREFETCHED_PER_INBOX = 20
        const val UNAUTHORIZED = 401
        private const val NOT_CACHED = 400
        private const val NO_LONGER_THERE = 403

        private val FOLDER_ORDER = compareBy<Mailbox>(
            { !it.isInbox },
            { it.specialUse.isEmpty() },
            { it.name.lowercase() },
        )
    }
}

/** True if the server could not be reached at all, as opposed to answering with an error. */
fun IOException.isOffline() = this !is HttpException && cause !is SerializationException
