/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class Credentials(val server: String, val loginName: String, val appPassword: String) {
    override fun toString() = "Credentials($loginName@$server)"
}

data class LoginSession(val loginUrl: HttpUrl, val pollUrl: HttpUrl, val token: String)

class LoginFlow(private val http: OkHttpClient, private val userAgent: String) {
    suspend fun start(server: HttpUrl): LoginSession {
        val request = Request.Builder()
            .url(server.newBuilder().addPathSegments("index.php/login/v2").build())
            .header("User-Agent", userAgent)
            .post(FormBody.Builder().build())
            .build()
        val response = decode<StartResponse>(http.fetch(request))
        return LoginSession(
            loginUrl = response.login.toUrl().secureLike(server),
            pollUrl = response.poll.endpoint.toUrl().secureLike(server),
            token = response.poll.token,
        )
    }

    suspend fun poll(session: LoginSession): Credentials? {
        val request = Request.Builder()
            .url(session.pollUrl)
            .header("User-Agent", userAgent)
            .post(FormBody.Builder().add("token", session.token).build())
            .build()
        val body = try {
            http.fetch(request)
        } catch (e: HttpException) {
            if (e.code == 404) return null
            throw e
        }
        val response = decode<PollResponse>(body)
        val server = response.server.toUrl().secureLike(session.pollUrl)
        return Credentials(server.toString().trimEnd('/') + "/", response.loginName, response.appPassword)
    }

    suspend fun revoke(credentials: Credentials) {
        val request = Request.Builder()
            .url(credentials.resolve("ocs/v2.php/core/apppassword").build())
            .authenticate(credentials)
            .delete()
            .build()
        http.fetch(request)
    }

    private fun String.toUrl() = toHttpUrlOrNull() ?: throw IOException("Server returned an invalid address")

    @Serializable
    private class StartResponse(val poll: Poll, val login: String)

    @Serializable
    private class Poll(val token: String, val endpoint: String)

    @Serializable
    private class PollResponse(val server: String, val loginName: String, val appPassword: String)
}
