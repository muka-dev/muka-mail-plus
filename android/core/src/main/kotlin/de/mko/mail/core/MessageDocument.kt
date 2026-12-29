/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

private const val POLICY = "default-src 'none'; style-src 'unsafe-inline'; img-src data:"

fun MessageBody.toDocument(): String {
    val whiteSpace = if (hasHtmlBody) "" else "white-space:pre-wrap;"
    return """
        <!DOCTYPE html><html><head>
        <meta http-equiv="Content-Security-Policy" content="$POLICY">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <style>body{margin:16px;font-family:sans-serif;overflow-wrap:anywhere;$whiteSpace} img{max-width:100%;height:auto}</style>
        </head><body>
    """.trimIndent() + html + "</body></html>"
}
