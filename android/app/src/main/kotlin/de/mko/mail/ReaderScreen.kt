/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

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
    senderInfo: @Composable () -> Unit = {},
    attachments: @Composable () -> Unit = {},
) {
    val message = reader.item.message
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = {
            Row(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ReaderAction(R.string.reply, onReply)
                ReaderAction(R.string.reply_all, onReplyAll)
                ReaderAction(R.string.forward, onForward)
                ReaderAction(R.string.edit_draft, onEditDraft)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    message.subject?.ifBlank { null } ?: stringResource(R.string.no_subject),
                    style = MaterialTheme.typography.titleLarge,
                )
                val sender = message.from.firstOrNull()
                Text(senderName(sender), style = MaterialTheme.typography.titleSmall)
                Text(
                    sender?.email.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                senderInfo()
            }
            attachments()
            when {
                reader.failed -> Text(stringResource(R.string.error_message), Modifier.padding(16.dp))
                reader.document == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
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
private fun ReaderAction(label: Int, onClick: (() -> Unit)?) {
    if (onClick != null) TextButton(onClick = onClick) { Text(stringResource(label)) }
}

private val LINK_SCHEMES = setOf("http", "https", "mailto", "tel")

private fun lockedDownWebView(context: Context, onLink: (String) -> Boolean) = WebView(context).apply {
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
