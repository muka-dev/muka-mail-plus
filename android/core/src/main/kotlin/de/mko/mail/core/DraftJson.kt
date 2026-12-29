/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
internal class Envelope<T>(val data: T)

@Serializable
internal class StoredDraft(val id: Int, val attachments: List<LocalAttachment> = emptyList())

@Serializable
internal class QueuedMessage(val status: Int? = null, val failed: Boolean = false)

@Serializable
internal class LocalAttachment(val id: Int, val fileName: String? = null, val disposition: String? = null) {
    fun toDraftAttachment() = DraftAttachment("local", "$id", fileName, hidden = disposition == "inline")
}

@Serializable
private class DraftRequest(
    val accountId: Int,
    val to: List<Address>,
    val cc: List<Address>,
    val bcc: List<Address>,
    val subject: String,
    val isHtml: Boolean,
    val bodyPlain: String?,
    val bodyHtml: String?,
    val editorBody: String?,
    val attachments: List<DraftAttachment>,
    val smimeSign: Boolean,
    val smimeEncrypt: Boolean,
    val inReplyToMessageId: String? = null,
    val draftId: Int? = null,
)

internal fun Draft.toRequest(draftId: Int?): String = json.encodeToString(
    DraftRequest(
        accountId = account.id,
        to = to,
        cc = cc,
        bcc = bcc,
        subject = subject,
        isHtml = isHtml,
        bodyPlain = content.takeUnless { isHtml },
        bodyHtml = content.takeIf { isHtml },
        editorBody = null,
        attachments = attachments,
        smimeSign = false,
        smimeEncrypt = false,
        inReplyToMessageId = inReplyTo,
        draftId = draftId,
    ),
)
