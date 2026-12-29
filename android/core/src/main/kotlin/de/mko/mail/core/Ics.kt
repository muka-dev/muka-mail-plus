/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

/** One unfolded line such as `ATTENDEE;PARTSTAT=ACCEPTED:mailto:a@example.org`. */
internal class IcsProperty(line: String) {
    private val valueStart = line.indexOutsideQuotes(':')
    private val head = (if (valueStart < 0) line else line.take(valueStart)).splitOutsideQuotes(';')
    val value = if (valueStart < 0) "" else line.substring(valueStart + 1).trim()
    val name = head.first().uppercase()
    val email get() = value.substringAfter("mailto:", value.substringAfter("MAILTO:", value))

    fun parameter(name: String): String? =
        head.drop(1).firstOrNull { it.substringBefore('=').equals(name, ignoreCase = true) }?.substringAfter('=')?.removeSurrounding("\"")
}

internal class IcsEvent(private val properties: List<IcsProperty>) {
    fun all(name: String) = properties.filter { it.name == name }

    fun first(name: String) = properties.firstOrNull { it.name == name }

    fun value(name: String) = first(name)?.value
}

internal class IcsCalendar private constructor(private val lines: List<String>) {
    val events: List<IcsEvent>
        get() {
            val events = mutableListOf<MutableList<IcsProperty>>()
            val open = mutableListOf<String>()
            lines.forEach { line ->
                val property = IcsProperty(line)
                when {
                    property.name == "BEGIN" -> {
                        open += property.value.uppercase()
                        if (open.last() == EVENT) events += mutableListOf<IcsProperty>()
                    }
                    property.name == "END" -> open.removeLastOrNull()
                    open.lastOrNull() == EVENT -> events.last() += property
                }
            }
            return events.map(::IcsEvent)
        }

    companion object {
        private const val EVENT = "VEVENT"
        private val FOLD = Regex("\r?\n[ \t]")

        fun parse(text: String) = IcsCalendar(text.replace(FOLD, "").lines().filter { it.isNotBlank() })
    }
}

private fun String.indexOutsideQuotes(wanted: Char): Int {
    var quoted = false
    forEachIndexed { index, char ->
        if (char == '"') quoted = !quoted else if (char == wanted && !quoted) return index
    }
    return -1
}

private fun String.splitOutsideQuotes(separator: Char): List<String> {
    val parts = mutableListOf<String>()
    var rest = this
    while (true) {
        val index = rest.indexOutsideQuotes(separator)
        if (index < 0) return parts + rest
        parts += rest.take(index)
        rest = rest.substring(index + 1)
    }
}
