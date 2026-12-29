/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ZugkraftApiTest {
    private val server = MockWebServer()
    private lateinit var api: ZugkraftApi
    private lateinit var access: ZugkraftAccess

    @Before
    fun setUp() {
        server.start()
        api = ZugkraftApi(OkHttpClient())
        access = ZugkraftAccess(server.url("/").toString(), "tok", listOf(Tenant("m-ko", "m-ko.de")))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun connectsWithLoginAndKeepsOnlyTheToken() = runTest {
        server.enqueue(MockResponse().setBody("""{"token":"tok","tenants":[{"slug":"m-ko","name":"m-ko.de","color":"#fff"}]}"""))

        val result = api.connect(server.url("/"), "me@example.org", "secret", "123456")

        assertEquals(access, result)
        val request = server.takeRequest()
        assertEquals("POST /api/app/token HTTP/1.1", request.requestLine)
        assertEquals("""{"email":"me@example.org","password":"secret","totp":"123456"}""", request.body.readUtf8())
        assertNull(request.getHeader("Authorization"))
    }

    @Test
    fun connectLeavesOutAnEmptySecondFactor() = runTest {
        server.enqueue(MockResponse().setBody("""{"token":"tok","tenants":[]}"""))

        api.connect(server.url("/"), "me@example.org", "secret", " ")

        assertEquals("""{"email":"me@example.org","password":"secret"}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun wrongLoginIsReportedAsHttpError() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))

        try {
            api.connect(server.url("/"), "me@example.org", "x", "")
            fail("expected an HttpException")
        } catch (e: HttpException) {
            assertEquals(401, e.code)
        }
    }

    @Test
    fun recognisesASenderAndKeepsTheAddressOutOfTheUrl() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"slug":"m-ko","tenant":"m-ko.de","kind":"customer","name":"Praxis P","path":"/t/m-ko/customers/7"},
                    {"slug":"x","tenant":"X","kind":"something new","name":"P","path":"/t/x"}]""",
            ),
        )

        val found = api.sender(access, "p@praxis.example")

        assertEquals(
            listOf(KnownSender("m-ko", "m-ko.de", "customer", "Praxis P", "/t/m-ko/customers/7"), KnownSender("x", "X", "something new", "P", "/t/x")),
            found,
        )
        assertEquals(server.url("/t/m-ko/customers/7").toString(), access.link(found.first()))
        val request = server.takeRequest()
        assertEquals("POST /api/app/sender HTTP/1.1", request.requestLine)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertEquals("""{"email":"p@praxis.example"}""", request.body.readUtf8())
    }

    @Test
    fun handsAMailOverToTheChosenTenant() = runTest {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":3}"""))

        api.takeOver(access, "m-ko", InquiryDraft("p@praxis.example", "Dr. \"P\"", "Umzug?"))

        val request = server.takeRequest()
        assertEquals("POST /api/app/t/m-ko/inquiries HTTP/1.1", request.requestLine)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertEquals("""{"contact":"p@praxis.example","name":"Dr. \"P\"","message":"Umzug?"}""", request.body.readUtf8())
    }

    @Test
    fun disconnectRevokesTheToken() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))

        api.disconnect(access)

        val request = server.takeRequest()
        assertEquals("DELETE /api/app/token HTTP/1.1", request.requestLine)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
    }

    @Test
    fun accessSurvivesStorage() {
        assertEquals(access, ZugkraftAccess.fromJson(access.toJson()))
        assertNull(ZugkraftAccess.fromJson("{}"))
    }

    @Test
    fun draftHoldsOnlySenderSubjectAndPreview() {
        val message = Message(1, 2, "Umzug", sentAt = 0, from = listOf(Address("Dr. P", "p@praxis.example")), previewText = " Guten Tag ")

        assertEquals(InquiryDraft("p@praxis.example", "Dr. P", "Umzug\n\nGuten Tag"), message.toInquiryDraft())
    }

    @Test
    fun draftSkipsMissingPartsAndNeedsAnAddress() {
        val message = Message(1, 2, " ", sentAt = 0, from = listOf(Address("p@praxis.example", "p@praxis.example")))

        assertEquals(InquiryDraft("p@praxis.example", null, ""), message.toInquiryDraft())
        assertNull(message.copy(from = listOf(Address("P", ""))).toInquiryDraft())
        assertNull(message.copy(from = emptyList()).toInquiryDraft())
    }
}
