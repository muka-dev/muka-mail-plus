/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftTest {
    private val me = Account(7, "Me", "me@example.org")
    private val alice = Address("Alice", "alice@example.org")
    private val bob = Address("Bob", "bob@example.org")
    private val myself = Address("Me", "Me@example.org")
    private val file = Attachment("2", "report.pdf", "application/pdf", 1200, uid = 55)
    private val logo = Attachment("3", "logo.png", "image/png", 90, uid = 55)

    @Test
    fun repliesToTheSenderInTheSameThread() {
        val draft = body().toReply(me, all = false, quoteHeader = "Alice wrote:")

        assertEquals(listOf(alice), draft.to)
        assertEquals(emptyList<Address>(), draft.cc)
        assertEquals("Re: Plan", draft.subject)
        assertEquals("<m1@example.org>", draft.inReplyTo)
        assertEquals(7, draft.account.id)
        assertEquals("", draft.text)
    }

    @Test
    fun prefersTheReplyToHeader() {
        val draft = body().copy(replyTo = listOf(bob)).toReply(me, all = false, quoteHeader = "")

        assertEquals(listOf(bob), draft.to)
    }

    @Test
    fun followsUpWithTheRecipientsOfAnOwnMessage() {
        val draft = body().copy(from = listOf(myself), to = listOf(bob)).toReply(me, all = false, quoteHeader = "")

        assertEquals(listOf(bob), draft.to)
    }

    @Test
    fun repliesToAllOnceAndNotToMyself() {
        val draft = body().copy(to = listOf(myself, bob, alice), cc = listOf(myself, bob, Address("Cy", "cy@example.org")))
            .toReply(me, all = true, quoteHeader = "")

        assertEquals(listOf(alice, bob), draft.to)
        assertEquals(listOf("cy@example.org"), draft.cc.map { it.email })
    }

    @Test
    fun aMessageToMyselfIsAnsweredToMyself() {
        val own = body().copy(from = listOf(myself), to = listOf(myself))

        assertEquals(listOf(myself), own.toReply(me, all = true, quoteHeader = "").to)
        assertEquals(listOf(myself), own.toReply(me, all = false, quoteHeader = "").to)
    }

    @Test
    fun doesNotRepeatTheSubjectPrefix() {
        assertEquals("AW: Plan", body().copy(subject = "AW: Plan").toReply(me, all = false, quoteHeader = "").subject)
        assertEquals("WG: Plan", body().copy(subject = "WG: Plan").toForward(me, quoteHeader = "").subject)
        assertEquals("Fwd: Re: Plan", body().copy(subject = "Re: Plan").toForward(me, quoteHeader = "").subject)
    }

    @Test
    fun aReplyCarriesOnlyTheImagesOfTheQuote() {
        val draft = body().toReply(me, all = false, quoteHeader = "")

        assertEquals(listOf(DraftAttachment("message-attachment-inline", "3", "logo.png", 12, 55, hidden = true)), draft.attachments)
    }

    @Test
    fun aForwardCarriesAllAttachmentsAndNoThread() {
        val draft = body().toForward(me, quoteHeader = "")

        assertEquals(
            listOf(
                DraftAttachment("message-attachment", "2", "report.pdf", 12, 55),
                DraftAttachment("message-attachment-inline", "3", "logo.png", 12, 55, hidden = true),
            ),
            draft.attachments,
        )
        assertEquals(emptyList<Address>(), draft.to)
        assertNull(draft.inReplyTo)
    }

    @Test
    fun aForwardedInvitationKeepsItsCalendarPart() {
        val draft = body().copy(attachments = emptyList(), inlineAttachments = emptyList(), scheduling = listOf(CalendarPart("4", 55)))
            .toForward(me, quoteHeader = "")

        assertEquals(listOf(DraftAttachment("message-attachment", "4", "event.ics", 12, 55)), draft.attachments)
    }

    @Test
    fun quotesHtmlWithoutItsStyleSheet() {
        val draft = body().copy(html = "<style>p{color:red}</style><p>Hi</p>").toReply(me, all = false, quoteHeader = "\"A\" <a@example.org>")

        assertEquals(
            "<div class=\"quote\">&quot;A&quot; &lt;a@example.org&gt;<br><blockquote><p>Hi</p></blockquote></div>",
            draft.quote,
        )
    }

    @Test
    fun quotesTheLinesOfAPlainMessage() {
        val draft = body().copy(html = "a &lt; b\nnext", hasHtmlBody = false).toReply(me, all = false, quoteHeader = "")

        assertTrue(draft.quote!!.contains("<blockquote>a &lt; b<br>next</blockquote>"))
    }

    @Test
    fun sendsTextWithoutAQuoteAsPlainText() {
        val draft = Draft(me, text = "1 < 2\nbye")

        assertFalse(draft.isHtml)
        assertEquals("1 < 2\nbye", draft.content)
    }

    @Test
    fun sendsTextWithAQuoteAsEscapedHtml() {
        val draft = Draft(me, text = "1 < 2\nbye", quote = "<div class=\"quote\">x</div>")

        assertTrue(draft.isHtml)
        assertEquals("<p>1 &lt; 2<br>bye</p><div class=\"quote\">x</div>", draft.content)
    }

    @Test
    fun reopensADraftWithItsQuote() {
        val stored = body().copy(html = "<p>1 &lt; 2<br />bye</p><div class=\"quote\">Alice<br /><blockquote>x</blockquote></div>")

        val draft = stored.toDraft(me, messageId = 90, inReplyTo = "<m0@example.org>")

        assertEquals("1 < 2\nbye", draft.text)
        assertEquals("<div class=\"quote\">Alice<br /><blockquote>x</blockquote></div>", draft.quote)
        assertEquals(90, draft.replaces)
        assertEquals("<m0@example.org>", draft.inReplyTo)
        assertEquals("Plan", draft.subject)
        assertEquals(2, draft.attachments.size)
    }

    @Test
    fun reopensAPlainDraftWithItsSignature() {
        val stored = body().copy(html = "see <a href=\"https://a.org\">https://a.org</a>\n\nbye", signature = "Me &amp; you", hasHtmlBody = false)

        val draft = stored.toDraft(me, messageId = 90, inReplyTo = null)

        assertEquals("see https://a.org\n\nbye\n-- \nMe & you", draft.text)
        assertNull(draft.quote)
    }

    @Test
    fun turnsHtmlIntoReadableText() {
        assertEquals("Hi you\n\nä €\n\n- one\n- two", "<h1>Hi\n  you</h1><p>&#228;&nbsp;&#x20ac;</p><ul><li>one</li><li>two</li></ul>".htmlToText())
    }

    @Test
    fun startsWithTheSignatureOfTheAccount() {
        val signed = me.copy(signature = "<p>Me<br>Example Ltd</p>")

        assertEquals("\n\n-- \nMe\nExample Ltd", newDraft(signed).text)
        assertEquals(newDraft(signed).text, body().toReply(signed, all = false, quoteHeader = "").text)
        assertEquals(newDraft(signed).text, body().toForward(signed, quoteHeader = "").text)
        assertEquals("", newDraft(me.copy(signature = "<p></p>")).text)
    }

    @Test
    fun changingTheSenderChangesOnlyTheSignature() {
        val signed = me.copy(signature = "Me")
        val other = Account(8, "Other", "other@example.org", signature = "Other")

        val changed = newDraft(signed).copy(text = "Hello\n\n-- \nMe").from(other)

        assertEquals("Hello\n\n-- \nOther", changed.text)
        assertEquals(other, changed.account)
        assertEquals(signed, changed.origin)
        assertEquals("Hello\n\n-- \nOther", newDraft(me).copy(text = "Hello").from(other).text)
        assertEquals("My own ending", newDraft(signed).copy(text = "My own ending").from(other).text)
    }

    private fun body() = MessageBody(
        html = "<p>Hi</p>",
        hasHtmlBody = true,
        messageId = "<m1@example.org>",
        mailboxId = 12,
        subject = "Plan",
        from = listOf(alice),
        to = listOf(myself),
        attachments = listOf(file),
        inlineAttachments = listOf(logo),
    )
}
