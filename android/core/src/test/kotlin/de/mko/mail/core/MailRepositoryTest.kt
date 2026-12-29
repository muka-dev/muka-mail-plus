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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MailRepositoryTest {
    private val responses = mutableMapOf<String, MockResponse>()
    private val requests = Collections.synchronizedList(mutableListOf<String>())
    private val server = MockWebServer()
    private lateinit var repository: MailRepository

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val key = "${request.method} ${request.path!!.substringAfter("/api/")}"
                requests += key
                return responses[key] ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        repository = MailRepository(MailApi(OkHttpClient(), Credentials(server.url("/").toString(), "alice", "pw")))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun listsFoldersOfEveryAccountWithTheInboxFirst() = runTest {
        respond("GET accounts", "[${account(1)},${account(2)}]")
        respond("GET mailboxes?accountId=1", mailboxes(mailbox(11, 1, "Archive"), mailbox(12, 1, "Sent", "sent"), mailbox(13, 1, "INBOX", "inbox")))
        respond("GET mailboxes?accountId=2", mailboxes(mailbox(21, 2, "INBOX", "inbox")))

        val folders = repository.folders()

        assertEquals(listOf(1, 2), folders.map { it.account.id })
        assertEquals(listOf("INBOX", "Sent", "Archive"), folders[0].mailboxes.map { it.name })
    }

    @Test
    fun oneBrokenAccountDoesNotHideTheOthers() = runTest {
        respond("GET accounts", "[${account(1)},${account(2)}]")
        responses["GET mailboxes?accountId=1"] = MockResponse().setResponseCode(500)
        respond("GET mailboxes?accountId=2", mailboxes(mailbox(21, 2, "INBOX", "inbox")))

        val folders = repository.folders()

        assertTrue(folders[0].failed)
        assertFalse(folders[1].failed)
        assertEquals(1, folders[1].mailboxes.size)
    }

    @Test
    fun aRevokedPasswordIsNotTreatedAsABrokenAccount() {
        respond("GET accounts", "[${account(1)}]")
        responses["GET mailboxes?accountId=1"] = MockResponse().setResponseCode(401)

        val error = assertThrows(HttpException::class.java) { runTest { repository.folders() } }

        assertEquals(401, error.code)
    }

    @Test
    fun mergesAllInboxesNewestFirst() = runTest {
        respond("GET messages?mailboxId=11&limit=50&view=singleton", "[${message(1, 11, 300)},${message(2, 11, 100)}]")
        respond("GET messages?mailboxId=21&limit=50&view=singleton", "[${message(3, 21, 200)}]")

        val page = repository.unifiedInbox(listOf(folders(1, 11), folders(2, 21)), refresh = false)

        assertEquals(listOf(1, 3, 2), page.items.map { it.message.id })
        assertEquals(listOf(1, 2, 1), page.items.map { it.account.id })
        assertTrue(requests.none { it.startsWith("POST") })
    }

    @Test
    fun refreshSyncsBeforeListing() = runTest {
        respond("POST mailboxes/11/sync", "{}")
        respond("GET messages?mailboxId=11&limit=50&view=singleton", "[]")

        repository.unifiedInbox(listOf(folders(1, 11)), refresh = true)

        assertEquals(listOf("POST mailboxes/11/sync", "GET messages?mailboxId=11&limit=50&view=singleton"), requests.toList())
    }

    @Test
    fun showsCachedMessagesWhenTheSyncFails() = runTest {
        responses["POST mailboxes/11/sync"] = MockResponse().setResponseCode(503)
        respond("GET messages?mailboxId=11&limit=50&view=singleton", "[${message(1, 11, 300)}]")

        val page = repository.unifiedInbox(listOf(folders(1, 11)), refresh = true)

        assertEquals(listOf(1), page.items.map { it.message.id })
        assertEquals(listOf(1), page.failedAccounts.map { it.id })
    }

    @Test
    fun syncsAMailboxTheServerHasNotCachedYet() = runTest {
        var synced = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.method == "POST" -> MockResponse().setBody("{}").also { synced = true }
                synced -> MockResponse().setBody("[${message(1, 11, 300)}]")
                else -> MockResponse().setResponseCode(400)
            }
        }

        val items = repository.page(account(1, "x"), inbox(11, 1))

        assertEquals(listOf(1), items.map { it.message.id })
    }

    @Test
    fun loadsOlderMessagesOfAMailbox() = runTest {
        respond("GET messages?mailboxId=11&limit=50&view=singleton&cursor=300", "[${message(2, 11, 100)}]")

        val items = repository.page(account(1, "x"), inbox(11, 1), before = 300)

        assertEquals(listOf(2), items.map { it.message.id })
    }

    private fun respond(key: String, body: String) {
        responses[key] = MockResponse().setBody(body)
    }

    private fun account(id: Int, name: String) = Account(id, name, "$id@example.org")

    private fun inbox(id: Int, accountId: Int) = Mailbox(id, accountId, "INBOX", ".", listOf("inbox"))

    private fun folders(accountId: Int, inboxId: Int) =
        AccountFolders(account(accountId, "x"), listOf(inbox(inboxId, accountId)))

    private fun account(id: Int) = """{"id":$id,"name":"A$id","emailAddress":"$id@example.org"}"""

    private fun mailboxes(vararg items: String) = """{"mailboxes":[${items.joinToString(",")}]}"""

    private fun mailbox(id: Int, accountId: Int, name: String, use: String? = null) =
        """{"databaseId":$id,"accountId":$accountId,"name":"$name","delimiter":".","specialUse":[${use?.let { "\"$it\"" }.orEmpty()}]}"""

    private fun message(id: Int, mailboxId: Int, sentAt: Int) =
        """{"databaseId":$id,"mailboxId":$mailboxId,"dateInt":$sentAt,"subject":"S$id"}"""
}
