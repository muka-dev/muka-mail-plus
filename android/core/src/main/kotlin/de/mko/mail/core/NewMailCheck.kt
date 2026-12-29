/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/** What the last check saw in one inbox. [known] maps message ids to their date. */
@Serializable
data class InboxMark(val known: Map<Int, Long>, val highestId: Int, val syncedAt: Long?)

data class NewMail(val newMail: List<InboxItem>, val marks: Map<Int, InboxMark>)

class NewMailCheck(private val api: MailApi) {
    suspend fun run(marks: Map<Int, InboxMark>): NewMail {
        val found = mutableListOf<InboxItem>()
        val updated = marks.toMutableMap()
        for (account in api.accounts()) {
            val inboxes = orNull { api.mailboxes(account.id) }.orEmpty().filter { it.isInbox }
            for (inbox in inboxes) {
                val mark = marks[inbox.id]
                val changes = orNull { api.changes(inbox.id, mark.idsToSend(), mark?.syncedAt) } ?: continue
                // The server answers like this while it is still caching the mailbox for the first time.
                if (changes.syncedAt == null && changes.newMessages.isEmpty()) continue
                if (mark != null) {
                    found += changes.newMessages
                        .filter { it.id > mark.highestId && !it.flags.seen }
                        .map { InboxItem(account, it) }
                }
                updated[inbox.id] = mark.after(changes)
            }
        }
        return NewMail(found.sortedByDescending { it.message.sentAt }, updated)
    }

    // The server returns everything newer than the oldest known message, so a single known
    // message with a wrong future date would hide all new mail.
    private fun InboxMark?.idsToSend(): List<Int> =
        this?.known?.keys?.toList()?.takeIf { it.size >= MIN_KNOWN }.orEmpty()

    private fun InboxMark?.after(changes: MailboxChanges): InboxMark {
        val known = this?.known.orEmpty() - changes.vanishedMessages.toSet() +
            changes.newMessages.associate { it.id to it.sentAt }
        return InboxMark(
            known = known.entries.sortedByDescending { it.value }.take(MAX_KNOWN).associate { it.toPair() },
            highestId = maxOf(this?.highestId ?: 0, changes.newMessages.maxOfOrNull { it.id } ?: 0),
            syncedAt = changes.syncedAt,
        )
    }

    private suspend fun <T> orNull(request: suspend () -> T): T? = try {
        request()
    } catch (e: IOException) {
        if (e is HttpException && e.code == MailRepository.UNAUTHORIZED) throw e
        null
    }

    private companion object {
        const val MIN_KNOWN = 10
        const val MAX_KNOWN = 20
    }
}

fun encodeMarks(marks: Map<Int, InboxMark>): String = json.encodeToString(marks)

fun decodeMarks(text: String): Map<Int, InboxMark> = try {
    decode(text)
} catch (_: IOException) {
    emptyMap()
}
