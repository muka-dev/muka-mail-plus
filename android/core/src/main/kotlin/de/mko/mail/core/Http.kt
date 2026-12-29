/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials as BasicAuth
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody

class HttpException(val code: Int) : IOException("HTTP $code")

internal val json = Json { ignoreUnknownKeys = true }

internal suspend fun OkHttpClient.fetch(request: Request): String = fetch(request) { it.string() }

internal suspend fun <T> OkHttpClient.fetch(request: Request, read: (ResponseBody) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) throw HttpException(it.code)
                        read(it.body!!)
                    }
                }
                result.fold(continuation::resume, continuation::resumeWithException)
            }
        })
    }

internal inline fun <reified T> decode(text: String): T = try {
    json.decodeFromString<T>(text)
} catch (e: SerializationException) {
    throw IOException("Unexpected response from server", e)
}

internal fun Request.Builder.authenticate(credentials: Credentials) = this
    .header("Authorization", BasicAuth.basic(credentials.loginName, credentials.appPassword, Charsets.UTF_8))
    .header("OCS-APIRequest", "true")
    .header("Accept", "application/json")

internal fun Credentials.resolve(path: String): HttpUrl.Builder =
    server.toHttpUrl().newBuilder().addPathSegments(path)

internal fun HttpUrl.secureLike(entered: HttpUrl): HttpUrl =
    if (entered.isHttps && !isHttps) newBuilder().scheme("https").build() else this
