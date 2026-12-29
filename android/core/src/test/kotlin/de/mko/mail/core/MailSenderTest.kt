/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.ByteArrayOutputStream
import java.util.Collections
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MailSenderTest {
    private val work = Account(1, "Work", "work@example.org")
    private val home = Account(2, "Home", "home@example.org")
    private val responses = mutableMapOf<String, MockResponse>()
    private val requests = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    private val server = MockWebServer()
    private lateinit var api: MailApi
    private lateinit var sender: MailSender

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val key = "${request.method} ${request.path!!.substringAfter("/api/")}"
                requests += key to request.body.readUtf8()
                return responses[key] ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        api = MailApi(OkHttpClient(), Credentials(server.url("/").toString(), "alice", "pw"))
        sender = MailSender(api) { 1_700 }
        respond("POST drafts", 201, """{"status":"success","data":{"id":5,"attachments":[]}}""")
        respond("PUT drafts/5", 202, """{"status":"success","data":{"id":5,"attachments":[]}}""")
        respond("POST drafts/move/5", 202, "{}")
        respond("POST outbox/from-draft/5", 201, "{}")
        respond("POST outbox/5", 202, "{}")
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun sendsThroughADraftAndTheOutbox() = runTest {
        val saved = sender.save(draft())

        assertEquals(SendResult.SENT, sender.send(saved))
        assertEquals(listOf("POST drafts", "POST outbox/from-draft/5", "POST outbox/5"), keys())
        val sent = sentJson(0)
        assertEquals(JsonPrimitive(1), sent["accountId"])
        assertEquals(JsonPrimitive("Hello"), sent["subject"])
        assertEquals(JsonPrimitive("Hi"), sent["bodyPlain"])
        assertEquals(JsonNull, sent["bodyHtml"])
        assertEquals(JsonPrimitive(false), sent["isHtml"])
        assertEquals("bob@example.org", sent["to"]!!.jsonArray.single().jsonObject["email"]!!.jsonPrimitive.content)
        assertNull(sent["draftId"])
        assertEquals("""{"sendAt":1700}""", requests[1].second)
    }

    @Test
    fun attachesAFileFromNextcloudWithoutUploadingIt() = runTest {
        respond("POST drafts", 201, """{"data":{"id":5,"attachments":[{"id":8,"fileName":"a.pdf"}]}}""")

        val saved = sender.save(draft().copy(attachments = listOf(DraftAttachment.fromCloud("/Kunden/a.pdf"))))

        val sent = sentJson(0)["attachments"]!!.jsonArray.single().jsonObject
        assertEquals(JsonPrimitive("cloud"), sent["type"])
        assertEquals(JsonPrimitive("/Kunden/a.pdf"), sent["fileName"])
        assertEquals(listOf(DraftAttachment("local", "8", "a.pdf")), saved.attachments)
    }

    @Test
    fun doesNotSendWhenTheServerDroppedAFile() {
        respond("POST drafts", 201, """{"data":{"id":5,"attachments":[{"id":8,"fileName":"a.pdf"}]}}""")
        val files = listOf("/a.pdf", "/gone.pdf").map(DraftAttachment::fromCloud)

        val error = assertThrows(AttachmentLostException::class.java) { runTest { sender.save(draft().copy(attachments = files)) } }

        assertEquals(listOf("gone.pdf"), error.missing)
        assertEquals(5, error.draft.serverId)
        assertEquals(listOf("a.pdf"), error.draft.attachments.map { it.fileName })
    }

    @Test
    fun savesAgainUnderTheSameId() = runTest {
        sender.save(sender.save(draft()).copy(subject = "New"))

        assertEquals(listOf("POST drafts", "PUT drafts/5"), keys())
        assertEquals(JsonPrimitive("New"), sentJson(1)["subject"])
    }

    @Test
    fun keepsTheServerCopiesOfForwardedAttachments() = runTest {
        respond(
            "POST drafts", 201,
            """{"data":{"id":5,"attachments":[
            {"id":31,"type":"local","fileName":"a.pdf","mimeType":"application/pdf","disposition":"attachment"},
            {"id":32,"type":"local","fileName":"b.png","mimeType":"image/png","disposition":"inline"}]}}""",
        )
        val forward = draft().copy(attachments = listOf(DraftAttachment("message-attachment", "2", "a.pdf", 12, 55)))

        val saved = sender.save(forward)

        assertEquals("""[{"type":"message-attachment","id":"2","fileName":"a.pdf","mailboxId":12,"uid":55}]""", sentJson(0)["attachments"].toString())
        assertEquals(
            listOf(DraftAttachment("local", "31", "a.pdf"), DraftAttachment("local", "32", "b.png", hidden = true)),
            saved.attachments,
        )
    }

    @Test
    fun changesTheSenderOnlyAfterTheOriginalAccountCopiedItsAttachments() = runTest {
        sender.save(draft().copy(account = home, origin = work, replaces = 90))

        assertEquals(listOf("POST drafts", "PUT drafts/5"), keys())
        assertEquals(JsonPrimitive(1), sentJson(0)["accountId"])
        assertEquals(JsonPrimitive(90), sentJson(0)["draftId"])
        assertEquals(JsonPrimitive(2), sentJson(1)["accountId"])
    }

    @Test
    fun movesAStoredDraftToTheDraftsFolder() = runTest {
        sender.store(draft())

        assertEquals(listOf("POST drafts", "POST drafts/move/5"), keys())
    }

    @Test
    fun aMessageTheServerCouldNotDeliverYetStaysInTheOutbox() = runTest {
        respond("POST outbox/5", 500, "{}")
        respond("GET outbox/5", 200, """{"data":{"id":5,"status":10,"failed":false}}""")

        assertEquals(SendResult.QUEUED, sender.send(sender.save(draft())))
    }

    @Test
    fun aMessageTheServerGaveUpOnIsReportedAsFailed() = runTest {
        respond("POST outbox/5", 500, "{}")
        respond("GET outbox/5", 200, """{"data":{"id":5,"status":13,"failed":false}}""")
        assertEquals(SendResult.FAILED, sender.send(sender.save(draft())))

        respond("GET outbox/5", 200, """{"data":{"id":5,"status":10,"failed":true}}""")
        assertEquals(SendResult.FAILED, sender.send(sender.save(draft())))
    }

    @Test
    fun aLostAnswerIsResolvedByLookingIntoTheOutbox() = runTest {
        responses["POST outbox/5"] = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)

        assertEquals(SendResult.SENT, sender.send(sender.save(draft())))
    }

    @Test
    fun aMessageStaysQueuedWhenTheOutboxCannotBeRead() = runTest {
        respond("POST outbox/5", 500, "{}")
        respond("GET outbox/5", 503, "{}")

        assertEquals(SendResult.QUEUED, sender.send(sender.save(draft())))
    }

    @Test
    fun aRetryDoesNotSendAMessageTwice() {
        respond("PUT drafts/5", 404, "{}")

        assertThrows(DraftGoneException::class.java) { runTest { sender.save(draft().copy(serverId = 5)) } }

        respond("POST outbox/from-draft/5", 404, "{}")
        assertThrows(DraftGoneException::class.java) { runTest { sender.send(draft().copy(serverId = 5)) } }
        assertTrue(keys().none { it == "POST drafts" || it == "POST outbox/5" })
    }

    @Test
    fun uploadsAFile() = runTest {
        respond("POST attachments", 201, """{"id":31,"type":"local","fileName":"a.txt","mimeType":"text/plain","disposition":"attachment"}""")

        val uploaded = api.upload(1, "a.txt", "text/plain") { "content".byteInputStream() }

        assertEquals(DraftAttachment("local", "31", "a.txt"), uploaded)
        val body = requests.single().second
        assertTrue(body, body.contains("name=\"attachment\"; filename=\"a.txt\"\r\nContent-Type: text/plain"))
        assertTrue(body, body.contains("\r\n\r\ncontent\r\n"))
        assertTrue(body, body.contains("name=\"accountId\""))
    }

    @Test
    fun downloadsAnAttachment() = runTest {
        respond("GET messages/9/attachment/2.1", 200, "content")
        val target = ByteArrayOutputStream()

        api.download(9, "2.1", target)

        assertEquals("content", target.toString())
    }

    @Test
    fun reportsAFailedDownload() {
        val error = assertThrows(HttpException::class.java) { runTest { api.download(9, "2", ByteArrayOutputStream()) } }

        assertEquals(404, error.code)
    }

    private fun draft() = Draft(work, to = listOf(Address("Bob", "bob@example.org")), subject = "Hello", text = "Hi")

    private fun respond(key: String, code: Int, body: String) {
        responses[key] = MockResponse().setResponseCode(code).setBody(body)
    }

    private fun keys() = requests.map { it.first }

    private fun sentJson(index: Int): JsonObject = json.parseToJsonElement(requests[index].second).jsonObject
}
