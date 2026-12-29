/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.Context
import de.mko.mail.core.ZugkraftAccess
import java.security.GeneralSecurityException

class ZugkraftStore(context: Context) {
    private val preferences = context.getSharedPreferences("zugkraft", Context.MODE_PRIVATE)
    private val cipher = KeystoreCipher("zugkraft-access")

    fun load(): ZugkraftAccess? {
        val encrypted = preferences.getString("access", null) ?: return null
        return try {
            ZugkraftAccess.fromJson(cipher.decrypt(encrypted))
        } catch (_: GeneralSecurityException) {
            clear()
            null
        }
    }

    fun save(access: ZugkraftAccess) = preferences.edit().putString("access", cipher.encrypt(access.toJson())).apply()

    fun clear() = preferences.edit().clear().apply()
}
