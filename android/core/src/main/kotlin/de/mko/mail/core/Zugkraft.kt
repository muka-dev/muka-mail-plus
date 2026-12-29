/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class Tenant(val slug: String, val name: String)

@Serializable
data class ZugkraftAccess(val server: String, val token: String, val tenants: List<Tenant>) {
    fun toJson(): String = json.encodeToString(this)

    fun link(sender: KnownSender): String = server.toHttpUrl().newBuilder().encodedPath(sender.path).build().toString()

    companion object {
        fun fromJson(text: String): ZugkraftAccess? = try {
            json.decodeFromString<ZugkraftAccess>(text)
        } catch (_: SerializationException) {
            null
        }
    }
}

@Serializable
data class KnownSender(val slug: String, val tenant: String, val kind: String, val name: String, val path: String) {
    companion object {
        const val CUSTOMER = "customer"
        const val PROSPECT = "prospect"
        const val INQUIRY = "inquiry"
    }
}

@Serializable
data class InquiryDraft(val contact: String, val name: String?, val message: String)

fun Message.toInquiryDraft(): InquiryDraft? {
    val sender = from.firstOrNull() ?: return null
    val email = sender.email?.ifBlank { null } ?: return null
    return InquiryDraft(
        contact = email,
        name = sender.label?.ifBlank { null }?.takeIf { it != email },
        message = listOfNotNull(subject, previewText).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n"),
    )
}

class ZugkraftApi(private val http: OkHttpClient) {
    suspend fun connect(server: HttpUrl, email: String, password: String, totp: String): ZugkraftAccess {
        val login = Login(email.trim(), password, totp.trim().ifEmpty { null })
        val request = Request.Builder().url(server.resolvePath("token")).post(body(login)).build()
        val response = decode<Connected>(http.fetch(request))
        return ZugkraftAccess(server.toString(), response.token, response.tenants)
    }

    suspend fun sender(access: ZugkraftAccess, email: String): List<KnownSender> =
        decode(http.fetch(access.request("sender").post(body(Lookup(email))).build()))

    suspend fun takeOver(access: ZugkraftAccess, tenant: String, draft: InquiryDraft) {
        http.fetch(access.request("t/$tenant/inquiries").post(body(draft)).build())
    }

    suspend fun disconnect(access: ZugkraftAccess) {
        http.fetch(access.request("token").delete().build())
    }

    private fun HttpUrl.resolvePath(path: String) = newBuilder().addPathSegments("api/app/$path").build()

    private fun ZugkraftAccess.request(path: String) =
        Request.Builder().url(server.toHttpUrl().resolvePath(path)).header("Authorization", "Bearer $token")

    private inline fun <reified T> body(value: T) = json.encodeToString(value).toRequestBody(JSON)

    @Serializable
    private class Login(val email: String, val password: String, val totp: String? = null)

    @Serializable
    private class Lookup(val email: String)

    @Serializable
    private class Connected(val token: String, val tenants: List<Tenant>)

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
