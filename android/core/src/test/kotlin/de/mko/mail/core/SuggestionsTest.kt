/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SuggestionsTest {
    private val berta = Address("Berta", "berta@example.org")

    @Test
    fun searchesOnlyForTheRecipientBeingTyped() {
        assertEquals("ber", searchTerm("ber"))
        assertEquals("ber", searchTerm("anna@example.org, ber"))
        assertEquals("ber", searchTerm("\"Muster, Anna\" <anna@example.org>; ber"))
    }

    @Test
    fun doesNotSearchForFinishedOrVeryShortRecipients() {
        assertNull(searchTerm(""))
        assertNull(searchTerm("b"))
        assertNull(searchTerm("anna@example.org, "))
        assertNull(searchTerm("Berta <berta@example.org>"))
    }

    @Test
    fun replacesOnlyTheRecipientBeingTyped() {
        assertEquals("\"Berta\" <berta@example.org>, ", completeRecipient("ber", berta))
        assertEquals("anna@example.org, \"Berta\" <berta@example.org>, ", completeRecipient("anna@example.org, ber", berta))
        assertEquals(
            "\"Muster, Anna\" <anna@example.org>, \"Berta\" <berta@example.org>, ",
            completeRecipient("\"Muster, Anna\" <anna@example.org>,ber", berta),
        )
    }

    @Test
    fun aCompletedRecipientIsValid() {
        val text = completeRecipient("ber", Address("Kontakt, Berta", "berta@example.org"))

        assertEquals(Recipients(listOf(Address("Kontakt, Berta", "berta@example.org")), emptyList()), parseRecipients(text))
    }
}
