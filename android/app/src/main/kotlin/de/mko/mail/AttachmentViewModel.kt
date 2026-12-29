/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.annotation.StringRes
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mko.mail.core.Attachment
import de.mko.mail.core.MailApi
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AttachmentState(private val loading: Set<String> = emptySet(), @StringRes val notice: Int? = null) {
    fun isLoading(messageId: Int, attachment: Attachment) = key(messageId, attachment) in loading

    fun started(messageId: Int, attachment: Attachment) = AttachmentState(loading + key(messageId, attachment))

    fun finished(messageId: Int, attachment: Attachment, @StringRes notice: Int?) =
        AttachmentState(loading - key(messageId, attachment), notice)

    private fun key(messageId: Int, attachment: Attachment) = "$messageId-${attachment.id}"
}

class AttachmentViewModel(application: Application) : AndroidViewModel(application) {
    private val store = CredentialStore(application)
    private val folder = File(application.cacheDir, "attachments")
    private val mutableState = MutableStateFlow(AttachmentState())
    val state = mutableState.asStateFlow()

    init {
        clear()
    }

    fun open(messageId: Int, attachment: Attachment, show: (Uri, String) -> Boolean) = download(messageId, attachment) { api ->
        val file = File(File(folder, "$messageId-${attachment.id}"), attachment.safeFileName)
        withContext(Dispatchers.IO) { file.parentFile?.mkdirs() }
        write(api, messageId, attachment) { file.outputStream() }
        val uri = FileProvider.getUriForFile(getApplication(), "${getApplication<Application>().packageName}.files", file)
        if (show(uri, attachment.viewType())) null else R.string.error_no_viewer
    }

    fun save(messageId: Int, attachment: Attachment, target: Uri) = download(messageId, attachment) { api ->
        val resolver = getApplication<Application>().contentResolver
        try {
            write(api, messageId, attachment) { resolver.openOutputStream(target) ?: throw FileNotFoundException() }
            R.string.attachment_saved
        } catch (e: IOException) {
            deleteIncomplete(resolver, target)
            throw e
        }
    }

    fun saveToCloud(messageId: Int, attachment: Attachment, folder: String) =
        download(messageId, attachment, failure = R.string.error_save_to_cloud) { api ->
            api.saveToCloud(messageId, attachment.id, folder)
            R.string.saved_to_cloud
        }

    fun clear() {
        viewModelScope.launch(Dispatchers.IO) { folder.deleteRecursively() }
    }

    fun noticeShown() = mutableState.update { it.copy(notice = null) }

    private fun download(
        messageId: Int,
        attachment: Attachment,
        @StringRes failure: Int = R.string.error_attachment,
        block: suspend (MailApi) -> Int?,
    ) {
        val api = MailApi(httpClient, store.load() ?: return)
        if (state.value.isLoading(messageId, attachment)) return
        mutableState.update { it.started(messageId, attachment) }
        viewModelScope.launch {
            val notice = try {
                block(api)
            } catch (_: IOException) {
                failure
            }
            mutableState.update { it.finished(messageId, attachment, notice) }
        }
    }

    private suspend fun write(api: MailApi, messageId: Int, attachment: Attachment, open: () -> OutputStream) =
        withContext(Dispatchers.IO) { open().use { api.download(messageId, attachment.id, it) } }

    private suspend fun deleteIncomplete(resolver: ContentResolver, target: Uri) = withContext(Dispatchers.IO) {
        try {
            DocumentsContract.deleteDocument(resolver, target)
        } catch (_: FileNotFoundException) {
            // The storage provider has already removed it.
        } catch (_: UnsupportedOperationException) {
            // Some storage providers do not allow deleting.
        }
    }
}

/** Many senders label every file as octet-stream, which no app offers to open. */
private fun Attachment.viewType(): String {
    if (mime != "application/octet-stream") return mime
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(safeFileName.substringAfterLast('.', "").lowercase()) ?: mime
}
