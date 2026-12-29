/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.util.Collections
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NewMailCheckTest {
    private val responses = mutableMapOf<String, MockResponse>()
    private val syncBodies = Collections.synchronizedList(mutableListOf<String>())
    private val server = MockWebServer()
    private lateinit var check: NewMailCheck

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "POST") syncBodies += request.body.readUtf8()
                return responses["${request.method} ${request.path!!.substringAfter("/api/")}"]
                    ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        check = NewMailCheck(MailApi(OkHttpClient(), Credentials(server.url("/").toString(), "alice", "pw")))
        respond("GET accounts", "[{\"id\":1,\"name\":\"A\",\"emailAddress\":\"a@example.org\"}]")
        respond("GET mailboxes?accountId=1", mailboxes(1, 11))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun theFirstCheckOnlyRemembersWhatIsThere() = runTest {
        sync(11, listOf(message(5, 500), message(4, 400)), syncedAt = 1000)

        val result = check.run(emptyMap())

        assertEquals(emptyList<InboxItem>(), result.newMail)
        assertEquals(InboxMark(mapOf(5 to 500L, 4 to 400L), highestId = 5, syncedAt = 1000), result.marks[11])
    }

    @Test
    fun reportsUnreadMailThatArrivedSinceTheLastCheckNewestFirst() = runTest {
        sync(11, listOf(message(6, 600), message(7, 700), message(8, 650, seen = true)), syncedAt = 2000)

        val result = check.run(mapOf(11 to mark(1..5)))

        assertEquals(listOf(7, 6), result.newMail.map { it.message.id })
        assertEquals(8, result.marks.getValue(11).highestId)
    }

    @Test
    fun asksTheServerOnlyForChanges() = runTest {
        sync(11, emptyList(), syncedAt = 2000)

        check.run(mapOf(11 to mark(1..12)))

        assertEquals("""{"ids":[1,2,3,4,5,6,7,8,9,10,11,12],"init":true,"changedSince":1000}""", syncBodies.single())
    }

    @Test
    fun startsFromTheFirstPageWhenFewKnownMessagesAreLeft() = runTest {
        sync(11, listOf(message(3, 300), message(20, 200)), syncedAt = 2000)

        val result = check.run(mapOf(11 to InboxMark(mapOf(4 to 9999L), highestId = 19, syncedAt = 1000)))

        assertEquals("""{"ids":[],"init":true,"changedSince":1000}""", syncBodies.single())
        assertEquals(listOf(20), result.newMail.map { it.message.id })
    }

    @Test
    fun reportsTheFirstMailOfAnEmptyInbox() = runTest {
        sync(11, listOf(message(1, 100)), syncedAt = 2000)

        val result = check.run(mapOf(11 to InboxMark(emptyMap(), highestId = 0, syncedAt = 1000)))

        assertEquals(listOf(1), result.newMail.map { it.message.id })
    }

    @Test
    fun anInboxTheServerHasJustStartedToCacheIsNotRememberedAsEmpty() = runTest {
        sync(11, emptyList(), syncedAt = null)

        assertTrue(check.run(emptyMap()).marks.isEmpty())
    }

    @Test
    fun remembersOnlyTheNewestMessagesByDateAndForgetsVanishedOnes() = runTest {
        sync(11, listOf(message(31, 1), message(32, 9000)), syncedAt = 2000, vanished = listOf(30))

        val known = check.run(mapOf(11 to mark(11..30))).marks.getValue(11).known

        assertEquals(20, known.size)
        assertEquals((11..29).toSet() + 32, known.keys)
    }

    @Test
    fun aFailingInboxKeepsItsMarkAndDoesNotStopTheOthers() = runTest {
        respond("GET mailboxes?accountId=1", mailboxes(1, 11, 12))
        responses["POST mailboxes/11/sync"] = MockResponse().setResponseCode(503)
        sync(12, listOf(message(7, 700, mailboxId = 12)), syncedAt = 2000)
        val before = mapOf(11 to mark(1..5), 12 to mark(1..5))

        val result = check.run(before)

        assertEquals(before[11], result.marks[11])
        assertEquals(listOf(7), result.newMail.map { it.message.id })
    }

    @Test
    fun aRevokedPasswordEndsTheCheck() {
        responses["POST mailboxes/11/sync"] = MockResponse().setResponseCode(401)

        val error = assertThrows(HttpException::class.java) { runTest { check.run(emptyMap()) } }

        assertEquals(401, error.code)
    }

    @Test
    fun marksSurviveBeingStored() {
        val marks = mapOf(11 to mark(1..3))

        assertEquals(marks, decodeMarks(encodeMarks(marks)))
        assertEquals(emptyMap<Int, InboxMark>(), decodeMarks("broken"))
    }

    private fun mark(ids: IntRange) = InboxMark(ids.associateWith { it * 100L }, highestId = ids.last, syncedAt = 1000)

    private fun respond(key: String, body: String) {
        responses[key] = MockResponse().setBody(body)
    }

    private fun sync(mailboxId: Int, messages: List<String>, syncedAt: Long?, vanished: List<Int> = emptyList()) =
        respond("POST mailboxes/$mailboxId/sync", """{"newMessages":$messages,"changedMessages":[],"vanishedMessages":$vanished,"syncedAt":$syncedAt}""")

    private fun message(id: Int, sentAt: Long, seen: Boolean = false, mailboxId: Int = 11) =
        """{"databaseId":$id,"mailboxId":$mailboxId,"dateInt":$sentAt,"flags":{"seen":$seen}}"""

    private fun mailboxes(accountId: Int, vararg ids: Int) =
        ids.joinToString(",", """{"mailboxes":[""", "]}") {
            """{"databaseId":$it,"accountId":$accountId,"name":"INBOX","specialUse":["inbox"]}"""
        }
}
