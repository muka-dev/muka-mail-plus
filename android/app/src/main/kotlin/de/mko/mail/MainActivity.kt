/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import de.mko.mail.core.Account
import de.mko.mail.core.InboxItem
import de.mko.mail.core.MessageBody
import de.mko.mail.core.invitation

class MainActivity : ComponentActivity() {
    private val viewModel: MailViewModel by viewModels()
    private val composer: ComposeViewModel by viewModels()
    private val attachments: AttachmentViewModel by viewModels()
    private val cloud: CloudViewModel by viewModels()
    private val invitations: InvitationViewModel by viewModels()
    private val zugkraft: ZugkraftViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val state by viewModel.state.collectAsState()
                NewMailAlerts(state.signedIn)
                val zugkraftState by zugkraft.state.collectAsState()
                var showZugkraft by rememberSaveable { mutableStateOf(false) }
                val reader = state.reader
                val message by composer.state.collectAsState()
                Notices()
                LaunchedEffect(state.signedIn) {
                    if (!state.signedIn) {
                        composer.discard()
                        attachments.clear()
                        cloud.clear()
                        invitations.clear()
                    }
                }
                when {
                    !state.signedIn -> LoginScreen(
                        waiting = state.waitingForBrowser,
                        error = state.error,
                        onSignIn = { viewModel.signIn(it, ::openLink) },
                        onCancel = viewModel::cancelSignIn,
                    )
                    message != null -> message?.let { Composer(it, state.accounts.map { entry -> entry.account }) }
                    reader != null -> {
                        BackHandler(onBack = viewModel::closeReader)
                        MessageReader(reader, state)
                    }
                    else -> InboxScreen(
                        state = state,
                        onSelect = viewModel::select,
                        onOpen = viewModel::open,
                        onRefresh = viewModel::refresh,
                        onLoadMore = viewModel::loadMore,
                        onCompose = (state.folder?.account ?: state.accounts.firstOrNull()?.account)?.let { { composer.startNew(it) } },
                        onSignOut = {
                            zugkraft.disconnect()
                            viewModel.signOut()
                        },
                        onZugkraft = { showZugkraft = true },
                        onSeen = viewModel::setSeen,
                        onDelete = viewModel::delete,
                        onUndoDelete = viewModel::undoDelete,
                    )
                }
                if (showZugkraft && state.signedIn) {
                    ZugkraftDialog(
                        state = zugkraftState,
                        onConnect = zugkraft::connect,
                        onDisconnect = zugkraft::disconnect,
                        onDismiss = { showZugkraft = false },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.refresh()
    }

    @Composable
    private fun Composer(message: ComposeState, accounts: List<Account>) {
        val suggestions by composer.suggestions.collectAsState()
        val files by cloud.state.collectAsState()
        var choosing by rememberSaveable { mutableStateOf(false) }
        if (choosing) {
            FilePicker(
                state = files,
                onOpen = cloud::open,
                onPick = {
                    choosing = false
                    composer.attachFromCloud(it)
                },
                onDismiss = { choosing = false },
            )
        }
        ComposeScreen(
            state = message,
            accounts = accounts,
            onEdit = composer::edit,
            onSender = composer::changeSender,
            onAttach = composer::attach,
            onRemove = composer::remove,
            onSend = composer::send,
            onSaveDraft = composer::saveDraft,
            onDiscard = composer::discard,
            suggestions = suggestions,
            onSuggest = composer::suggest,
            onAttachFromCloud = { choosing = true },
        )
    }

    @Composable
    private fun MessageReader(reader: Reader, state: UiState) {
        val item = reader.item
        val body = reader.body
        val customers by zugkraft.state.collectAsState()
        LaunchedEffect(item.message.id) { zugkraft.lookUp(item) }
        val isDraft = state.accounts.flatMap { it.mailboxes }.any { it.id == item.message.mailboxId && "drafts" in it.specialUse }
        fun action(mode: ReplyMode) = if (body == null || isDraft) null else ({ composer.startReply(item, body, mode) })
        ReaderScreen(
            reader = reader,
            onBack = viewModel::closeReader,
            onLink = ::openLink,
            onReply = action(ReplyMode.REPLY),
            onReplyAll = action(ReplyMode.REPLY_ALL),
            onForward = action(ReplyMode.FORWARD),
            onEditDraft = if (body == null || !isDraft) null else ({ editDraft(item, body) }),
            onUnread = {
                viewModel.closeReader()
                viewModel.setSeen(item, seen = false)
            },
            onDelete = { viewModel.delete(item) },
            senderInfo = {
                val access = customers.access
                val sender = customers.sender?.takeIf { it.messageId == item.message.id }
                if (access != null && sender != null) {
                    ZugkraftPanel(access, sender, onTakeOver = zugkraft::takeOver, onLink = ::openLink)
                }
            },
        ) {
            val downloads by attachments.state.collectAsState()
            val folders by cloud.state.collectAsState()
            var movingId by rememberSaveable(item.message.id) { mutableStateOf<String?>(null) }
            body?.attachments?.find { it.id == movingId }?.let { attachment ->
                FolderPicker(
                    state = folders,
                    onOpen = cloud::open,
                    onPick = {
                        movingId = null
                        attachments.saveToCloud(item.message.id, attachment, it)
                    },
                    onDismiss = { movingId = null },
                )
            }
            val invitation = remember(body) { body?.invitation() }
            invitation?.let {
                val answer by invitations.state.collectAsState()
                LaunchedEffect(item.message.id) { invitations.lookUp(item.message.id, it) }
                InvitationCard(it, answer.takeIf { it.messageId == item.message.id } ?: AnswerState()) { choice ->
                    invitations.answer(it, choice)
                }
            }
            AttachmentList(
                attachments = body?.attachments.orEmpty(),
                isLoading = { downloads.isLoading(item.message.id, it) },
                onOpen = { attachments.open(item.message.id, it, ::openFile) },
                onSave = { attachment, target -> attachments.save(item.message.id, attachment, target) },
                onSaveToCloud = { movingId = it.id },
            )
        }
    }

    @Composable
    private fun Notices() {
        val sent by composer.notice.collectAsState()
        val downloads by attachments.state.collectAsState()
        LaunchedEffect(sent) {
            sent?.let {
                showToast(it)
                composer.noticeShown()
            }
        }
        LaunchedEffect(downloads.notice) {
            downloads.notice?.let {
                showToast(it)
                attachments.noticeShown()
            }
        }
    }

    private fun editDraft(item: InboxItem, body: MessageBody) {
        composer.editDraft(item, body)
        viewModel.closeReader()
    }

    private fun showToast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun openFile(uri: Uri, type: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun openLink(url: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
