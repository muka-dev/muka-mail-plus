/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import de.mko.mail.core.InboxItem
import java.util.concurrent.TimeUnit

class NewMailNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.new_mail), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    val enabled: Boolean
        get() = manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE

    fun show(items: List<InboxItem>) =
        items.take(MAX_SHOWN).forEach { manager.notify(it.message.id, notification(it)) }

    fun clear() = manager.cancelAll()

    private fun notification(item: InboxItem): Notification {
        val sender = item.message.from.firstOrNull()
        return builder()
            .setContentTitle(sender?.label ?: sender?.email ?: context.getString(R.string.unknown_sender))
            .setContentText(item.message.subject?.ifBlank { null } ?: context.getString(R.string.no_subject))
            .setSubText(item.account.email)
            .setWhen(TimeUnit.SECONDS.toMillis(item.message.sentAt))
            .setShowWhen(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder().setContentTitle(context.getString(R.string.new_mail)).build())
            .build()
    }

    private fun builder() = Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_new_mail)
        .setCategory(Notification.CATEGORY_EMAIL)
        .setAutoCancel(true)
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )

    private companion object {
        const val CHANNEL = "new-mail"
        const val MAX_SHOWN = 10
    }
}
