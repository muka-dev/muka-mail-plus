/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException

enum class SendResult { SENT, QUEUED, FAILED }

/** The server no longer has the draft: an earlier attempt may have sent it although its answer was lost. */
class DraftGoneException(cause: HttpException) : IOException("Draft is gone", cause)

/** The server drops files it cannot read without an error. The [draft] is saved, but without the [missing] files. */
class AttachmentLostException(val draft: Draft, val missing: List<String>) : IOException("Attachment is missing")

class MailSender(private val api: MailApi, private val now: () -> Long = { System.currentTimeMillis() / 1_000 }) {
    suspend fun save(draft: Draft): Draft {
        if (draft.serverId != null) return draft.updatedBy { api.updateDraft(draft.serverId, draft) }
        // Only the original account can read the forwarded attachments and delete the replaced draft.
        val created = draft.updatedBy { api.createDraft(draft.copy(account = draft.origin)) }
        return if (draft.account.id == draft.origin.id) created else save(created)
    }

    suspend fun store(draft: Draft) {
        api.moveDraft(save(draft).serverId!!)
    }

    /** Once the draft is in the outbox the server retries by itself, so later failures must not ask for a resend. */
    suspend fun send(draft: Draft): SendResult {
        val id = requireNotNull(draft.serverId) { "Save the draft first" }
        orGone { api.queueDraft(id, now()) }
        return try {
            api.sendQueued(id)
            SendResult.SENT
        } catch (_: IOException) {
            lookUp(id)
        }
    }

    private suspend fun lookUp(id: Int): SendResult = try {
        val message = api.queued(id)
        if (message.failed || message.status == STATUS_UNCLEAR) SendResult.FAILED else SendResult.QUEUED
    } catch (e: IOException) {
        if (e is HttpException && e.code == NOT_FOUND) SendResult.SENT else SendResult.QUEUED
    }

    private suspend fun Draft.updatedBy(request: suspend () -> StoredDraft): Draft {
        val stored = if (serverId == null) request() else orGone(request)
        val saved = copy(serverId = stored.id, attachments = stored.attachments.map { it.toDraftAttachment() })
        val stillThere = saved.attachments.map { it.displayName }.toMutableList()
        val missing = attachments.filter { it.isCloudFile }.map { it.displayName }.filterNot(stillThere::remove)
        if (missing.isNotEmpty()) throw AttachmentLostException(saved, missing)
        return saved
    }

    private suspend fun <T> orGone(request: suspend () -> T): T = try {
        request()
    } catch (e: HttpException) {
        throw if (e.code == NOT_FOUND) DraftGoneException(e) else e
    }

    private companion object {
        const val NOT_FOUND = 404
        const val STATUS_UNCLEAR = 13
    }
}
