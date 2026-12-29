/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

private val STYLE_SHEET = Regex("""<style\b.*?</style\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val BLOCK_END = Regex("""</(p|div|h[1-6]|table|blockquote|ul|ol)\s*>""", RegexOption.IGNORE_CASE)
private val LINE_BREAK = Regex("""<br\b[^>]*>|</(li|tr)\s*>""", RegexOption.IGNORE_CASE)
private val LIST_ITEM = Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE)
private val TAG = Regex("""<[^>]*>""")
private val WHITE_SPACE = Regex("""[ \t\r\n]+""")
private val AROUND_LINE_BREAK = Regex(""" *\n *""")
private val MANY_LINE_BREAKS = Regex("""\n{3,}""")
private val ENTITY = Regex("""&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]+);""")
private val NAMED_ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")

internal fun String.escapeHtml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

internal fun String.withoutStyleSheets() = replace(STYLE_SHEET, "")

internal fun String.stripTags() = replace(TAG, "").unescapeHtml()

internal fun String.htmlToText() = withoutStyleSheets()
    .replace(WHITE_SPACE, " ")
    .replace(LIST_ITEM, "- ")
    .replace(LINE_BREAK, "\n")
    .replace(BLOCK_END, "\n\n")
    .stripTags()
    .replace(AROUND_LINE_BREAK, "\n")
    .replace(MANY_LINE_BREAKS, "\n\n")
    .trim()

private fun String.unescapeHtml() = replace(ENTITY) { match ->
    val name = match.groupValues[1]
    val code = when {
        name.startsWith("#x") -> name.drop(2).toInt(radix = 16)
        name.startsWith("#") -> name.drop(1).toInt()
        else -> return@replace NAMED_ENTITIES[name] ?: match.value
    }
    if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
}
