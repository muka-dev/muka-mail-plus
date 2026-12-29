/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

/**
 * Mail kept on the device. Each folder holds an unbroken run of its newest messages, so a page read
 * from here never skips a message the server knows.
 */
interface MailCache {
    suspend fun folders(): List<AccountFolders>

    /** Also drops the mail of folders that are not in [folders]. */
    suspend fun saveFolders(folders: List<AccountFolders>)

    /** Newest first, and only messages older than [before] if it is set. */
    suspend fun messages(mailboxId: Int, limit: Int, before: Long? = null): List<Message>

    suspend fun saveMessages(messages: List<Message>)

    suspend fun deleteMessages(ids: List<Int>)

    suspend fun syncedAt(mailboxId: Int): Long?

    /** Applies the result of one sync as a whole. */
    suspend fun saveSync(mailboxId: Int, saved: List<Message>, removedIds: List<Int>, syncedAt: Long?)

    suspend fun body(messageId: Int): MessageBody?

    /** Keeps the body only if its message is cached and [MAX_BODY_CHARS] is not exceeded. */
    suspend fun saveBody(messageId: Int, body: MessageBody)

    /** Those of the [newest] messages whose body was never saved, not even to find it too large. */
    suspend fun idsWithoutBody(mailboxId: Int, newest: Int): List<Int>

    suspend fun clear()

    companion object {
        const val MAX_MESSAGES_PER_MAILBOX = 200
        const val MAX_BODY_CHARS = 500_000
        const val MAX_TOTAL_BODY_CHARS = 20_000_000L
    }
}
