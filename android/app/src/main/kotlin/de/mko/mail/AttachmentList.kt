/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.Attachment

@Composable
fun AttachmentList(
    attachments: List<Attachment>,
    isLoading: (Attachment) -> Boolean,
    onOpen: (Attachment) -> Unit,
    onSave: (Attachment, Uri) -> Unit,
    onSaveToCloud: (Attachment) -> Unit,
) {
    var savingId by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { target ->
        val attachment = attachments.find { it.id == savingId }
        if (target != null && attachment != null) onSave(attachment, target)
    }
    if (attachments.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attachments.forEach { attachment ->
            AttachmentRow(
                attachment = attachment,
                loading = isLoading(attachment),
                onOpen = { onOpen(attachment) },
                onSave = {
                    savingId = attachment.id
                    picker.launch(attachment.safeFileName)
                },
                onSaveToCloud = { onSaveToCloud(attachment) },
            )
        }
    }
}

@Composable
private fun AttachmentRow(
    attachment: Attachment,
    loading: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onSaveToCloud: () -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !loading, onClick = onOpen).padding(start = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_attachment), contentDescription = null)
            Text(attachment.safeFileName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(
                Formatter.formatShortFileSize(LocalContext.current, attachment.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
                IconButton(onClick = { choosing = true }, enabled = !loading) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(painterResource(R.drawable.ic_download), stringResource(R.string.save_attachment, attachment.safeFileName))
                    }
                }
                ChoiceMenu(
                    open = choosing,
                    choices = listOf(R.string.save_to_device to onSave, R.string.save_to_cloud to onSaveToCloud),
                    onDismiss = { choosing = false },
                )
            }
        }
    }
}
