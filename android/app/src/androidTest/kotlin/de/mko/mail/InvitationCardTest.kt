/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.Address
import de.mko.mail.core.Attendee
import de.mko.mail.core.EventTime
import de.mko.mail.core.Invitation
import de.mko.mail.core.InvitationMethod
import de.mko.mail.core.Participation
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InvitationCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val berlin = ZoneId.of("Europe/Berlin")
    private val anna = Address("Anna", "anna@example.org")
    private val meeting = Invitation(
        method = InvitationMethod.REQUEST,
        uid = "ev1",
        title = "Project start",
        start = EventTime(LocalDateTime.of(2027, 1, 15, 9, 0), ZoneOffset.UTC),
        end = EventTime(LocalDateTime.of(2027, 1, 15, 10, 0), ZoneOffset.UTC),
        location = "Kiel",
        organizer = anna,
    )

    @Test
    fun showsWhatWhereAndWhoInvites() {
        compose.setContent { AppTheme { InvitationCard(meeting) } }

        compose.onNodeWithText(text(R.string.invitation)).assertIsDisplayed()
        compose.onNodeWithText("Project start").assertIsDisplayed()
        compose.onNodeWithText("Kiel").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.event_organizer, "Anna")).assertIsDisplayed()
    }

    @Test
    fun offersAnswersOnlyWhenTheCalendarAllowsIt() {
        var state by mutableStateOf(AnswerState(messageId = 1))
        var chosen: Participation? = null
        compose.setContent { AppTheme { InvitationCard(meeting, state) { chosen = it } } }
        compose.onNodeWithText(text(R.string.accept)).assertDoesNotExist()

        state = state.copy(answer = Participation.TENTATIVE)
        compose.onNodeWithText(text(R.string.accept_tentatively)).assertIsSelected()
        compose.onNodeWithText(text(R.string.accept)).performClick()
        assertEquals(Participation.ACCEPTED, chosen)

        state = state.copy(busy = true)
        compose.onNodeWithText(text(R.string.decline)).assertIsNotEnabled()
    }

    @Test
    fun namesTheAttendeeOfAReply() {
        val reply = meeting.copy(method = InvitationMethod.REPLY, attendees = listOf(Attendee(anna, Participation.DECLINED)))
        compose.setContent { AppTheme { InvitationCard(reply) } }

        compose.onNodeWithText(text(R.string.reply_declined, "Anna")).assertIsDisplayed()
    }

    @Test
    fun formatsPeriodsInTheZoneOfTheReader() {
        fun day(day: Int) = EventTime(LocalDateTime.of(2027, 1, day, 0, 0), allDay = true)

        assertEquals("Freitag, 15. Januar 2027, 10:00 – 11:00", formatPeriod(meeting, berlin, Locale.GERMANY))
        assertEquals("Mittwoch, 20. Januar 2027", formatPeriod(meeting.copy(start = day(20), end = day(21)), berlin, Locale.GERMANY))
        assertEquals(
            "Mittwoch, 20. Januar 2027 – Donnerstag, 21. Januar 2027",
            formatPeriod(meeting.copy(start = day(20), end = day(22)), berlin, Locale.GERMANY),
        )
    }

    private fun text(id: Int, vararg arguments: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *arguments)
}
