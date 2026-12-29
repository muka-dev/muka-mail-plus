/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

data class Recipients(val valid: List<Address>, val invalid: List<String>)

fun parseRecipients(text: String): Recipients {
    val valid = mutableListOf<Address>()
    val invalid = mutableListOf<String>()
    SEPARATED.findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.forEach { entry ->
        val named = NAMED.matchEntire(entry)
        val email = named?.groupValues?.get(2)?.trim() ?: entry
        val label = named?.groupValues?.get(1)?.trim()?.removeSurrounding("\"")?.ifBlank { null } ?: email
        if (EMAIL.matches(email)) valid += Address(label, email) else invalid += entry
    }
    return Recipients(valid, invalid)
}

fun List<Address>.toRecipientText(): String = mapNotNull { address ->
    val email = address.email ?: return@mapNotNull null
    val label = address.label?.replace("\"", "")?.ifBlank { null }
    if (label == null || label == email) email else "\"$label\" <$email>"
}.joinToString(", ")

/** The unfinished last recipient, or null when there is nothing worth looking up. */
fun searchTerm(text: String): String? =
    text.substring(lastRecipientStart(text)).trim().takeIf { it.length >= MIN_TERM && '>' !in it }

fun completeRecipient(text: String, address: Address): String {
    val finished = text.take(lastRecipientStart(text)).trim().trimEnd(',', ';')
    val separator = if (finished.isEmpty()) "" else ", "
    return "$finished$separator${listOf(address).toRecipientText()}, "
}

private fun lastRecipientStart(text: String): Int {
    var quoted = false
    var start = 0
    text.forEachIndexed { index, char ->
        if (char == '"') quoted = !quoted else if (!quoted && char in ",;") start = index + 1
    }
    return start
}

internal fun isEmailAddress(text: String?) = text != null && EMAIL.matches(text)

private const val MIN_TERM = 2
private val SEPARATED = Regex("""(?:"[^"]*"|[^,;"]|")+?(?=[,;]|$)""")
private val NAMED = Regex("""(.*)<([^<>]*)>""")
private val EMAIL = Regex("""[^\s@<>"]+@[^\s@<>"]+""")
