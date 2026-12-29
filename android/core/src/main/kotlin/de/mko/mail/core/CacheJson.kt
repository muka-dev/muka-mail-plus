/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail.core

fun AccountFolders.toCacheJson(): String = json.encodeToString(this)

fun Message.toCacheJson(): String = json.encodeToString(this)

fun MessageBody.toCacheJson(): String = json.encodeToString(this)

fun foldersFromCacheJson(text: String): AccountFolders = decode(text)

fun messageFromCacheJson(text: String): Message = decode(text)

fun bodyFromCacheJson(text: String): MessageBody = decode(text)
