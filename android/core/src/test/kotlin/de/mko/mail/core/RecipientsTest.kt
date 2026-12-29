/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RecipientsTest {
    @Test
    fun readsPlainAndNamedAddresses() {
        val result = parseRecipients("bob@example.org, Alice Doe <alice@example.org>; ")

        assertEquals(listOf(Address("bob@example.org", "bob@example.org"), Address("Alice Doe", "alice@example.org")), result.valid)
        assertEquals(emptyList<String>(), result.invalid)
    }

    @Test
    fun keepsACommaInsideAQuotedName() {
        val result = parseRecipients("\"Doe, Alice\" <alice@example.org>, bob@example.org")

        assertEquals(listOf("Doe, Alice", "bob@example.org"), result.valid.map { it.label })
    }

    @Test
    fun namesWhatIsNotAnAddress() {
        val result = parseRecipients("bob, alice@example.org, a b@example.org")

        assertEquals(listOf("bob", "a b@example.org"), result.invalid)
        assertEquals(listOf("alice@example.org"), result.valid.map { it.email })
    }

    @Test
    fun writtenRecipientsCanBeReadAgain() {
        val addresses = listOf(Address("Doe, Alice", "alice@example.org"), Address("bob@example.org", "bob@example.org"))

        assertEquals(addresses, parseRecipients(addresses.toRecipientText()).valid)
    }

    @Test
    fun quotesInANameDoNotBreakTheList() {
        val addresses = listOf(Address("The \"Boss\", really", "boss@example.org"))

        assertEquals(listOf("boss@example.org"), parseRecipients(addresses.toRecipientText()).valid.map { it.email })
    }
}
