/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.Address
import de.mko.mail.core.InboxItem
import de.mko.mail.core.displayName

@Composable
fun MessageRow(
    item: InboxItem,
    accountName: String?,
    onClick: () -> Unit,
    onSeen: (Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val seen = item.message.flags.seen
    val swipe = rememberSwipeToDismissBoxState()
    // currentValue already changes under the finger, settledValue only once the row was let go.
    LaunchedEffect(swipe.settledValue) {
        when (swipe.settledValue) {
            SwipeToDismissBoxValue.StartToEnd -> {
                onSeen(!seen)
                swipe.reset()
            }
            SwipeToDismissBoxValue.EndToStart -> {
                onDelete()
                // The state outlives the row, so without this an undone row would delete itself again.
                swipe.snapTo(SwipeToDismissBoxValue.Settled)
            }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    val seenAction = CustomAccessibilityAction(stringResource(if (seen) R.string.mark_unread else R.string.mark_read)) {
        onSeen(!seen)
        true
    }
    val deleteAction = CustomAccessibilityAction(stringResource(R.string.delete)) {
        onDelete()
        true
    }
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = { SwipeBackground(swipe.dismissDirection, seen) },
        modifier = modifier,
    ) {
        RowContent(
            item,
            accountName,
            Modifier.background(MaterialTheme.colorScheme.background).clickable(onClick = onClick)
                .semantics { customActions = listOf(seenAction, deleteAction) },
        )
    }
}

@Composable
private fun RowContent(item: InboxItem, accountName: String?, modifier: Modifier) {
    val message = item.message
    val colors = MaterialTheme.colorScheme
    val tone = accountTone(item.account.id)
    val sender = senderName(message.from.firstOrNull())
    val weight = if (message.flags.seen) FontWeight.Normal else FontWeight.SemiBold
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Avatar(sender, if (message.flags.seen) AccountTone(colors.surfaceContainerHigh, colors.onSurfaceVariant) else tone)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    sender,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = weight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(shortDate(message.sentAt), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                if (!message.flags.seen) {
                    val unread = stringResource(R.string.unread)
                    Box(
                        Modifier.size(8.dp).clip(CircleShape).background(colors.primary)
                            .semantics { contentDescription = unread },
                    )
                }
            }
            Text(
                message.subject?.ifBlank { null } ?: stringResource(R.string.no_subject),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = weight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val preview = message.previewText?.trim().orEmpty()
            if (preview.isNotEmpty() || accountName != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        preview,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (accountName != null) {
                        Text(accountName, style = MaterialTheme.typography.labelMedium, color = tone.content, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeBackground(direction: SwipeToDismissBoxValue, seen: Boolean) {
    val colors = MaterialTheme.colorScheme
    when (direction) {
        SwipeToDismissBoxValue.Settled -> Unit
        SwipeToDismissBoxValue.StartToEnd -> Box(
            Modifier.fillMaxSize().background(colors.primaryContainer).padding(horizontal = 28.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Icon(if (seen) Icons.Default.Email else Icons.Default.Check, contentDescription = null, tint = colors.onPrimaryContainer)
        }
        SwipeToDismissBoxValue.EndToStart -> Box(
            Modifier.fillMaxSize().background(colors.errorContainer).padding(horizontal = 28.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Icon(Icons.Default.Delete, contentDescription = null, tint = colors.onErrorContainer)
        }
    }
}

@Composable
fun senderName(address: Address?): String = address?.displayName() ?: stringResource(R.string.unknown_sender)

@Composable
fun shortDate(seconds: Long): String {
    val millis = seconds * DateUtils.SECOND_IN_MILLIS
    val flags = if (DateUtils.isToday(millis)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
    return DateUtils.formatDateTime(LocalContext.current, millis, flags)
}
