/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LoginFlowTest {
    private val server = MockWebServer()
    private val flow = LoginFlow(OkHttpClient(), userAgent = "Muka Mail")

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun startReturnsLoginPageAndPollData() = runTest {
        server.enqueue(MockResponse().setBody(startJson("https://cloud.example.com")))

        val session = flow.start(server.url("/nc/"))

        assertEquals("https://cloud.example.com/login/v2/flow/abc", session.loginUrl.toString())
        assertEquals("https://cloud.example.com/login/v2/poll", session.pollUrl.toString())
        assertEquals("secret", session.token)
        val request = server.takeRequest()
        assertEquals("POST /nc/index.php/login/v2 HTTP/1.1", request.requestLine)
        assertEquals("Muka Mail", request.getHeader("User-Agent"))
    }

    @Test
    fun startFailsWhenTheServerIsNotNextcloud() {
        server.enqueue(MockResponse().setBody("<html>hello</html>"))

        assertThrows(IOException::class.java) { runTest { flow.start(server.url("/")) } }
    }

    @Test
    fun pollReturnsNullUntilTheUserHasConfirmed() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("[]"))

        assertNull(flow.poll(session()))
    }

    @Test
    fun pollReturnsCredentialsAfterConfirmation() = runTest {
        server.enqueue(MockResponse().setBody("""{"server":"https://cloud.example.com/nc","loginName":"alice","appPassword":"app-pw"}"""))

        val credentials = flow.poll(session())

        assertEquals(Credentials("https://cloud.example.com/nc/", "alice", "app-pw"), credentials)
        assertEquals("token=secret", server.takeRequest().body.readUtf8())
    }

    @Test
    fun pollFailsOnServerError() {
        server.enqueue(MockResponse().setResponseCode(500))

        val error = assertThrows(HttpException::class.java) { runTest { flow.poll(session()) } }

        assertEquals(500, error.code)
    }

    @Test
    fun revokeDeletesTheAppPassword() = runTest {
        server.enqueue(MockResponse().setBody("{}"))

        flow.revoke(Credentials(server.url("/nc/").toString(), "alice", "app-pw"))

        val request = server.takeRequest()
        assertEquals("DELETE /nc/ocs/v2.php/core/apppassword HTTP/1.1", request.requestLine)
        assertEquals("true", request.getHeader("OCS-APIRequest"))
        assertEquals("Basic YWxpY2U6YXBwLXB3", request.getHeader("Authorization"))
    }

    @Test
    fun upgradesHttpUrlsReportedBehindATlsProxy() {
        val entered = "https://cloud.example.com/".toHttpUrl()

        assertEquals("https://cloud.example.com/x", "http://cloud.example.com/x".toHttpUrl().secureLike(entered).toString())
        assertEquals("https://other.example.com:8443/x", "https://other.example.com:8443/x".toHttpUrl().secureLike(entered).toString())
        assertTrue("http://a/x".toHttpUrl().secureLike("http://a/".toHttpUrl()).toString().startsWith("http:"))
    }

    private fun session() = LoginSession(
        loginUrl = server.url("/login"),
        pollUrl = server.url("/login/v2/poll"),
        token = "secret",
    )

    private fun startJson(base: String) =
        """{"poll":{"token":"secret","endpoint":"$base/login/v2/poll"},"login":"$base/login/v2/flow/abc"}"""
}
