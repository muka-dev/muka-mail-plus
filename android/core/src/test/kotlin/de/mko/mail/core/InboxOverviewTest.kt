/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class InboxOverviewTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 3, 30)

    @Test
    fun namesTheLatestUnreadSendersOnce() {
        val items = listOf(
            item("Alice"),
            item("Bob", seen = true),
            item("Alice"),
            item(label = " ", email = "news@example.org"),
            item("Carol"),
        )

        assertEquals(listOf("Alice", "news@example.org"), items.latestUnreadSenders())
    }

    @Test
    fun skipsUnreadMessagesWithoutSender() {
        val anonymous = InboxItem(account(1, "a@example.org"), Message(1, 1, sentAt = 0))

        assertEquals(emptyList<String>(), listOf(anonymous).latestUnreadSenders())
    }

    @Test
    fun groupsByCalendarDayInTheLocalZone() {
        assertEquals(DayGroup.TODAY, dayGroup(at("2026-03-29T22:00:00Z"), today, zone))
        assertEquals(DayGroup.YESTERDAY, dayGroup(at("2026-03-29T21:59:59Z"), today, zone))
        assertEquals(DayGroup.LAST_SEVEN_DAYS, dayGroup(at("2026-03-24T12:00:00Z"), today, zone))
        assertEquals(DayGroup.OLDER, dayGroup(at("2026-03-23T12:00:00Z"), today, zone))
    }

    @Test
    fun treatsAFutureDateAsToday() {
        assertEquals(DayGroup.TODAY, dayGroup(at("2026-04-02T12:00:00Z"), today, zone))
    }

    @Test
    fun shortensAddressesToTheirDomainWhenThatIsUnique() {
        val accounts = listOf(account(1, "me@m-ko.de"), account(2, "a@example.org"), account(3, "b@Example.org"), account(4, "local"))

        assertEquals(mapOf(1 to "m-ko.de", 2 to "a@example.org", 3 to "b@Example.org", 4 to "local"), accounts.shortNames())
    }

    private fun at(instant: String) = Instant.parse(instant).epochSecond

    private fun account(id: Int, email: String) = Account(id, null, email)

    private fun item(label: String, email: String? = null, seen: Boolean = false) = InboxItem(
        account(1, "a@example.org"),
        Message(1, 1, sentAt = 0, flags = Flags(seen = seen), from = listOf(Address(label, email))),
    )
}
