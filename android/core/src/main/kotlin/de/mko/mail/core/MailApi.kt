/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source

class MailApi(private val http: OkHttpClient, private val credentials: Credentials) {
    suspend fun accounts(): List<Account> = decode(get(url("accounts").build()))

    suspend fun mailboxes(accountId: Int): List<Mailbox> {
        val url = url("mailboxes").addQueryParameter("accountId", "$accountId").build()
        return decode<MailboxesResponse>(get(url)).mailboxes
    }

    /** Contacts and earlier correspondents. Nextcloud groups are left out because they have no email address. */
    suspend fun suggestRecipients(term: String): List<Address> {
        val url = url("autoComplete").addQueryParameter("term", term).build()
        return decode<List<Address>>(get(url)).filter { isEmailAddress(it.email) }.distinctBy { it.email?.lowercase() }
    }

    suspend fun messages(mailboxId: Int, limit: Int, before: Long? = null): List<Message> {
        val url = url("messages")
            .addQueryParameter("mailboxId", "$mailboxId")
            .addQueryParameter("limit", "$limit")
            .addQueryParameter("view", "singleton")
            .apply { if (before != null) addQueryParameter("cursor", "$before") }
            .build()
        return decode(get(url))
    }

    suspend fun body(messageId: Int): MessageBody = decode(get(url("messages/$messageId/body").build()))

    suspend fun sync(mailboxId: Int, knownIds: List<Int> = emptyList(), changedSince: Long? = null): MailboxChanges {
        val request = json.encodeToString(SyncRequest(knownIds, init = true, changedSince))
        return decode(send("POST", url("mailboxes/$mailboxId/sync").build(), request))
    }

    suspend fun setSeen(messageId: Int, seen: Boolean) {
        send("PUT", url("messages/$messageId/flags").build(), """{"flags":{"seen":$seen}}""")
    }

    suspend fun delete(messageId: Int) {
        http.fetch(Request.Builder().url(url("messages/$messageId").build()).authenticate(credentials).delete().build())
    }

    suspend fun download(messageId: Int, attachmentId: String, target: OutputStream) {
        val request = Request.Builder().url(url("messages/$messageId/attachment/$attachmentId").build()).authenticate(credentials)
        http.fetch(request.build()) { it.byteStream().copyTo(target) }
    }

    /** The server copies the attachment itself, so it does not pass through the phone. */
    suspend fun saveToCloud(messageId: Int, attachmentId: String, folder: String) {
        send("POST", url("messages/$messageId/attachment/$attachmentId").build(), json.encodeToString(mapOf("targetPath" to folder)))
    }

    suspend fun upload(accountId: Int, name: String, mime: String, open: () -> InputStream): DraftAttachment {
        val file = object : RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()

            override fun writeTo(sink: BufferedSink) {
                open().source().use(sink::writeAll)
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("accountId", "$accountId")
            .addFormDataPart("attachment", name, file)
            .build()
        val request = Request.Builder().url(url("attachments").build()).authenticate(credentials).post(body).build()
        return decode<LocalAttachment>(http.fetch(request)).toDraftAttachment()
    }

    internal suspend fun createDraft(draft: Draft): StoredDraft =
        decode<Envelope<StoredDraft>>(send("POST", url("drafts").build(), draft.toRequest(draft.replaces))).data

    internal suspend fun updateDraft(id: Int, draft: Draft): StoredDraft =
        decode<Envelope<StoredDraft>>(send("PUT", url("drafts/$id").build(), draft.toRequest(draftId = null))).data

    internal suspend fun moveDraft(id: Int) {
        send("POST", url("drafts/move/$id").build(), "{}")
    }

    internal suspend fun queueDraft(id: Int, sendAt: Long) {
        send("POST", url("outbox/from-draft/$id").build(), """{"sendAt":$sendAt}""")
    }

    internal suspend fun sendQueued(id: Int) {
        send("POST", url("outbox/$id").build(), "{}")
    }

    internal suspend fun queued(id: Int): QueuedMessage =
        decode<Envelope<QueuedMessage>>(get(url("outbox/$id").build())).data

    private fun url(path: String): HttpUrl.Builder = credentials.resolve("index.php/apps/mail/api/$path")

    private suspend fun get(url: HttpUrl) =
        http.fetch(Request.Builder().url(url).authenticate(credentials).build())

    private suspend fun send(method: String, url: HttpUrl, body: String) =
        http.fetch(Request.Builder().url(url).authenticate(credentials).method(method, body.toRequestBody(JSON)).build())

    @Serializable
    private class MailboxesResponse(val mailboxes: List<Mailbox>)

    @Serializable
    private class SyncRequest(val ids: List<Int>, val init: Boolean, val changedSince: Long? = null)

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
