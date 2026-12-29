/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.InquiryDraft
import de.mko.mail.core.KnownSender
import de.mko.mail.core.Tenant
import de.mko.mail.core.ZugkraftAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ZugkraftPanelTest {
    @get:Rule
    val compose = createComposeRule()

    private val draft = InquiryDraft("alice@example.org", "Alice", "Moving")
    private val access = ZugkraftAccess("https://pipe.example/", "tok", listOf(Tenant("one", "Brand One"), Tenant("two", "Brand Two")))
    private var opened: String? = null
    private var sent: Pair<String, InquiryDraft>? = null

    @Test
    fun opensTheCustomerInZugkraft() {
        show(SenderInfo(1, draft, listOf(KnownSender("two", "Brand Two", "customer", "Alice Ltd", "/t/two/customers/7"))))

        val label = text(R.string.zugkraft_in_tenant, text(R.string.zugkraft_customer, "Alice Ltd"), "Brand Two")
        compose.onNodeWithText(label).performClick()

        assertEquals("https://pipe.example/t/two/customers/7", opened)
        compose.onNodeWithText(text(R.string.zugkraft_take_over)).assertDoesNotExist()
    }

    @Test
    fun handsOverOnlyAfterChoosingABrand() {
        show(SenderInfo(1, draft, emptyList()))

        compose.onNodeWithText(text(R.string.zugkraft_take_over)).performClick()
        compose.onNodeWithText(text(R.string.zugkraft_confirm)).assertIsNotEnabled()
        compose.onNodeWithText("Moving").performTextReplacement("Moving in May")
        compose.onNodeWithText("Brand Two").performClick()
        assertNull(sent)
        compose.onNodeWithText(text(R.string.zugkraft_confirm)).performClick()

        assertEquals("two" to draft.copy(message = "Moving in May"), sent)
    }

    @Test
    fun saysWhenTheHandoverFailed() {
        show(SenderInfo(1, draft, emptyList(), failed = true))

        compose.onNodeWithText(text(R.string.zugkraft_error_take_over)).assertIsDisplayed()
    }

    private fun show(sender: SenderInfo) = compose.setContent {
        AppTheme {
            ZugkraftPanel(
                access,
                sender,
                onTakeOver = { tenant, draft -> sent = tenant to draft },
                onLink = {
                    opened = it
                    true
                },
            )
        }
    }

    private fun text(id: Int, vararg args: Any) =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)
}
