/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mko.mail.core.parentFolder

@Composable
fun FolderPicker(state: CloudState, onOpen: (String) -> Unit, onPick: (String) -> Unit, onDismiss: () -> Unit) =
    CloudDialog(state, onOpen, onDismiss, onFile = null) {
        TextButton(onClick = { onPick(state.folder) }, enabled = !state.loading && !state.failed) {
            Text(stringResource(R.string.save_here))
        }
    }

@Composable
fun FilePicker(state: CloudState, onOpen: (String) -> Unit, onPick: (String) -> Unit, onDismiss: () -> Unit) =
    CloudDialog(state, onOpen, onDismiss, onFile = onPick) {}

@Composable
private fun CloudDialog(
    state: CloudState,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
    onFile: ((String) -> Unit)?,
    confirm: @Composable () -> Unit,
) {
    LaunchedEffect(Unit) { onOpen(state.folder) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                state.folder.substringAfterLast('/').ifEmpty { stringResource(R.string.cloud_files) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = { CloudList(state, onOpen, onFile) },
        confirmButton = confirm,
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Without [onFile] only folders are listed. */
@Composable
private fun CloudList(state: CloudState, onOpen: (String) -> Unit, onFile: ((String) -> Unit)?) = Column(Modifier.fillMaxWidth()) {
    val shown = state.files.filter { it.isFolder || onFile != null }
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.failed) Text(stringResource(R.string.error_cloud_list), color = MaterialTheme.colorScheme.error)
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        if (state.folder != "/") {
            item {
                CloudRow(stringResource(R.string.parent_folder), rememberVectorPainter(Icons.AutoMirrored.Default.ArrowBack)) {
                    onOpen(parentFolder(state.folder))
                }
            }
        }
        items(shown, key = { it.path }) { file ->
            CloudRow(file.name, painterResource(if (file.isFolder) R.drawable.ic_folder else R.drawable.ic_attachment)) {
                if (file.isFolder) onOpen(file.path) else onFile?.invoke(file.path)
            }
        }
    }
    if (!state.loading && !state.failed && shown.isEmpty()) {
        Text(
            stringResource(if (onFile == null) R.string.no_folders else R.string.empty_cloud_folder),
            Modifier.padding(vertical = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CloudRow(name: String, icon: Painter, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, contentDescription = null)
    Text(name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
}
