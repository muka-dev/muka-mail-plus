/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.Context
import android.graphics.Color
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import de.mko.mail.core.InboxItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    reader: Reader,
    onBack: () -> Unit,
    onLink: (String) -> Boolean,
    onReply: (() -> Unit)? = null,
    onReplyAll: (() -> Unit)? = null,
    onForward: (() -> Unit)? = null,
    onEditDraft: (() -> Unit)? = null,
    onUnread: () -> Unit = {},
    onDelete: () -> Unit = {},
    senderInfo: @Composable () -> Unit = {},
    attachments: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onUnread) {
                        Icon(Icons.Default.Email, stringResource(R.string.mark_unread))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, stringResource(R.string.delete))
                    }
                },
            )
        },
        bottomBar = { ReaderActions(onReply, onReplyAll, onForward, onEditDraft) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ReaderHeader(reader.item, senderInfo)
            attachments()
            when {
                reader.failed -> Text(stringResource(R.string.error_message), Modifier.padding(20.dp))
                reader.document == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp))
                else -> AndroidView(
                    factory = { lockedDownWebView(it, onLink) },
                    update = { it.loadDataWithBaseURL(null, reader.document, "text/html", "utf-8", null) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun ReaderHeader(item: InboxItem, senderInfo: @Composable () -> Unit) {
    val message = item.message
    val sender = message.from.firstOrNull()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            message.subject?.ifBlank { null } ?: stringResource(R.string.no_subject),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(senderName(sender), accountTone(item.account.id))
            Column(Modifier.weight(1f)) {
                Text(senderName(sender), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                sender?.email?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(shortDate(message.sentAt), style = MaterialTheme.typography.labelMedium, color = muted)
        }
        senderInfo()
    }
}

@Composable
private fun ReaderActions(
    onReply: (() -> Unit)?,
    onReplyAll: (() -> Unit)?,
    onForward: (() -> Unit)?,
    onEditDraft: (() -> Unit)?,
) {
    val main = onReply ?: onEditDraft ?: return
    val more = listOfNotNull(onReplyAll?.let { R.string.reply_all to it }, onForward?.let { R.string.forward to it })
    var showMore by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = main, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
            Text(
                stringResource(if (onReply != null) R.string.reply else R.string.edit_draft),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (more.isNotEmpty()) {
            Box {
                FilledTonalIconButton(onClick = { showMore = true }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.more_actions))
                }
                DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                    more.forEach { (label, action) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                showMore = false
                                action()
                            },
                        )
                    }
                }
            }
        }
    }
}

private val LINK_SCHEMES = setOf("http", "https", "mailto", "tel")

private fun lockedDownWebView(context: Context, onLink: (String) -> Boolean) = WebView(context).apply {
    setBackgroundColor(Color.TRANSPARENT)
    settings.javaScriptEnabled = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.blockNetworkLoads = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.hasGesture() && request.url.scheme in LINK_SCHEMES) onLink(request.url.toString())
            return true
        }
    }
}
