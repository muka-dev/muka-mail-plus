/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageDocumentTest {
    @Test
    fun blocksRemoteContentAndScripts() {
        val document = MessageBody("<p>Hi</p>", hasHtmlBody = true).toDocument()

        assertTrue(document.contains("default-src 'none'; style-src 'unsafe-inline'; img-src data:"))
        assertTrue(document.contains("<p>Hi</p>"))
    }

    @Test
    fun keepsLineBreaksOfPlainTextOnly() {
        assertTrue(MessageBody("a\nb", hasHtmlBody = false).toDocument().contains("pre-wrap"))
        assertFalse(MessageBody("<p>a</p>", hasHtmlBody = true).toDocument().contains("pre-wrap"))
    }

    @Test
    fun onlyPlainTextFollowsTheDarkTheme() {
        assertTrue(MessageBody("a", hasHtmlBody = false).toDocument().contains("color-scheme:light dark"))
        assertFalse(MessageBody("<p>a</p>", hasHtmlBody = true).toDocument().contains("color-scheme"))
    }
}
