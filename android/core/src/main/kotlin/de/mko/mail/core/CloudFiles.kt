/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import okhttp3.OkHttpClient

data class CloudFile(val path: String, val isFolder: Boolean, val size: Long = 0) {
    val name get() = path.substringAfterLast('/')
}

/** Files and folders in Nextcloud. Paths start with a slash and are relative to the user's own files. */
class CloudFiles(http: OkHttpClient, credentials: Credentials) {
    private val dav = DavClient(http, credentials)
    private var userId: String? = null

    suspend fun list(folder: String): List<CloudFile> {
        val user = userId ?: dav.userId().also { userId = it }
        val home = dav.root().addPathSegment("files").addPathSegment(user).build()
        val url = home.newBuilder()
            .apply { folder.split('/').filter { it.isNotEmpty() }.forEach(::addPathSegment) }
            .addPathSegment("")
            .build()
        return dav.query("PROPFIND", url, depth = 1, PROPERTIES)
            .filter { it.url.names() != url.names() }
            .map { resource ->
                CloudFile(
                    path = "/" + resource.url.names().drop(home.names().size).joinToString("/"),
                    isFolder = resource.isCollection,
                    size = resource.property(DAV_NAMESPACE, "getcontentlength")?.textContent?.toLongOrNull() ?: 0,
                )
            }
            .sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() }))
    }

    private companion object {
        const val PROPERTIES = "<d:propfind ${DavClient.NAMESPACES}><d:prop><d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>"
    }
}

fun parentFolder(path: String): String = path.substringBeforeLast('/').ifEmpty { "/" }
