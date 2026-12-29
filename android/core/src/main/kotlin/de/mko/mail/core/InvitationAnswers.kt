/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import java.util.UUID
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** Answers go into the user's calendar. Nextcloud then writes to the organizer by itself. */
class InvitationAnswers(http: OkHttpClient, credentials: Credentials) {
    private val dav = DavClient(http, credentials)

    /** Null when the invitation names none of the user's calendar addresses or no calendar can take it. */
    suspend fun current(invitation: Invitation): Participation? = locate(invitation)?.participation

    /** Looks the event up again, so an answer given on another device in the meantime is not overwritten blindly. */
    suspend fun answer(invitation: Invitation, participation: Participation) {
        val entry = locate(invitation) ?: throw IOException("Invitation cannot be answered")
        dav.putCalendar(entry.url, entry.calendar.answered(entry.attendee, participation, entry.isMeant), entry.etag)
    }

    private suspend fun locate(invitation: Invitation): Entry? {
        val user = dav.userId()
        val addresses = addresses(user)
        val calendars = calendars(user)
        val stored = calendars.writable.firstNotNullOfOrNull { find(it, invitation.uid) }
        val calendar = stored?.calendar ?: IcsCalendar.parse(invitation.source)
        val isMeant: (IcsEvent) -> Boolean = if (stored == null) ({ true }) else calendar.sameOccurrence(invitation)
        val attendee = calendar.events.filter(isMeant).flatMap { it.all("ATTENDEE") }.firstOrNull { it.email.lowercase() in addresses }
            ?: return null
        val url = stored?.url ?: calendars.target?.newBuilder()?.addPathSegment("${UUID.randomUUID()}.ics")?.build() ?: return null
        return Entry(url, stored?.etag, calendar, attendee.email, attendee.participation(), isMeant)
    }

    /** A mail about one moved date of a series answers only that date. */
    private fun IcsCalendar.sameOccurrence(invitation: Invitation): (IcsEvent) -> Boolean {
        val wanted = invitation.recurrenceId.takeIf { id -> events.any { it.value("RECURRENCE-ID") == id } }
        return { it.value("RECURRENCE-ID") == wanted }
    }

    private suspend fun addresses(user: String): Set<String> {
        val url = dav.root().addPathSegments("principals/users").addPathSegment(user).addPathSegment("").build()
        val principal = dav.query("PROPFIND", url, depth = 0, ADDRESSES).firstOrNull()
        return principal?.property(CALDAV_NAMESPACE, "calendar-user-address-set")?.descendants(DAV_NAMESPACE, "href").orEmpty()
            .map { it.textContent.trim().lowercase() }.filter { it.startsWith(MAILTO) }.map { it.removePrefix(MAILTO) }.toSet()
    }

    private suspend fun calendars(user: String): Calendars {
        val home = dav.root().addPathSegment("calendars").addPathSegment(user).addPathSegment("").build()
        val found = dav.query("PROPFIND", home, depth = 1, CALENDARS)
        val writable = found.filter { it.isWritableCalendar() }.map { it.url }
        val chosen = found.firstNotNullOfOrNull { it.property(CALDAV_NAMESPACE, "schedule-default-calendar-URL") }
            ?.descendants(DAV_NAMESPACE, "href")?.firstOrNull()?.let { home.resolve(it.textContent.trim()) }
        val target = writable.firstOrNull { it.names() == chosen?.names() }
            ?: writable.firstOrNull { it.names().last() == DEFAULT_CALENDAR }
            ?: writable.firstOrNull()
        return Calendars(writable, target)
    }

    private fun DavResource.isWritableCalendar(): Boolean {
        val isCalendar = property(DAV_NAMESPACE, "resourcetype")?.descendants(CALDAV_NAMESPACE, "calendar").orEmpty().isNotEmpty()
        val canWrite = property(DAV_NAMESPACE, "current-user-privilege-set")?.descendants(DAV_NAMESPACE, "write").orEmpty().isNotEmpty()
        val kinds = property(CALDAV_NAMESPACE, "supported-calendar-component-set")?.descendants(CALDAV_NAMESPACE, "comp").orEmpty()
        return isCalendar && canWrite && kinds.any { it.getAttribute("name") == "VEVENT" }
    }

    /** The server matches parts of the id too, so the result is compared again. */
    private suspend fun find(calendar: HttpUrl, uid: String): Stored? =
        dav.query("REPORT", calendar, depth = 1, eventQuery(uid)).firstNotNullOfOrNull { resource ->
            val content = resource.property(CALDAV_NAMESPACE, "calendar-data")?.textContent ?: return@firstNotNullOfOrNull null
            val etag = resource.property(DAV_NAMESPACE, "getetag")?.textContent ?: return@firstNotNullOfOrNull null
            val parsed = IcsCalendar.parse(content)
            if (parsed.events.any { it.value("UID") == uid }) Stored(resource.url, etag, parsed) else null
        }

    private class Calendars(val writable: List<HttpUrl>, val target: HttpUrl?)

    private class Stored(val url: HttpUrl, val etag: String, val calendar: IcsCalendar)

    private class Entry(
        val url: HttpUrl,
        val etag: String?,
        val calendar: IcsCalendar,
        val attendee: String,
        val participation: Participation,
        val isMeant: (IcsEvent) -> Boolean,
    )

    private companion object {
        const val MAILTO = "mailto:"
        const val DEFAULT_CALENDAR = "personal"
        const val ADDRESSES = "<d:propfind ${DavClient.NAMESPACES}><d:prop><c:calendar-user-address-set/></d:prop></d:propfind>"
        const val CALENDARS = "<d:propfind ${DavClient.NAMESPACES}><d:prop><d:resourcetype/><d:current-user-privilege-set/>" +
            "<c:supported-calendar-component-set/><c:schedule-default-calendar-URL/></d:prop></d:propfind>"

        fun eventQuery(uid: String) = "<c:calendar-query ${DavClient.NAMESPACES}><d:prop><d:getetag/><c:calendar-data/></d:prop>" +
            "<c:filter><c:comp-filter name=\"VCALENDAR\"><c:comp-filter name=\"VEVENT\"><c:prop-filter name=\"UID\">" +
            "<c:text-match>${uid.escapeHtml()}</c:text-match></c:prop-filter></c:comp-filter></c:comp-filter></c:filter></c:calendar-query>"
    }
}
