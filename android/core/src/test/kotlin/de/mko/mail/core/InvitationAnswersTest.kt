/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InvitationAnswersTest {
    private val server = MockWebServer()
    private val puts = Collections.synchronizedList(mutableListOf<Pair<RecordedRequest, String>>())
    private lateinit var answers: InvitationAnswers
    private var address = "alice@example.org"
    private var defaultCalendar = ""
    private var stored: String? = null
    private var putStatus = 201

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when ("${request.method} ${request.path}") {
                "PROPFIND /remote.php/dav/" ->
                    xml(found("/remote.php/dav/", "<d:current-user-principal><d:href>/remote.php/dav/principals/users/alice/</d:href></d:current-user-principal>"))
                "PROPFIND /remote.php/dav/principals/users/alice/" ->
                    xml(found("/x/", "<c:calendar-user-address-set><d:href>mailto:$address</d:href><d:href>/remote.php/dav/principals/users/alice/</d:href></c:calendar-user-address-set>"))
                "PROPFIND /remote.php/dav/calendars/alice/" ->
                    xml(calendar("birthdays", write = false), calendar("work"), calendar("personal"), found("/remote.php/dav/calendars/alice/inbox/", defaultCalendar))
                "REPORT /remote.php/dav/calendars/alice/personal/" -> xml(*listOfNotNull(stored?.let(::event)).toTypedArray())
                "REPORT /remote.php/dav/calendars/alice/work/" -> xml()
                else -> if (request.method == "PUT") {
                    puts += request to request.body.readUtf8()
                    MockResponse().setResponseCode(putStatus)
                } else {
                    MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        answers = InvitationAnswers(OkHttpClient(), Credentials(server.url("/").toString(), "alice", "pw"))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun addsANewEventWithTheAnswerToTheDefaultCalendar() = runTest {
        val invitation = invitation(SINGLE)
        assertEquals(Participation.NEEDS_ACTION, answers.current(invitation))

        answers.answer(invitation, Participation.ACCEPTED)

        val (request, text) = puts.single()
        assertTrue(request.path!!.matches(Regex("/remote.php/dav/calendars/alice/personal/[0-9a-f-]+\\.ics")))
        assertEquals("*", request.getHeader("If-None-Match"))
        assertFalse("METHOD" in text)
        val attendees = IcsCalendar.parse(text).events.single().all("ATTENDEE")
        assertEquals(listOf("ACCEPTED", "NEEDS-ACTION"), attendees.map { it.parameter("PARTSTAT") })
        assertEquals("Alice; \u00c4: Muster", attendees[0].parameter("CN"))
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 })
    }

    @Test
    fun respectsTheCalendarChosenInNextcloud() = runTest {
        defaultCalendar = "<c:schedule-default-calendar-URL><d:href>/remote.php/dav/calendars/alice/work/</d:href></c:schedule-default-calendar-URL>"

        answers.answer(invitation(SINGLE), Participation.TENTATIVE)

        assertTrue(puts.single().first.path!!.startsWith("/remote.php/dav/calendars/alice/work/"))
    }

    @Test
    fun changesTheEventThatIsAlreadyInTheCalendar() = runTest {
        stored = calendarOf(SINGLE.replace("PARTSTAT=NEEDS-ACTION;CN=\"Alice", "PARTSTAT=ACCEPTED;CN=\"Alice") + "\nX-NOTE:keep me")
        assertEquals(Participation.ACCEPTED, answers.current(invitation(SINGLE)))

        answers.answer(invitation(SINGLE), Participation.DECLINED)

        val (request, text) = puts.single()
        assertEquals("/remote.php/dav/calendars/alice/personal/stored.ics", request.path)
        assertEquals("\"e1\"", request.getHeader("If-Match"))
        val attendees = IcsCalendar.parse(text).events.single().all("ATTENDEE")
        assertEquals(listOf("DECLINED", "NEEDS-ACTION"), attendees.map { it.parameter("PARTSTAT") })
        assertTrue("X-NOTE:keep me" in text)
    }

    @Test
    fun answersOnlyTheDateTheMailIsAbout() = runTest {
        val moved = SINGLE.replace("DTSTAMP:20270101", "DTSTAMP:20270102") + "\nRECURRENCE-ID:20270122T090000Z"
        stored = calendarOf(SINGLE, moved)

        answers.answer(invitation(SINGLE, moved), Participation.DECLINED)

        val events = IcsCalendar.parse(puts.single().second).events
        assertEquals(listOf("NEEDS-ACTION", "DECLINED"), events.map { it.first("ATTENDEE")!!.parameter("PARTSTAT") })
    }

    @Test
    fun cannotAnswerForSomebodyElse() {
        address = "other@example.org"

        runTest { assertNull(answers.current(invitation(SINGLE))) }
        assertThrows(IOException::class.java) { runTest { answers.answer(invitation(SINGLE), Participation.ACCEPTED) } }
        assertTrue(puts.isEmpty())
    }

    @Test
    fun reportsAChangeMadeElsewhereInTheMeantime() {
        putStatus = 412

        val error = assertThrows(HttpException::class.java) {
            runTest { answers.answer(invitation(SINGLE), Participation.ACCEPTED) }
        }

        assertEquals(412, error.code)
    }

    private fun invitation(vararg events: String) =
        MessageBody(scheduling = listOf(CalendarPart("2", 1, "REQUEST", calendarOf(*events)))).invitation()!!

    private fun calendarOf(vararg events: String) =
        "BEGIN:VCALENDAR\nMETHOD:REQUEST\n${events.joinToString("") { "BEGIN:VEVENT\n$it\nEND:VEVENT\n" }}END:VCALENDAR\n".replace("\n", "\r\n")

    private fun calendar(name: String, write: Boolean = true) = found(
        "/remote.php/dav/calendars/alice/$name/",
        "<d:resourcetype><d:collection/><c:calendar/></d:resourcetype><d:current-user-privilege-set><d:privilege><d:read/></d:privilege>" +
            (if (write) "<d:privilege><d:write/></d:privilege>" else "") +
            "</d:current-user-privilege-set><c:supported-calendar-component-set><c:comp name=\"VEVENT\"/></c:supported-calendar-component-set>",
    )

    private fun event(text: String) = found(
        "/remote.php/dav/calendars/alice/personal/stored.ics",
        "<d:getetag>&quot;e1&quot;</d:getetag><c:calendar-data>${text.replace("\r", "&#13;")}</c:calendar-data>",
    )

    private fun found(href: String, properties: String) =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop>$properties</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    private fun xml(vararg responses: String) = MockResponse().setResponseCode(207)
        .setBody("<d:multistatus ${DavClient.NAMESPACES}>${responses.joinToString("")}</d:multistatus>")

    private companion object {
        const val SINGLE = "UID:ev1\nDTSTAMP:20270101T000000Z\nDTSTART:20270115T090000Z\nORGANIZER:mailto:anna@example.org\n" +
            "ATTENDEE;PARTSTAT=NEEDS-ACTION;CN=\"Alice; \u00c4: Muster\";RSVP=TRUE;ROLE=REQ-PARTICIPANT:mailto:Alice@example.org\n" +
            "ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:bob@example.org"
    }
}
