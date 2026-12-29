/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.Context
import de.mko.mail.core.Credentials
import java.security.GeneralSecurityException

class CredentialStore(context: Context) {
    private val preferences = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)
    private val cipher = KeystoreCipher("app-password")

    fun load(): Credentials? {
        val server = preferences.getString("server", null) ?: return null
        val loginName = preferences.getString("loginName", null) ?: return null
        val encrypted = preferences.getString("appPassword", null) ?: return null
        return try {
            Credentials(server, loginName, cipher.decrypt(encrypted))
        } catch (_: GeneralSecurityException) {
            clear()
            null
        }
    }

    fun save(credentials: Credentials) {
        preferences.edit()
            .putString("server", credentials.server)
            .putString("loginName", credentials.loginName)
            .putString("appPassword", cipher.encrypt(credentials.appPassword))
            .apply()
    }

    fun clear() = preferences.edit().clear().apply()
}
