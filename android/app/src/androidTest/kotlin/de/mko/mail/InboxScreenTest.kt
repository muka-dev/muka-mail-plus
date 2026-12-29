/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.Account
import de.mko.mail.core.AccountFolders
import de.mko.mail.core.Address
import de.mko.mail.core.InboxItem
import de.mko.mail.core.Mailbox
import de.mko.mail.core.Message
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InboxScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val work = Account(1, "Work", "work@example.org")
    private val home = Account(2, "Home", "home@example.net")
    private var opened: InboxItem? = null
    private var selected: Folder? = null
    private var seen: Boolean? = null
    private var deleted = 0
    private var undone = 0

    @Test
    fun showsMessagesOfAllAccountsAndOpensOne() {
        show(state(listOf(item(work, 1, "Quarterly report"), item(home, 2, "Dinner on Friday"))))

        compose.onNodeWithText("Quarterly report").assertIsDisplayed()
        compose.onNodeWithText("Dinner on Friday").performClick()

        assertEquals(2, opened?.message?.id)
    }

    @Test
    fun opensWithASentenceAboutUnreadMail() {
        show(state(listOf(item(work, 1, "Report", from = "Alice"), item(home, 2, "Dinner", from = "Bob"))))

        compose.onNodeWithText(text(R.string.digest_unread_from_two, 2, "Alice", "Bob")).assertIsDisplayed()
    }

    @Test
    fun anAccountChipOpensItsInbox() {
        show(state(emptyList()))

        compose.onNode(hasText("example.net") and hasClickAction()).performClick()

        assertEquals(home, selected?.account)
        assertEquals(true, selected?.mailbox?.isInbox)
    }

    @Test
    fun swipingRightMarksAsReadAndLeftDeletes() {
        show(state(listOf(item(work, 1, "Report"))))

        compose.onNodeWithText("Report").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertEquals(true, seen)
        assertEquals(0, deleted)

        compose.onNodeWithText("Report").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(1, deleted)
    }

    @Test
    fun hidesADeletedMessageAndOffersUndo() {
        val item = item(work, 1, "Report")
        show(state(listOf(item)).copy(hidden = setOf(1), pendingDelete = item))

        compose.onNodeWithText("Report").assertDoesNotExist()
        compose.onNodeWithText(text(R.string.digest_all_read)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.undo)).performClick()
        compose.waitForIdle()

        assertEquals(1, undone)
    }

    @Test
    fun namesTheAccountThatCouldNotBeRefreshed() {
        show(state(emptyList()).copy(failedAccounts = listOf(home)))

        compose.onNodeWithText(text(R.string.error_accounts, home.email)).assertIsDisplayed()
    }

    @Test
    fun folderSheetListsTheFoldersOfAnAccount() {
        show(state(emptyList()))

        compose.onNodeWithContentDescription(text(R.string.open_menu)).performClick()
        compose.onNodeWithText(home.email).performClick()
        compose.onNodeWithText(text(R.string.folder_sent)).performClick()
        compose.waitForIdle()

        assertEquals("Sent", selected?.mailbox?.name)
    }

    private fun show(state: UiState) = compose.setContent {
        AppTheme {
            InboxScreen(
                state,
                onSelect = { selected = it },
                onOpen = { opened = it },
                onRefresh = {},
                onLoadMore = {},
                onSignOut = {},
                onSeen = { _, value -> seen = value },
                onDelete = { deleted++ },
                onUndoDelete = { undone++ },
            )
        }
    }

    private fun state(items: List<InboxItem>) = UiState(
        signedIn = true,
        accounts = listOf(work, home).map {
            val sent = Mailbox(it.id + 10, it.id, "Sent", ".", listOf("sent"))
            AccountFolders(it, listOf(Mailbox(it.id, it.id, "INBOX", ".", listOf("inbox")), sent))
        },
        items = items,
    )

    private fun item(account: Account, id: Int, subject: String, from: String = "Alice") =
        InboxItem(account, Message(id, account.id, subject, sentAt = 1_700_000_000, from = listOf(Address(from, "a@example.org"))))

    private fun text(id: Int, vararg arguments: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *arguments)
}
