/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class DayGroup { TODAY, YESTERDAY, LAST_SEVEN_DAYS, OLDER }

fun dayGroup(sentAt: Long, today: LocalDate, zone: ZoneId): DayGroup {
    val day = Instant.ofEpochSecond(sentAt).atZone(zone).toLocalDate()
    return when {
        !day.isBefore(today) -> DayGroup.TODAY
        day == today.minusDays(1) -> DayGroup.YESTERDAY
        day.isAfter(today.minusDays(7)) -> DayGroup.LAST_SEVEN_DAYS
        else -> DayGroup.OLDER
    }
}

fun Address.displayName(): String? = label?.ifBlank { null } ?: email?.ifBlank { null }

fun List<InboxItem>.latestUnreadSenders(limit: Int = 2): List<String> =
    asSequence()
        .filter { !it.message.flags.seen }
        .mapNotNull { it.message.from.firstOrNull()?.displayName() }
        .distinct()
        .take(limit)
        .toList()

fun List<Account>.shortNames(): Map<Int, String> {
    val sharedDomains = groupingBy { it.domain() }.eachCount().filterValues { it > 1 }.keys
    return associate { it.id to if (it.domain() in sharedDomains) it.email else it.domain() }
}

private fun Account.domain() = email.substringAfterLast('@').lowercase()
