/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val NEXTCLOUD_PATHS = setOf("index.php", "apps", "login", "settings")

fun parseServerUrl(input: String): HttpUrl? {
    val text = input.trim()
    val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
    if (!url.isHttps) return null
    val base = url.pathSegments.filter { it.isNotEmpty() }.takeWhile { it !in NEXTCLOUD_PATHS }
    return url.newBuilder()
        .encodedPath("/")
        .query(null)
        .fragment(null)
        .apply { base.forEach(::addPathSegment) }
        .addPathSegment("")
        .build()
}
