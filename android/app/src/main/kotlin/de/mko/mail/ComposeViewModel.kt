/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mko.mail.core.Account
import de.mko.mail.core.Address
import de.mko.mail.core.AttachmentLostException
import de.mko.mail.core.Draft
import de.mko.mail.core.DraftAttachment
import de.mko.mail.core.DraftGoneException
import de.mko.mail.core.InboxItem
import de.mko.mail.core.MailApi
import de.mko.mail.core.MailSender
import de.mko.mail.core.MessageBody
import de.mko.mail.core.Recipients
import de.mko.mail.core.SendResult
import de.mko.mail.core.from
import de.mko.mail.core.newDraft
import de.mko.mail.core.parseRecipients
import de.mko.mail.core.toDraft
import de.mko.mail.core.toForward
import de.mko.mail.core.toRecipientText
import de.mko.mail.core.toReply
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TYPING_PAUSE_MS = 300L

data class Suggestions(val term: String, val addresses: List<Address>)

enum class ReplyMode { REPLY, REPLY_ALL, FORWARD }

data class ComposeState(
    val draft: Draft,
    val to: String = draft.to.toRecipientText(),
    val cc: String = draft.cc.toRecipientText(),
    val bcc: String = draft.bcc.toRecipientText(),
    val changed: Boolean = false,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
) {
    private val recipients: List<Recipients> get() = listOf(to, cc, bcc).map(::parseRecipients)
    val invalidRecipients get() = recipients.flatMap { it.invalid }
    val canSend get() = !busy && invalidRecipients.isEmpty() && recipients.any { it.valid.isNotEmpty() }

    fun toDraft(): Draft {
        val (to, cc, bcc) = recipients.map { it.valid }
        return draft.copy(to = to, cc = cc, bcc = bcc)
    }
}

class ComposeViewModel(application: Application) : AndroidViewModel(application) {
    private val store = CredentialStore(application)
    private var job: Job? = null
    private var searchJob: Job? = null

    private val mutableState = MutableStateFlow<ComposeState?>(null)
    val state = mutableState.asStateFlow()

    private val mutableNotice = MutableStateFlow<Int?>(null)
    val notice = mutableNotice.asStateFlow()

    private val mutableSuggestions = MutableStateFlow<Suggestions?>(null)
    val suggestions = mutableSuggestions.asStateFlow()

    /** Suggestions are a convenience: without them the address can still be typed, so a failure stays silent. */
    fun suggest(term: String) {
        searchJob?.cancel()
        val credentials = store.load() ?: return
        searchJob = viewModelScope.launch {
            delay(TYPING_PAUSE_MS)
            try {
                mutableSuggestions.value = Suggestions(term, MailApi(httpClient, credentials).suggestRecipients(term))
            } catch (_: IOException) {
                mutableSuggestions.value = null
            }
        }
    }

    fun startNew(account: Account) {
        mutableState.value = ComposeState(newDraft(account))
    }

    fun startReply(item: InboxItem, body: MessageBody, mode: ReplyMode) {
        val header = quoteHeader(item)
        val draft = when (mode) {
            ReplyMode.REPLY -> body.toReply(item.account, all = false, quoteHeader = header)
            ReplyMode.REPLY_ALL -> body.toReply(item.account, all = true, quoteHeader = header)
            ReplyMode.FORWARD -> body.toForward(item.account, header)
        }
        mutableState.value = ComposeState(draft)
    }

    fun editDraft(item: InboxItem, body: MessageBody) {
        mutableState.value = ComposeState(body.toDraft(item.account, item.message.id, item.message.inReplyTo))
    }

    fun edit(change: (ComposeState) -> ComposeState) = mutableState.update { state ->
        if (state == null || state.busy) state else change(state).copy(changed = true)
    }

    fun changeSender(account: Account) = edit { it.copy(draft = it.draft.from(account)) }

    fun remove(attachment: DraftAttachment) = editAttachments { it - attachment }

    fun attach(files: List<Uri>) {
        if (files.isEmpty()) return
        work(R.string.error_upload) { api, state ->
            files.forEach { file ->
                val uploaded = upload(api, state.draft.origin.id, file)
                update { it.copy(draft = it.draft.copy(attachments = it.draft.attachments + uploaded), changed = true) }
            }
        }
    }

    fun attachFromCloud(path: String) = editAttachments { it + DraftAttachment.fromCloud(path) }

    fun send() {
        if (state.value?.canSend != true) return
        work(R.string.error_send) { api, state ->
            val sender = MailSender(api)
            val saved = sender.save(state.toDraft())
            update { it.copy(draft = saved) }
            finish(
                when (sender.send(saved)) {
                    SendResult.SENT -> R.string.message_sent
                    SendResult.QUEUED -> R.string.message_queued
                    SendResult.FAILED -> R.string.message_failed
                },
            )
        }
    }

    fun saveDraft() = work(R.string.error_save_draft) { api, state ->
        MailSender(api).store(state.toDraft())
        finish(R.string.draft_saved)
    }

    fun discard() {
        job?.cancel()
        searchJob?.cancel()
        mutableSuggestions.value = null
        mutableState.value = null
    }

    fun noticeShown() {
        mutableNotice.value = null
    }

    private fun editAttachments(change: (List<DraftAttachment>) -> List<DraftAttachment>) =
        edit { it.copy(draft = it.draft.copy(attachments = change(it.draft.attachments))) }

    private fun work(@StringRes failure: Int, block: suspend (MailApi, ComposeState) -> Unit) {
        val state = state.value ?: return
        if (state.busy) return
        val credentials = store.load() ?: return
        update { it.copy(busy = true, error = null) }
        job = viewModelScope.launch {
            try {
                block(MailApi(httpClient, credentials), state)
                update { it.copy(busy = false) }
            } catch (_: DraftGoneException) {
                update { it.copy(busy = false, error = R.string.error_draft_gone, draft = it.draft.copy(serverId = null)) }
            } catch (e: AttachmentLostException) {
                update { it.copy(busy = false, error = R.string.error_attachment_lost, draft = e.draft) }
            } catch (_: IOException) {
                update { it.copy(busy = false, error = failure) }
            } catch (_: SecurityException) {
                update { it.copy(busy = false, error = failure) }
            }
        }
    }

    private fun update(change: (ComposeState) -> ComposeState) = mutableState.update { it?.let(change) }

    private fun finish(@StringRes result: Int) {
        mutableState.value = null
        mutableNotice.value = result
    }

    private suspend fun upload(api: MailApi, accountId: Int, file: Uri): DraftAttachment = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val name = resolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        api.upload(accountId, name ?: "attachment", resolver.getType(file) ?: "application/octet-stream") {
            resolver.openInputStream(file) ?: throw FileNotFoundException()
        }
    }

    private fun quoteHeader(item: InboxItem): String {
        val sender = item.message.from.firstOrNull()
        val date = DateUtils.formatDateTime(
            getApplication(),
            item.message.sentAt * DateUtils.SECOND_IN_MILLIS,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME,
        )
        return getApplication<Application>().getString(R.string.quote_header, date, listOfNotNull(sender).toRecipientText())
    }
}
