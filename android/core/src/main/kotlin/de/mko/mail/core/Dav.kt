/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException

internal const val DAV_NAMESPACE = "DAV:"
internal const val CALDAV_NAMESPACE = "urn:ietf:params:xml:ns:caldav"

internal class DavResource(val url: HttpUrl, private val properties: List<Element>) {
    fun property(namespace: String, name: String): Element? =
        properties.firstOrNull { it.namespaceURI == namespace && it.localName == name }

    val isCollection get() = property(DAV_NAMESPACE, "resourcetype")?.descendants(DAV_NAMESPACE, "collection").orEmpty().isNotEmpty()
}

internal class DavClient(private val http: OkHttpClient, private val credentials: Credentials) {
    /** The login name can be an email address, but the paths below need the user id. */
    suspend fun userId(): String {
        val own = query("PROPFIND", root().build(), 0, "<d:propfind $NAMESPACES><d:prop><d:current-user-principal/></d:prop></d:propfind>")
        val principal = own.firstOrNull()?.property(DAV_NAMESPACE, "current-user-principal")?.descendants(DAV_NAMESPACE, "href")?.firstOrNull()
        val url = principal?.let { root().build().resolve(it.textContent.trim()) }
        return url?.names()?.lastOrNull() ?: throw IOException("Server did not name the user")
    }

    fun root(): HttpUrl.Builder = credentials.resolve("remote.php/dav/")

    suspend fun query(method: String, url: HttpUrl, depth: Int, body: String): List<DavResource> {
        val request = Request.Builder().url(url).authenticate(credentials)
            .header("Depth", "$depth")
            .method(method, body.toRequestBody(XML))
            .build()
        return parseMultistatus(http.fetch(request), url)
    }

    /** Fails when somebody else changed the file since [etag], or created it when [etag] is null. */
    suspend fun putCalendar(url: HttpUrl, text: String, etag: String?) {
        val request = Request.Builder().url(url).authenticate(credentials).put(text.toRequestBody(CALENDAR))
        if (etag == null) request.header("If-None-Match", "*") else request.header("If-Match", etag)
        http.fetch(request.build())
    }

    companion object {
        const val NAMESPACES = "xmlns:d=\"DAV:\" xmlns:c=\"urn:ietf:params:xml:ns:caldav\""
        private val CALENDAR = "text/calendar; charset=utf-8".toMediaType()
        private val XML = "application/xml; charset=utf-8".toMediaType()
    }
}

internal fun HttpUrl.names() = pathSegments.filter { it.isNotEmpty() }

internal fun Element.descendants(namespace: String, name: String): List<Element> {
    val found = getElementsByTagNameNS(namespace, name)
    return List(found.length) { found.item(it) as Element }
}

private fun Element.childElements(): List<Element> = List(childNodes.length) { childNodes.item(it) }.filterIsInstance<Element>()

private fun parseMultistatus(text: String, base: HttpUrl): List<DavResource> {
    if ("<!DOCTYPE" in text) throw IOException("Unexpected response from server")
    val document = try {
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(InputSource(StringReader(text)))
    } catch (e: SAXException) {
        throw IOException("Unexpected response from server", e)
    }
    return document.documentElement.descendants(DAV_NAMESPACE, "response").mapNotNull { response ->
        val href = response.childElements().firstOrNull { it.localName == "href" }?.textContent?.trim()
        val url = href?.let(base::resolve) ?: return@mapNotNull null
        val found = response.childElements().filter { it.localName == "propstat" && it.isFound() }
        DavResource(url, found.flatMap { it.descendants(DAV_NAMESPACE, "prop") }.flatMap { it.childElements() })
    }
}

private fun Element.isFound() = " 200 " in "${descendants(DAV_NAMESPACE, "status").firstOrNull()?.textContent} "
