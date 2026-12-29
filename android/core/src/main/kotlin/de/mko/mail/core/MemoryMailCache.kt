/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import de.mko.mail.core.MailCache.Companion.MAX_BODY_CHARS
import de.mko.mail.core.MailCache.Companion.MAX_MESSAGES_PER_MAILBOX
import de.mko.mail.core.MailCache.Companion.MAX_TOTAL_BODY_CHARS
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Keeps mail for the lifetime of the process, for callers without storage and for tests. */
class MemoryMailCache : MailCache {
    private val mutex = Mutex()
    private var folders = emptyList<AccountFolders>()
    private val messages = mutableMapOf<Int, Message>()
    private val syncTimes = mutableMapOf<Int, Long?>()
    private val bodies = LinkedHashMap<Int, String?>(16, 0.75f, true)

    override suspend fun folders() = mutex.withLock { folders }

    override suspend fun saveFolders(folders: List<AccountFolders>) = mutex.withLock {
        this.folders = folders
        val known = folders.flatMapTo(mutableSetOf()) { entry -> entry.mailboxes.map { it.id } }
        syncTimes.keys.retainAll(known)
        messages.values.removeAll { it.mailboxId !in known }
        dropOrphanedBodies()
    }

    override suspend fun messages(mailboxId: Int, limit: Int, before: Long?) = mutex.withLock {
        newest(mailboxId).filter { before == null || it.sentAt < before }.take(limit)
    }

    override suspend fun saveMessages(messages: List<Message>) = mutex.withLock { store(messages) }

    override suspend fun deleteMessages(ids: List<Int>) = mutex.withLock {
        messages.keys.removeAll(ids.toSet())
        dropOrphanedBodies()
    }

    override suspend fun syncedAt(mailboxId: Int) = mutex.withLock { syncTimes[mailboxId] }

    override suspend fun saveSync(mailboxId: Int, saved: List<Message>, removedIds: List<Int>, syncedAt: Long?) =
        mutex.withLock {
            messages.keys.removeAll(removedIds.toSet())
            store(saved)
            syncTimes[mailboxId] = syncedAt
        }

    override suspend fun body(messageId: Int) = mutex.withLock { bodies[messageId]?.let(::bodyFromCacheJson) }

    override suspend fun saveBody(messageId: Int, body: MessageBody) = mutex.withLock {
        val text = body.toCacheJson()
        if (messageId !in messages) return@withLock
        bodies[messageId] = text.takeIf { it.length <= MAX_BODY_CHARS }
        var excess = bodies.values.sumOf { it.orEmpty().length.toLong() } - MAX_TOTAL_BODY_CHARS
        for (entry in bodies) {
            if (excess <= 0) break
            excess -= entry.value.orEmpty().length
            entry.setValue(null)
        }
    }

    override suspend fun idsWithoutBody(mailboxId: Int, newest: Int) = mutex.withLock {
        newest(mailboxId).take(newest).map { it.id }.filter { it !in bodies }
    }

    override suspend fun clear() = mutex.withLock {
        folders = emptyList()
        messages.clear()
        syncTimes.clear()
        bodies.clear()
    }

    private fun store(added: List<Message>) {
        added.associateByTo(messages) { it.id }
        for (mailboxId in added.mapTo(mutableSetOf()) { it.mailboxId }) {
            newest(mailboxId).drop(MAX_MESSAGES_PER_MAILBOX).forEach { messages.remove(it.id) }
        }
        dropOrphanedBodies()
    }

    private fun newest(mailboxId: Int) = messages.values.filter { it.mailboxId == mailboxId }
        .sortedWith(compareByDescending<Message> { it.sentAt }.thenByDescending { it.id })

    private fun dropOrphanedBodies() {
        bodies.keys.retainAll(messages.keys)
    }
}
