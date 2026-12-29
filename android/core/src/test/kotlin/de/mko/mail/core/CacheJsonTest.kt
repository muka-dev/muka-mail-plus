/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CacheJsonTest {
    @Test
    fun restoresWhatWasStored() {
        val account = Account(1, "Work", "a@example.org")
        val folders = AccountFolders(account, listOf(Mailbox(11, 1, "INBOX", ".", listOf("inbox"), unread = 3)), failed = true)
        val message = Message(5, 11, "Hi", 100, Flags(seen = true), listOf(Address("Alice", "alice@example.org")), "Preview")
        val body = MessageBody("<p>Hi</p>", hasHtmlBody = true)

        assertEquals(folders, foldersFromCacheJson(folders.toCacheJson()))
        assertEquals(message, messageFromCacheJson(message.toCacheJson()))
        assertEquals(body, bodyFromCacheJson(body.toCacheJson()))
    }
}
