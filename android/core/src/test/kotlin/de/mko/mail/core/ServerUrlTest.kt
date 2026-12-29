/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerUrlTest {
    @Test
    fun addsHttpsWhenNoSchemeIsGiven() {
        assertEquals("https://cloud.example.com/", parseServerUrl(" cloud.example.com ").toString())
    }

    @Test
    fun keepsSubdirectoryAndPort() {
        assertEquals("https://example.com:8443/nextcloud/", parseServerUrl("https://example.com:8443/nextcloud").toString())
    }

    @Test
    fun stripsPathsCopiedFromTheBrowser() {
        assertEquals("https://example.com/nc/", parseServerUrl("https://example.com/nc/index.php/apps/mail/box/1?x=1#a").toString())
        assertEquals("https://example.com/", parseServerUrl("https://example.com/apps/mail").toString())
    }

    @Test
    fun rejectsUnencryptedAndInvalidInput() {
        assertNull(parseServerUrl("http://cloud.example.com"))
        assertNull(parseServerUrl("ftp://cloud.example.com"))
        assertNull(parseServerUrl("   "))
        assertNull(parseServerUrl("not a host"))
    }
}
