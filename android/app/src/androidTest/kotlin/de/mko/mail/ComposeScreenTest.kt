/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.Account
import de.mko.mail.core.Address
import de.mko.mail.core.Draft
import de.mko.mail.core.DraftAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val work = Account(1, "Work", "work@example.org")
    private val home = Account(2, "Home", "home@example.org")
    private var state by mutableStateOf(ComposeState(Draft(work)))
    private var suggestions by mutableStateOf<Suggestions?>(null)
    private var searched = ""
    private var cloudOpened = 0
    private var sent = 0
    private var discarded = 0

    @Test
    fun sendsOnlyWithAValidRecipient() {
        show()
        compose.onNodeWithContentDescription(text(R.string.send)).assertIsNotEnabled()

        compose.onNodeWithText(text(R.string.to)).performTextInput("bob")
        compose.onNodeWithText(text(R.string.invalid_recipients, "bob")).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.send)).assertIsNotEnabled()

        state = state.copy(to = "bob@example.org")
        compose.onNodeWithContentDescription(text(R.string.send)).assertIsEnabled().performClick()
        assertEquals(1, sent)
    }

    @Test
    fun picksASuggestedContactAndContinuesTyping() {
        show()
        val to = compose.onNodeWithText(text(R.string.to))
        to.performTextInput("anna@example.org, ber")
        assertEquals("ber", searched)

        suggestions = Suggestions("ber", listOf(Address("Berta", "berta@example.org")))
        compose.onNodeWithText("berta@example.org").performClick()
        assertEquals("anna@example.org, \"Berta\" <berta@example.org>, ", state.to)
        compose.onNodeWithText("berta@example.org").assertDoesNotExist()

        to.performTextInput("carl@example.org")
        assertEquals(listOf("anna@example.org", "berta@example.org", "carl@example.org"), state.toDraft().to.map { it.email })
    }

    @Test
    fun hidesSuggestionsForAnotherSearch() {
        suggestions = Suggestions("ber", listOf(Address("Berta", "berta@example.org")))
        show()

        compose.onNodeWithText(text(R.string.to)).performTextInput("carl")

        compose.onNodeWithText("Berta").assertDoesNotExist()
    }

    @Test
    fun attachesFromNextcloudAndShowsOnlyTheFileName() {
        state = ComposeState(Draft(work, attachments = listOf(DraftAttachment.fromCloud("/Kunden/a.pdf"))))
        show()
        compose.onNodeWithText("a.pdf").assertIsDisplayed()

        compose.onNodeWithContentDescription(text(R.string.attach_file)).performClick()
        compose.onNodeWithText(text(R.string.attach_from_cloud)).performClick()

        assertEquals(1, cloudOpened)
    }

    @Test
    fun choosesTheSendingAccount() {
        show()

        compose.onNodeWithText(work.email).performClick()
        compose.onNodeWithText(home.email).performClick()

        compose.onNodeWithText(home.email).assertIsDisplayed()
        assertEquals(home, state.draft.account)
    }

    @Test
    fun asksBeforeChangesAreLost() {
        state = state.copy(changed = true)
        show()

        compose.onNodeWithContentDescription(text(R.string.close)).performClick()
        assertEquals(0, discarded)
        compose.onNodeWithText(text(R.string.discard)).performClick()

        assertEquals(1, discarded)
    }

    @Test
    fun removingTheQuoteAlsoRemovesItsHiddenImages() {
        val image = DraftAttachment("message-attachment-inline", "3", "logo.png", hidden = true)
        val file = DraftAttachment("local", "4", "report.pdf")
        state = ComposeState(Draft(work, quote = "<div>old</div>", attachments = listOf(image, file)))
        show()

        compose.onNodeWithText("logo.png").assertDoesNotExist()
        compose.onNodeWithText("report.pdf").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.quote_included)).performScrollTo().performClick()

        assertNull(state.draft.quote)
        assertEquals(listOf(file), state.draft.attachments)
    }

    private fun show() = compose.setContent {
        AppTheme {
            ComposeScreen(
                state = state,
                accounts = listOf(work, home),
                onEdit = { change -> state = change(state) },
                onSender = { state = state.copy(draft = state.draft.copy(account = it)) },
                onAttach = {},
                onRemove = {},
                onSend = { sent++ },
                onSaveDraft = {},
                onDiscard = { discarded++ },
                suggestions = suggestions,
                onSuggest = { searched = it },
                onAttachFromCloud = { cloudOpened++ },
            )
        }
    }

    private fun text(id: Int, vararg arguments: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *arguments)
}
