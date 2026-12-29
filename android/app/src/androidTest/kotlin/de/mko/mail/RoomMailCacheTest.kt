/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.Account
import de.mko.mail.core.AccountFolders
import de.mko.mail.core.Flags
import de.mko.mail.core.MailCache
import de.mko.mail.core.Mailbox
import de.mko.mail.core.Message
import de.mko.mail.core.MessageBody
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMailCacheTest {
    private val database = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        MailDatabase::class.java,
    ).build()
    private val cache: MailCache = RoomMailCache(database)
    private val account = Account(1, "Work", "a@example.org")
    private val inbox = Mailbox(11, 1, "INBOX", ".", listOf("inbox"))

    @After
    fun tearDown() = database.close()

    @Test
    fun returnsMessagesOfOneFolderNewestFirst() = runBlocking {
        cache.saveMessages(listOf(message(1, 100), message(2, 300), message(3, 200), message(4, 400, mailboxId = 12)))

        assertEquals(listOf(2, 3, 1), ids(cache.messages(11, limit = 10)))
        assertEquals(listOf(2, 3), ids(cache.messages(11, limit = 2)))
        assertEquals(listOf(3, 1), ids(cache.messages(11, limit = 10, before = 300)))
    }

    @Test
    fun aSyncAddsUpdatesAndRemovesMessages() = runBlocking {
        cache.saveMessages(listOf(message(1, 100), message(2, 200)))
        cache.saveBody(1, MessageBody("one"))
        cache.saveBody(2, MessageBody("two"))

        cache.saveSync(11, listOf(message(2, 200, seen = true), message(3, 300)), listOf(1), syncedAt = 1700)

        val messages = cache.messages(11, limit = 10)
        assertEquals(listOf(3, 2), ids(messages))
        assertEquals(true, messages[1].flags.seen)
        assertEquals(1700L, cache.syncedAt(11))
        assertNull(cache.body(1))
        assertEquals("two", cache.body(2)?.html)
    }

    @Test
    fun keepsOnlyTheNewestMessagesOfAFolder() = runBlocking {
        val limit = MailCache.MAX_MESSAGES_PER_MAILBOX
        cache.saveMessages(listOf(message(1, 1)))
        cache.saveBody(1, MessageBody("old"))

        cache.saveMessages((2..limit + 1).map { message(it, it.toLong()) })

        val messages = cache.messages(11, limit = 1000)
        assertEquals(limit, messages.size)
        assertEquals(2, messages.last().id)
        assertNull(cache.body(1))
    }

    @Test
    fun ignoresBodiesThatAreTooLargeOrHaveNoMessage() = runBlocking {
        cache.saveMessages(listOf(message(1, 100)))

        cache.saveBody(1, MessageBody("x".repeat(MailCache.MAX_BODY_CHARS + 1)))
        cache.saveBody(2, MessageBody("orphan"))

        assertNull(cache.body(1))
        assertNull(cache.body(2))
    }

    @Test
    fun dropsTheLeastRecentlyReadBodiesWhenFull() = runBlocking {
        val size = MailCache.MAX_BODY_CHARS / 2
        val fitting = (MailCache.MAX_TOTAL_BODY_CHARS / size).toInt() - 1
        val large = MessageBody("x".repeat(size - 100))
        cache.saveMessages((1..fitting + 3).map { message(it, it.toLong()) })
        for (id in 1..fitting) cache.saveBody(id, large)

        cache.body(1)
        for (id in fitting + 1..fitting + 3) cache.saveBody(id, large)

        assertNotNull(cache.body(1))
        assertNull(cache.body(2))
        assertNotNull(cache.body(fitting + 3))
    }

    @Test
    fun forgetsTheMailOfRemovedFolders() = runBlocking {
        cache.saveFolders(listOf(AccountFolders(account, listOf(inbox, inbox.copy(id = 12)))))
        cache.saveSync(11, listOf(message(1, 100)), emptyList(), syncedAt = 1)
        cache.saveSync(12, listOf(message(2, 100, mailboxId = 12)), emptyList(), syncedAt = 1)

        cache.saveFolders(listOf(AccountFolders(account, listOf(inbox))))

        assertEquals(listOf(11), cache.folders().single().mailboxes.map { it.id })
        assertEquals(listOf(1), ids(cache.messages(11, limit = 10)))
        assertEquals(emptyList<Int>(), ids(cache.messages(12, limit = 10)))
        assertNull(cache.syncedAt(12))
    }

    @Test
    fun deletesMessagesWithTheirBodies() = runBlocking {
        cache.saveMessages(listOf(message(1, 100), message(2, 200)))
        cache.saveBody(1, MessageBody("one"))

        cache.deleteMessages(listOf(1))

        assertEquals(listOf(2), ids(cache.messages(11, limit = 10)))
        assertNull(cache.body(1))
    }

    @Test
    fun clearForgetsEverything() = runBlocking {
        cache.saveFolders(listOf(AccountFolders(account, listOf(inbox))))
        cache.saveSync(11, listOf(message(1, 100)), emptyList(), syncedAt = 1)
        cache.saveBody(1, MessageBody("one"))

        cache.clear()

        assertEquals(emptyList<AccountFolders>(), cache.folders())
        assertEquals(emptyList<Int>(), ids(cache.messages(11, limit = 10)))
        assertNull(cache.syncedAt(11))
        assertNull(cache.body(1))
    }

    @Test
    fun namesNewMessagesWithoutABodyOnlyOnce() = runBlocking {
        cache.saveMessages((1..5).map { message(it, it.toLong()) })

        cache.saveBody(5, MessageBody("five"))
        cache.saveBody(4, MessageBody("x".repeat(MailCache.MAX_BODY_CHARS + 1)))

        assertEquals(listOf(3, 2), cache.idsWithoutBody(11, newest = 4))
        assertNull(cache.body(4))
    }

    @Test
    fun doesNotAskAgainForBodiesDroppedForSpace() = runBlocking {
        val size = MailCache.MAX_BODY_CHARS / 2
        val count = (MailCache.MAX_TOTAL_BODY_CHARS / size).toInt() + 1
        cache.saveMessages((1..count).map { message(it, it.toLong()) })

        for (id in 1..count) cache.saveBody(id, MessageBody("x".repeat(size)))

        assertNull(cache.body(1))
        assertEquals(emptyList<Int>(), cache.idsWithoutBody(11, newest = count))
    }

    private fun ids(messages: List<Message>) = messages.map { it.id }

    private fun message(id: Int, sentAt: Long, mailboxId: Int = 11, seen: Boolean = false) =
        Message(id, mailboxId, "S$id", sentAt, Flags(seen = seen))
}
