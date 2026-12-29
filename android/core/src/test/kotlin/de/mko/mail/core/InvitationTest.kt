/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvitationTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun readsAnInvitationWithFoldedAndQuotedLines() {
        val invitation = invitation(
            """
            UID:ev1
            DTSTART:20270115T090000Z
            DTEND:20270115T100000Z
            SUMMARY:Projekt\, Start\nTeil 1
            LOCATION:Kiel
            ORGANIZER;CN="Beispiel; Anna: Chefin":mailto:anna@example.org
            ATTENDEE;PARTSTAT=NEEDS-ACTION;CN=Admin:mai
             lto:admin@example.org
            ATTENDEE;PARTSTAT=declined:MAILTO:bob@example.org
            BEGIN:VALARM
            SUMMARY:Not this one
            END:VALARM
            """,
        )!!

        assertEquals(InvitationMethod.REQUEST, invitation.method)
        assertEquals("Projekt, Start\nTeil 1", invitation.title)
        assertEquals("Kiel", invitation.location)
        assertEquals(Address("Beispiel; Anna: Chefin", "anna@example.org"), invitation.organizer)
        assertEquals(
            listOf(
                Attendee(Address("Admin", "admin@example.org"), Participation.NEEDS_ACTION),
                Attendee(Address(null, "bob@example.org"), Participation.DECLINED),
            ),
            invitation.attendees,
        )
        assertEquals(LocalDateTime.of(2027, 1, 15, 10, 0), invitation.start.at(berlin))
        assertEquals(LocalDateTime.of(2027, 1, 15, 11, 0), invitation.end?.at(berlin))
    }

    @Test
    fun convertsKnownTimeZonesAndKeepsUnknownOnesAsWritten() {
        val known = invitation("UID:a\nDTSTART;TZID=America/New_York:20270115T090000\nDURATION:PT30M")!!
        val unknown = invitation("UID:a\nDTSTART;TZID=\"Customized Time Zone\":20270115T090000")!!

        assertEquals(LocalDateTime.of(2027, 1, 15, 15, 0), known.start.at(berlin))
        assertEquals(LocalDateTime.of(2027, 1, 15, 15, 30), known.end?.at(berlin))
        assertNull(known.start.zoneName)
        assertEquals(LocalDateTime.of(2027, 1, 15, 9, 0), unknown.start.at(berlin))
        assertEquals("Customized Time Zone", unknown.start.zoneName)
    }

    @Test
    fun allDayEventsKeepTheirDateInEveryZone() {
        val invitation = invitation("UID:a\nDTSTART;VALUE=DATE:20270120")!!

        assertTrue(invitation.start.allDay)
        assertEquals(20, invitation.start.at(ZoneOffset.ofHours(-11)).dayOfMonth)
        assertFalse(invitation.isOver(Instant.parse("2027-01-20T12:00:00Z"), ZoneOffset.UTC))
        assertTrue(invitation.isOver(Instant.parse("2027-01-21T00:00:00Z"), ZoneOffset.UTC))
    }

    @Test
    fun aSeriesIsNeverOver() {
        val single = "UID:a\nDTSTART:20200115T090000Z"
        val now = Instant.parse("2027-01-01T00:00:00Z")

        assertTrue(invitation(single)!!.isOver(now, berlin))
        assertFalse(invitation("$single\nRRULE:FREQ=WEEKLY")!!.isOver(now, berlin))
    }

    @Test
    fun usesTheEventThatWasEditedLast() {
        val series = "UID:a\nDTSTAMP:20270101T000000Z\nDTSTART:20270115T090000Z\nSUMMARY:Series"
        val moved = "UID:a\nDTSTAMP:20270102T000000Z\nRECURRENCE-ID:20270122T090000Z\nDTSTART:20270122T120000Z\nSUMMARY:Moved"

        assertEquals("Moved", invitation("$series\nEND:VEVENT\nBEGIN:VEVENT\n$moved")?.title)
    }

    @Test
    fun ignoresWhatItCannotRead() {
        assertNull(MessageBody().invitation())
        assertNull(invitation("UID:a\nDTSTART:tomorrow"))
        assertNull(invitation("DTSTART:20270115T090000Z"))
        assertNull(invitation("UID:a\nDTSTART:20270115T090000Z", method = "COUNTER"))
        assertNull(MessageBody(scheduling = listOf(CalendarPart("2", 1))).invitation())
    }

    private fun invitation(event: String, method: String = "REQUEST"): Invitation? {
        val ics = "BEGIN:VCALENDAR\nBEGIN:VEVENT\n${event.trimIndent()}\nEND:VEVENT\nEND:VCALENDAR\n".replace("\n", "\r\n")
        return MessageBody(scheduling = listOf(CalendarPart("2", 1, method, ics))).invitation()
    }
}
