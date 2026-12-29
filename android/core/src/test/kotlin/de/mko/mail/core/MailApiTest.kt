/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MailApiTest {
    private val server = MockWebServer()
    private lateinit var api: MailApi

    @Before
    fun setUp() {
        server.start()
        api = MailApi(OkHttpClient(), Credentials(server.url("/nc/").toString(), "alice", "app-pw"))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun listsAccountsWithAppPasswordAndWithoutCsrfToken() = runTest {
        server.enqueue(json("""[{"id":7,"accountId":7,"name":"Work","emailAddress":"a@example.org","imapHost":"x"}]"""))

        val accounts = api.accounts()

        assertEquals(listOf(Account(7, "Work", "a@example.org")), accounts)
        val request = server.takeRequest()
        assertEquals("GET /nc/index.php/apps/mail/api/accounts HTTP/1.1", request.requestLine)
        assertEquals("Basic YWxpY2U6YXBwLXB3", request.getHeader("Authorization"))
        assertEquals("true", request.getHeader("OCS-APIRequest"))
    }

    @Test
    fun suggestsRecipientsButNoGroups() = runTest {
        server.enqueue(
            json(
                """[{"id":"c1","label":"Berta","email":"berta@example.org","photo":null,"source":"contacts"},
                {"id":5,"label":null,"email":"Berta@example.org","source":"collector"},
                {"id":6,"label":"Bernd","email":"bernd@example.org","source":"collector"},
                {"id":"nextcloud:be","label":"be (Nextcloud)","email":"nextcloud:be","source":"groups"}]""",
            ),
        )

        val suggestions = api.suggestRecipients("be & co")

        assertEquals(listOf(Address("Berta", "berta@example.org"), Address("Bernd", "bernd@example.org")), suggestions)
        assertEquals("be & co", server.takeRequest().requestUrl?.queryParameter("term"))
    }

    @Test
    fun listsMailboxesOfAnAccount() = runTest {
        server.enqueue(
            json(
                """{"id":7,"mailboxes":[
                {"databaseId":3,"accountId":7,"name":"INBOX","delimiter":".","specialUse":["inbox"],"specialRole":"inbox","unread":4},
                {"databaseId":4,"accountId":7,"name":"Lists.Dev","delimiter":".","specialUse":[],"specialRole":0,"unread":0}]}""",
            ),
        )

        val mailboxes = api.mailboxes(7)

        assertEquals(listOf(3, 4), mailboxes.map { it.id })
        assertEquals(4, mailboxes[0].unread)
        assertTrue(mailboxes[0].isInbox)
        assertFalse(mailboxes[1].isInbox)
        assertEquals("/nc/index.php/apps/mail/api/mailboxes?accountId=7", server.takeRequest().path)
    }

    @Test
    fun listsSingleMessagesBeforeACursor() = runTest {
        server.enqueue(
            json(
                """[{"databaseId":9,"mailboxId":3,"subject":"Hi","dateInt":1700,"tags":[],
                "flags":{"seen":false,"flagged":true,"hasAttachments":true,"important":false},
                "from":[{"label":"Bob","email":"bob@example.org"}],"previewText":null}]""",
            ),
        )

        val message = api.messages(3, limit = 20, before = 1800).single()

        assertEquals("Hi", message.subject)
        assertEquals(1700, message.sentAt)
        assertEquals(Flags(seen = false, flagged = true, hasAttachments = true), message.flags)
        assertEquals(Address("Bob", "bob@example.org"), message.from.single())
        assertEquals(
            "/nc/index.php/apps/mail/api/messages?mailboxId=3&limit=20&view=singleton&cursor=1800",
            server.takeRequest().path,
        )
    }

    @Test
    fun omitsTheCursorOnTheFirstPage() = runTest {
        server.enqueue(json("[]"))

        api.messages(3, limit = 20)

        assertEquals(
            "/nc/index.php/apps/mail/api/messages?mailboxId=3&limit=20&view=singleton",
            server.takeRequest().path,
        )
    }

    @Test
    fun loadsTheMessageBody() = runTest {
        server.enqueue(json("""{"uid":1,"hasHtmlBody":true,"body":"<p>Hi</p>"}"""))

        assertEquals(MessageBody("<p>Hi</p>", hasHtmlBody = true), api.body(9))
        assertEquals("/nc/index.php/apps/mail/api/messages/9/body", server.takeRequest().path)
    }

    @Test
    fun loadsWhatAReplyAndTheAttachmentListNeed() = runTest {
        server.enqueue(
            json(
                """{"uid":55,"messageId":"<m1@example.org>","mailboxId":12,"subject":"Plan","dateInt":1700,
                "from":[{"label":"Bob","email":"bob@example.org"}],"to":[],"cc":[],"replyTo":[],"signature":null,
                "hasHtmlBody":false,"body":"Hi","inlineAttachments":[],"scheduling":[],
                "attachments":[{"id":"2.1","messageId":55,"fileName":null,"mime":"image/png","size":1200,"cid":null,
                "disposition":"attachment","downloadUrl":"x","isImage":true}]}""",
            ),
        )

        val body = api.body(9)

        assertEquals("<m1@example.org>", body.messageId)
        assertEquals(12, body.mailboxId)
        assertEquals(1700L, body.sentAt)
        assertEquals("bob@example.org", body.from.single().email)
        assertEquals(Attachment("2.1", null, "image/png", 1200, uid = 55), body.attachments.single())
    }

    @Test
    fun syncAllowsTheInitialSyncOfAnUncachedMailbox() = runTest {
        server.enqueue(json("{}"))

        api.sync(3)

        val request = server.takeRequest()
        assertEquals("POST /nc/index.php/apps/mail/api/mailboxes/3/sync HTTP/1.1", request.requestLine)
        assertEquals("""{"ids":[],"init":true}""", request.body.readUtf8())
    }

    @Test
    fun marksAMessageAsSeen() = runTest {
        server.enqueue(json("[]"))

        api.setSeen(9, seen = true)

        val request = server.takeRequest()
        assertEquals("PUT /nc/index.php/apps/mail/api/messages/9/flags HTTP/1.1", request.requestLine)
        assertEquals("""{"flags":{"seen":true}}""", request.body.readUtf8())
    }

    @Test
    fun marksAMessageAsUnread() = runTest {
        server.enqueue(json("[]"))

        api.setSeen(9, seen = false)

        assertEquals("""{"flags":{"seen":false}}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun deletesAMessage() = runTest {
        server.enqueue(json("[]"))

        api.delete(9)

        assertEquals("DELETE /nc/index.php/apps/mail/api/messages/9 HTTP/1.1", server.takeRequest().requestLine)
    }

    @Test
    fun reportsARevokedAppPassword() {
        server.enqueue(MockResponse().setResponseCode(401))

        val error = assertThrows(HttpException::class.java) { runTest { api.accounts() } }

        assertEquals(401, error.code)
    }

    @Test
    fun letsTheServerSaveAnAttachment() = runTest {
        server.enqueue(json("[]"))

        api.saveToCloud(9, "2.1", "/Kunden \"A\"")

        val request = server.takeRequest()
        assertEquals("POST /nc/index.php/apps/mail/api/messages/9/attachment/2.1 HTTP/1.1", request.requestLine)
        assertEquals("""{"targetPath":"/Kunden \"A\""}""", request.body.readUtf8())
    }

    @Test
    fun reportsAnUnexpectedAnswer() {
        server.enqueue(MockResponse().setBody("<html>maintenance</html>"))

        assertThrows(IOException::class.java) { runTest { api.accounts() } }
    }

    @Test
    fun syncReturnsOnlyWhatChangedSinceTheLastSync() = runTest {
        server.enqueue(
            json(
                """{"newMessages":[{"databaseId":3,"mailboxId":9,"dateInt":300}],
                "changedMessages":[{"databaseId":2,"mailboxId":9,"dateInt":200,"flags":{"seen":true}}],
                "vanishedMessages":[1],"stats":{"total":2,"unread":1},"syncedAt":1700}""",
            ),
        )

        val changes = api.sync(9, knownIds = listOf(1, 2), changedSince = 1600)

        assertEquals(listOf(3), changes.added.map { it.id })
        assertEquals(listOf(2), changes.changed.map { it.id })
        assertEquals(listOf(1), changes.removedIds)
        assertEquals(1700L, changes.syncedAt)
        assertEquals("""{"ids":[1,2],"init":true,"changedSince":1600}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun anUnfinishedFirstSyncReportsNoChanges() = runTest {
        server.enqueue(json("""{"status":"fail","data":[]}""").setResponseCode(202))

        assertEquals(MailboxChanges(), api.sync(9))
    }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
}
