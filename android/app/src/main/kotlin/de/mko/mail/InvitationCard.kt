/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.Address
import de.mko.mail.core.EventTime
import de.mko.mail.core.Invitation
import de.mko.mail.core.InvitationMethod
import de.mko.mail.core.Participation
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
fun InvitationCard(invitation: Invitation, answer: AnswerState = AnswerState(), onAnswer: (Participation) -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        color = colors.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(heading(invitation), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            Text(
                invitation.title ?: stringResource(R.string.event_untitled),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(formatPeriod(invitation, ZoneId.systemDefault(), LocalConfiguration.current.locales[0]))
            if (invitation.recurring) Detail(stringResource(R.string.event_recurring))
            invitation.location?.let { Detail(it) }
            invitation.organizer?.let { Detail(stringResource(R.string.event_organizer, displayName(it))) }
            if (answer.answer != null) AnswerChips(answer.answer, enabled = !answer.busy, onAnswer)
            if (answer.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            answer.error?.let { Text(stringResource(it), color = colors.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun AnswerChips(current: Participation, enabled: Boolean, onAnswer: (Participation) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ANSWERS.forEach { (participation, label) ->
            FilterChip(
                selected = participation == current,
                onClick = { if (participation != current) onAnswer(participation) },
                enabled = enabled,
                label = { Text(stringResource(label)) },
            )
        }
    }

private val ANSWERS = listOf(
    Participation.ACCEPTED to R.string.accept,
    Participation.TENTATIVE to R.string.accept_tentatively,
    Participation.DECLINED to R.string.decline,
)

@Composable
private fun Detail(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
)

@Composable
private fun heading(invitation: Invitation): String = when (invitation.method) {
    InvitationMethod.REQUEST -> stringResource(R.string.invitation)
    InvitationMethod.CANCEL -> stringResource(R.string.event_cancelled)
    InvitationMethod.REPLY -> invitation.attendees.singleOrNull()?.let { stringResource(it.participation.replyText(), displayName(it.address)) }
        ?: stringResource(R.string.event_updated)
}

@StringRes
private fun Participation.replyText() = when (this) {
    Participation.ACCEPTED -> R.string.reply_accepted
    Participation.TENTATIVE -> R.string.reply_tentative
    Participation.DECLINED -> R.string.reply_declined
    Participation.NEEDS_ACTION -> R.string.reply_open
}

private fun displayName(address: Address) = address.label ?: address.email.orEmpty()

internal fun formatPeriod(invitation: Invitation, zone: ZoneId, locale: Locale): String {
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val start = invitation.start.at(zone)
    val end = invitation.end?.lastMoment(zone)?.takeIf { it > start }
    val sameDay = end == null || end.toLocalDate() == start.toLocalDate()
    val period = when {
        invitation.start.allDay -> if (sameDay) date.format(start) else "${date.format(start)} – ${date.format(end)}"
        end == null -> "${date.format(start)}, ${time.format(start)}"
        sameDay -> "${date.format(start)}, ${time.format(start)} – ${time.format(end)}"
        else -> "${date.format(start)}, ${time.format(start)} – ${date.format(end)}, ${time.format(end)}"
    }
    return listOfNotNull(period, invitation.start.zoneName?.let { "($it)" }).joinToString(" ")
}

/** The end date of an all-day event is the day after the last one. */
private fun EventTime.lastMoment(zone: ZoneId): LocalDateTime = if (allDay) local.minusDays(1) else at(zone)
