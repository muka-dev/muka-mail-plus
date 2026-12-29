/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.mko.mail.core.Account
import de.mko.mail.core.Address
import de.mko.mail.core.InboxItem
import de.mko.mail.core.Message
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewMailNotifierTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val account = Account(1, "Work", "alice@example.org")

    @Before
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @After
    fun clear() = NewMailNotifier(context).clear()

    @Test
    fun showsSenderAndSubjectButHidesThemOnTheLockScreen() {
        val notifier = NewMailNotifier(context)

        notifier.show(listOf(mail(1, "Quarterly report")))

        val shown = awaitNotifications(1).single().notification
        assertTrue(notifier.enabled)
        assertEquals("Bob", shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Quarterly report", shown.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
        assertEquals(context.getString(R.string.new_mail), shown.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(null, shown.publicVersion.extras.getString(Notification.EXTRA_TEXT))
    }

    private fun awaitNotifications(count: Int) = generateSequence {
        Thread.sleep(100)
        manager.activeNotifications.toList()
    }.take(50).first { it.size == count }

    private fun mail(id: Int, subject: String) =
        InboxItem(account, Message(id, mailboxId = 1, subject = subject, sentAt = 1_700_000_000, from = listOf(Address("Bob", "bob@example.org"))))
}
