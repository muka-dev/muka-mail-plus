/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
    private val home = Account(2, "Home", "home@example.org")
    private var opened: InboxItem? = null

    @Test
    fun showsMessagesOfAllAccountsAndOpensOne() {
        val items = listOf(item(work, 1, "Quarterly report"), item(home, 2, "Dinner on Friday"))
        show(state(items))

        compose.onNodeWithText("Quarterly report").assertIsDisplayed()
        compose.onNode(hasText("home@example.org") and hasClickAction()).assertIsDisplayed()
        compose.onNodeWithText("Dinner on Friday").performClick()

        assertEquals(2, opened?.message?.id)
    }

    @Test
    fun namesTheAccountThatCouldNotBeRefreshed() {
        show(state(emptyList()).copy(failedAccounts = listOf(home)))

        val notice = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.error_accounts, home.email)
        compose.onNodeWithText(notice).assertIsDisplayed()
    }

    private fun show(state: UiState) = compose.setContent {
        AppTheme { InboxScreen(state, onSelect = {}, onOpen = { opened = it }, onRefresh = {}, onLoadMore = {}, onSignOut = {}) }
    }

    private fun state(items: List<InboxItem>) = UiState(
        signedIn = true,
        accounts = listOf(work, home).map { AccountFolders(it, listOf(Mailbox(it.id, it.id, "INBOX", ".", listOf("inbox")))) },
        items = items,
    )

    private fun item(account: Account, id: Int, subject: String) =
        InboxItem(account, Message(id, account.id, subject, sentAt = 1_700_000_000, from = listOf(Address("Alice", "alice@example.org"))))
}
