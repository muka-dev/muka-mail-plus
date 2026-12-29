/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Account(
    val id: Int,
    val name: String?,
    @SerialName("emailAddress") val email: String,
    val signature: String? = null,
)

@Serializable
data class Mailbox(
    @SerialName("databaseId") val id: Int,
    val accountId: Int,
    val name: String,
    val delimiter: String? = null,
    val specialUse: List<String> = emptyList(),
    val unread: Int = 0,
) {
    val isInbox get() = "inbox" in specialUse
}

@Serializable
data class Address(val label: String? = null, val email: String? = null)

@Serializable
data class Flags(
    val seen: Boolean = false,
    val flagged: Boolean = false,
    val answered: Boolean = false,
    val hasAttachments: Boolean = false,
)

@Serializable
data class Message(
    @SerialName("databaseId") val id: Int,
    val mailboxId: Int,
    val subject: String? = null,
    @SerialName("dateInt") val sentAt: Long,
    val flags: Flags = Flags(),
    val from: List<Address> = emptyList(),
    val previewText: String? = null,
    val inReplyTo: String? = null,
)

@Serializable
data class MessageBody(
    @SerialName("body") val html: String = "",
    val hasHtmlBody: Boolean = false,
    val signature: String? = null,
    val messageId: String? = null,
    val mailboxId: Int = 0,
    val subject: String? = null,
    @SerialName("dateInt") val sentAt: Long = 0,
    val from: List<Address> = emptyList(),
    val replyTo: List<Address> = emptyList(),
    val to: List<Address> = emptyList(),
    val cc: List<Address> = emptyList(),
    val bcc: List<Address> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val inlineAttachments: List<Attachment> = emptyList(),
    val scheduling: List<CalendarPart> = emptyList(),
)

@Serializable
data class MailboxChanges(
    @SerialName("newMessages") val added: List<Message> = emptyList(),
    @SerialName("changedMessages") val changed: List<Message> = emptyList(),
    @SerialName("vanishedMessages") val removedIds: List<Int> = emptyList(),
    val syncedAt: Long? = null,
)

@Serializable
data class MailboxChanges(
    @SerialName("newMessages") val added: List<Message> = emptyList(),
    @SerialName("changedMessages") val changed: List<Message> = emptyList(),
    @SerialName("vanishedMessages") val removedIds: List<Int> = emptyList(),
    val syncedAt: Long? = null,
)
