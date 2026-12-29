/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class CloudFilesTest {
    private val server = MockWebServer()
    private lateinit var files: CloudFiles

    @Before
    fun setUp() {
        server.start()
        files = CloudFiles(OkHttpClient(), Credentials(server.url("/nc/").toString(), "alice@example.org", "app-pw"))
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun listsFoldersBeforeFilesUnderTheUserId() = runTest {
        server.enqueue(principal())
        server.enqueue(
            multistatus(
                folder("/nc/remote.php/dav/files/alice/"),
                file("/nc/remote.php/dav/files/alice/a%20%26%20b.pdf", 12),
                folder("/nc/remote.php/dav/files/alice/Kunden%20%C3%84/"),
            ),
        )

        val listed = files.list("/")

        assertEquals(listOf(CloudFile("/Kunden Ä", isFolder = true), CloudFile("/a & b.pdf", isFolder = false, size = 12)), listed)
        server.takeRequest()
        val request = server.takeRequest()
        assertEquals("PROPFIND /nc/remote.php/dav/files/alice/ HTTP/1.1", request.requestLine)
        assertEquals("1", request.getHeader("Depth"))
    }

    @Test
    fun opensASubfolderAndAsksForTheUserOnlyOnce() = runTest {
        server.enqueue(principal())
        server.enqueue(multistatus(folder("/nc/remote.php/dav/files/alice/")))
        server.enqueue(
            multistatus(folder("/nc/remote.php/dav/files/alice/50%25/x/"), file("/nc/remote.php/dav/files/alice/50%25/x/y.txt", 1)),
        )

        files.list("/")
        val listed = files.list("/50%/x")

        assertEquals(listOf("/50%/x/y.txt"), listed.map { it.path })
        assertEquals(3, server.requestCount)
        repeat(2) { server.takeRequest() }
        assertEquals("/nc/remote.php/dav/files/alice/50%25/x/", server.takeRequest().path)
    }

    @Test
    fun reportsAnUnexpectedAnswer() {
        server.enqueue(MockResponse().setBody("<html><br></html>"))
        assertThrows(IOException::class.java) { runTest { files.list("/") } }

        server.enqueue(MockResponse().setBody("<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/passwd\">]><a>&b;</a>"))
        assertThrows(IOException::class.java) { runTest { files.list("/") } }
    }

    @Test
    fun findsTheParentFolder() {
        assertEquals("/", parentFolder("/a"))
        assertEquals("/a", parentFolder("/a/b"))
    }

    private fun principal() = multistatus(
        response("/nc/remote.php/dav/", "<d:current-user-principal><d:href>/nc/remote.php/dav/principals/users/alice/</d:href></d:current-user-principal>"),
    )

    private fun folder(href: String) = response(href, "<d:resourcetype><d:collection/></d:resourcetype>")

    private fun file(href: String, size: Int) = response(href, "<d:resourcetype/><d:getcontentlength>$size</d:getcontentlength>")

    private fun response(href: String, found: String) =
        """<d:response><d:href>$href</d:href>
        <d:propstat><d:prop>$found</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
        <d:propstat><d:prop><d:getcontenttype/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>"""

    private fun multistatus(vararg responses: String) = MockResponse().setResponseCode(207)
        .setBody("""<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">${responses.joinToString("")}</d:multistatus>""")
}
