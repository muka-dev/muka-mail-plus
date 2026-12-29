/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class Attachment(
    val id: String,
    val fileName: String? = null,
    val mime: String = "application/octet-stream",
    val size: Long = 0,
    @SerialName("messageId") val uid: Int = 0,
) {
    val safeFileName: String
        get() {
            val name = fileName.orEmpty().substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.trim()
            if (name.trim('.').isEmpty()) return "attachment-$id"
            val extension = name.substringAfterLast('.', "").take(MAX_EXTENSION).let { if (it.isEmpty()) "" else ".$it" }
            return if (name.length <= MAX_NAME) name else name.take(MAX_NAME - extension.length) + extension
        }

    private companion object {
        const val MAX_NAME = 60
        const val MAX_EXTENSION = 10
    }
}

@Serializable
data class CalendarPart(
    val id: String,
    @SerialName("messageId") val uid: Int,
    val method: String = "",
    val contents: String = "",
)

@Serializable
data class DraftAttachment(
    val type: String,
    val id: String,
    val fileName: String? = null,
    val mailboxId: Int? = null,
    val uid: Int? = null,
    @Transient val hidden: Boolean = false,
) {
    val displayName get() = fileName?.substringAfterLast('/') ?: id
    val isCloudFile get() = type == CLOUD

    companion object {
        private const val CLOUD = "cloud"

        fun fromCloud(path: String) = DraftAttachment(CLOUD, path, path)
    }
}
