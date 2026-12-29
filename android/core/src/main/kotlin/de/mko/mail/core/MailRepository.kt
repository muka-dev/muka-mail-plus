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

@Serializable
data class AccountFolders(val account: Account, val mailboxes: List<Mailbox>, val failed: Boolean = false)

data class InboxItem(val account: Account, val message: Message)

data class InboxPage(val items: List<InboxItem>, val failedAccounts: List<Account>)

class MailRepository(private val api: MailApi) {
    suspend fun folders(): List<AccountFolders> = api.accounts().mapParallel { account ->
        try {
            AccountFolders(account, api.mailboxes(account.id).sortedWith(FOLDER_ORDER))
        } catch (e: IOException) {
            e.rethrowIfSignedOut()
            AccountFolders(account, emptyList(), failed = true)
        }
    }

    suspend fun unifiedInbox(folders: List<AccountFolders>, refresh: Boolean): InboxPage {
        val inboxes = folders.flatMap { entry -> entry.mailboxes.filter { it.isInbox }.map { entry.account to it } }
        val results = inboxes.mapParallel { (account, inbox) ->
            val synced = !refresh || trySync(inbox)
            try {
                InboxPage(page(account, inbox), if (synced) emptyList() else listOf(account))
            } catch (e: IOException) {
                e.rethrowIfSignedOut()
                InboxPage(emptyList(), listOf(account))
            }
        }
        return InboxPage(
            items = results.flatMap { it.items }.sortedByDescending { it.message.sentAt },
            failedAccounts = folders.filter { it.failed }.map { it.account } + results.flatMap { it.failedAccounts },
        )
    }

    suspend fun page(
        account: Account,
        mailbox: Mailbox,
        refresh: Boolean = false,
        before: Long? = null,
    ): List<InboxItem> {
        if (refresh) trySync(mailbox)
        val messages = try {
            api.messages(mailbox.id, PAGE_SIZE, before)
        } catch (e: HttpException) {
            if (e.code != NOT_CACHED) throw e
            api.sync(mailbox.id)
            api.messages(mailbox.id, PAGE_SIZE, before)
        }
        return messages.map { InboxItem(account, it) }
    }

    private suspend fun trySync(mailbox: Mailbox): Boolean = try {
        api.sync(mailbox.id)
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
        const val UNAUTHORIZED = 401
        private const val NOT_CACHED = 400

        private val FOLDER_ORDER = compareBy<Mailbox>(
            { !it.isInbox },
            { it.specialUse.isEmpty() },
            { it.name.lowercase() },
        )
    }
}
