/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

data class Draft(
    val account: Account,
    val to: List<Address> = emptyList(),
    val cc: List<Address> = emptyList(),
    val bcc: List<Address> = emptyList(),
    val subject: String = "",
    val text: String = "",
    val quote: String? = null,
    val attachments: List<DraftAttachment> = emptyList(),
    val inReplyTo: String? = null,
    val origin: Account = account,
    val replaces: Int? = null,
    val serverId: Int? = null,
) {
    val isHtml get() = quote != null
    val content get() = if (quote == null) text else "<p>${text.escapeHtml().replace("\n", "<br>")}</p>$quote"
}

fun newDraft(account: Account) = Draft(account, text = account.signatureBlock)

fun Draft.from(sender: Account): Draft {
    val old = account.signatureBlock
    return copy(account = sender, text = if (text.endsWith(old)) text.removeSuffix(old) + sender.signatureBlock else text)
}

private val Account.signatureBlock: String
    get() = signature?.htmlToText()?.ifEmpty { null }?.let { "\n\n-- \n$it" }.orEmpty()

fun MessageBody.toReply(account: Account, all: Boolean, quoteHeader: String): Draft {
    val sender = replyTo.ifEmpty { from }
    val others = sender.withoutOwn(account)
    val recipients = when {
        all -> (others + to.withoutOwn(account)).distinctBy { it.email?.lowercase() }
        else -> others.ifEmpty { to.withoutOwn(account) }
    }.ifEmpty { sender }
    val known = recipients.map { it.email?.lowercase() }
    return Draft(
        account = account,
        to = recipients,
        cc = if (all) cc.withoutOwn(account).filterNot { it.email?.lowercase() in known } else emptyList(),
        subject = prefixedSubject("Re", REPLY_PREFIXES),
        text = account.signatureBlock,
        quote = quote(quoteHeader),
        attachments = inlineImages(),
        inReplyTo = messageId,
    )
}

fun MessageBody.toForward(account: Account, quoteHeader: String) = Draft(
    account = account,
    subject = prefixedSubject("Fwd", FORWARD_PREFIXES),
    text = account.signatureBlock,
    quote = quote(quoteHeader),
    attachments = files() + inlineImages(),
)

fun MessageBody.toDraft(account: Account, messageId: Int, inReplyTo: String?): Draft {
    val quoteStart = if (hasHtmlBody) html.indexOf(QUOTE_START) else -1
    val written = if (quoteStart < 0) html else html.take(quoteStart)
    return Draft(
        account = account,
        to = to,
        cc = cc,
        bcc = bcc,
        subject = subject.orEmpty(),
        text = if (hasHtmlBody) written.htmlToText() else plainText(),
        quote = if (quoteStart < 0) null else html.drop(quoteStart),
        attachments = files() + inlineImages(),
        inReplyTo = inReplyTo,
        replaces = messageId,
    )
}

private fun MessageBody.plainText(): String {
    val signature = signature?.ifBlank { null } ?: return html.stripTags()
    return "${html.stripTags()}\n-- \n${signature.stripTags()}"
}

private fun MessageBody.quote(header: String): String {
    val original = if (hasHtmlBody) html.withoutStyleSheets() else html.replace("\n", "<br>")
    return "$QUOTE_START${header.escapeHtml()}<br><blockquote>$original</blockquote></div>"
}

private fun MessageBody.files(): List<DraftAttachment> {
    val files = attachments.map { DraftAttachment("message-attachment", it.id, it.fileName, mailboxId, it.uid) }
    if (attachments.any { it.mime == "text/calendar" }) return files
    return files + scheduling.map { DraftAttachment("message-attachment", it.id, "event.ics", mailboxId, it.uid) }
}

private fun MessageBody.inlineImages() =
    inlineAttachments.map { DraftAttachment("message-attachment-inline", it.id, it.fileName, mailboxId, it.uid, hidden = true) }

private fun MessageBody.prefixedSubject(prefix: String, known: Set<String>): String {
    val original = subject.orEmpty()
    return if (original.substringBefore(':', "").trim().lowercase() in known) original else "$prefix: $original"
}

private fun List<Address>.withoutOwn(account: Account) = filterNot { it.email.equals(account.email, ignoreCase = true) }

private const val QUOTE_START = "<div class=\"quote\">"
private val REPLY_PREFIXES = setOf("re", "aw", "antw", "sv", "vs", "odp", "ref", "res", "rif")
private val FORWARD_PREFIXES = setOf("fwd", "fw", "wg", "tr", "rv", "vl", "doorst")
