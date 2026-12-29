/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class MailApi(private val http: OkHttpClient, private val credentials: Credentials) {
    suspend fun accounts(): List<Account> = decode(get(url("accounts").build()))

    suspend fun mailboxes(accountId: Int): List<Mailbox> {
        val url = url("mailboxes").addQueryParameter("accountId", "$accountId").build()
        return decode<MailboxesResponse>(get(url)).mailboxes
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

    suspend fun sync(mailboxId: Int) {
        send("POST", url("mailboxes/$mailboxId/sync").build(), """{"ids":[],"init":true}""")
    }

    suspend fun changes(mailboxId: Int, knownIds: List<Int>, changedSince: Long?): MailboxChanges = decode(
        send(
            "POST",
            url("mailboxes/$mailboxId/sync").build(),
            json.encodeToString(ChangesRequest(knownIds, init = true, changedSince)),
        ),
    )

    suspend fun markSeen(messageId: Int) {
        send("PUT", url("messages/$messageId/flags").build(), """{"flags":{"seen":true}}""")
    }

    private fun url(path: String): HttpUrl.Builder = credentials.resolve("index.php/apps/mail/api/$path")

    private suspend fun get(url: HttpUrl) =
        http.fetch(Request.Builder().url(url).authenticate(credentials).build())

    private suspend fun send(method: String, url: HttpUrl, body: String) =
        http.fetch(Request.Builder().url(url).authenticate(credentials).method(method, body.toRequestBody(JSON)).build())

    @Serializable
    private class MailboxesResponse(val mailboxes: List<Mailbox>)

    @Serializable
    private class ChangesRequest(val ids: List<Int>, val init: Boolean, val changedSince: Long?)

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
