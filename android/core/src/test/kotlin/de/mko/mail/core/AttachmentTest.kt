/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentTest {
    @Test
    fun aFileNameCannotLeaveItsFolder() {
        assertEquals("passwd", Attachment("1", "../../etc/passwd").safeFileName)
        assertEquals("b.txt", Attachment("1", "a\\b.txt").safeFileName)
        assertEquals("attachment-1", Attachment("1", "..").safeFileName)
        assertEquals("attachment-1", Attachment("1", null).safeFileName)
        assertEquals("ab.txt", Attachment("1", "a\u0000\nb.txt").safeFileName)
    }

    @Test
    fun aLongFileNameKeepsItsExtension() {
        val name = Attachment("1", "ä".repeat(300) + ".pdf").safeFileName

        assertEquals("ä".repeat(56) + ".pdf", name)
    }
}
