/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

private const val READ_TIMEOUT_SECONDS = 60L

/** The server talks to the mail server before it answers, which takes longer than the default timeout. */
internal val httpClient by lazy { OkHttpClient.Builder().readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS).build() }
