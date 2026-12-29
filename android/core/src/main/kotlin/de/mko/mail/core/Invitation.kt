/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class InvitationMethod { REQUEST, REPLY, CANCEL }

enum class Participation { NEEDS_ACTION, ACCEPTED, TENTATIVE, DECLINED }

data class Attendee(val address: Address, val participation: Participation)

/** Without a [zone] the time is meant as written; [zoneName] then holds a name this device does not know. */
data class EventTime(val local: LocalDateTime, val zone: ZoneId? = null, val allDay: Boolean = false, val zoneName: String? = null) {
    fun at(zoneOfReader: ZoneId): LocalDateTime =
        if (zone == null) local else local.atZone(zone).withZoneSameInstant(zoneOfReader).toLocalDateTime()
}

data class Invitation(
    val method: InvitationMethod,
    val uid: String,
    val title: String?,
    val start: EventTime,
    val end: EventTime? = null,
    val location: String? = null,
    val organizer: Address? = null,
    val attendees: List<Attendee> = emptyList(),
    val recurring: Boolean = false,
    internal val recurrenceId: String? = null,
    internal val source: String = "",
) {
    /** A series may still have dates ahead, so it never counts as over. */
    fun isOver(now: Instant, zoneOfReader: ZoneId): Boolean {
        val last = end ?: if (start.allDay) start.copy(local = start.local.plusDays(1)) else start
        return !recurring && last.at(zoneOfReader).atZone(zoneOfReader).toInstant() <= now
    }
}

/** The first readable invitation, or null. A message can carry the whole series; the event edited last is the one it is about. */
fun MessageBody.invitation(): Invitation? = scheduling.firstNotNullOfOrNull { part ->
    val method = InvitationMethod.entries.find { it.name == part.method } ?: return@firstNotNullOfOrNull null
    val event = IcsCalendar.parse(part.contents).events.maxByOrNull { it.value("LAST-MODIFIED") ?: it.value("DTSTAMP").orEmpty() }
    event?.toInvitation(method, part.contents)
}

private fun IcsEvent.toInvitation(method: InvitationMethod, source: String): Invitation? {
    val start = first("DTSTART")?.toTime() ?: return null
    return Invitation(
        method = method,
        uid = value("UID") ?: return null,
        title = value("SUMMARY")?.unescape()?.ifBlank { null },
        start = start,
        end = first("DTEND")?.toTime() ?: value("DURATION")?.toDuration()?.let { start.copy(local = start.local.plus(it)) },
        location = value("LOCATION")?.unescape()?.ifBlank { null },
        organizer = first("ORGANIZER")?.toAddress(),
        attendees = all("ATTENDEE").map { Attendee(it.toAddress(), it.participation()) },
        recurring = first("RRULE") != null || first("RDATE") != null,
        recurrenceId = value("RECURRENCE-ID"),
        source = source,
    )
}

internal val Participation.icsName get() = name.replace('_', '-')

internal fun IcsProperty.participation() =
    Participation.entries.find { it.icsName == parameter("PARTSTAT")?.uppercase() } ?: Participation.NEEDS_ACTION

private fun IcsProperty.toAddress() = Address(parameter("CN")?.ifBlank { null }, email)

private fun IcsProperty.toTime(): EventTime? = try {
    if ('T' !in value) {
        EventTime(LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(), allDay = true)
    } else {
        val local = LocalDateTime.parse(value.removeSuffix("Z"), DATE_TIME)
        val name = parameter("TZID")
        val zone = if (value.endsWith("Z")) ZoneOffset.UTC else name?.toZone()
        EventTime(local, zone, zoneName = name.takeIf { zone == null })
    }
} catch (_: DateTimeException) {
    null
}

private fun String.toZone(): ZoneId? = try {
    ZoneId.of(this)
} catch (_: DateTimeException) {
    null
}

private fun String.toDuration(): Duration? = try {
    Duration.parse(this)
} catch (_: DateTimeException) {
    null
}

private fun String.unescape() = replace(ESCAPED) { if (it.groupValues[1].lowercase() == "n") "\n" else it.groupValues[1] }

private val ESCAPED = Regex("""\\(.)""")
private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
