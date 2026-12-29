/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.mko.mail.core.HttpException
import de.mko.mail.core.MailApi
import de.mko.mail.core.MailRepository
import de.mko.mail.core.NewMailCheck
import de.mko.mail.core.decodeMarks
import de.mko.mail.core.encodeMarks
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

class NewMailWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val notifier = NewMailNotifier(applicationContext)
        val marks = marks(applicationContext)
        if (!notifier.enabled) {
            // Starting over later avoids a flood of old mail once notifications are switched on again.
            marks.edit().clear().apply()
            return Result.success()
        }
        val credentials = CredentialStore(applicationContext).load() ?: return Result.success()
        val http = OkHttpClient.Builder().readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
        val result = try {
            NewMailCheck(MailApi(http, credentials)).run(decodeMarks(marks.getString(MARKS, null).orEmpty()))
        } catch (e: IOException) {
            // Repeating a revoked password would trigger the brute force protection of the server.
            if (e is HttpException && e.code == MailRepository.UNAUTHORIZED) stop(applicationContext)
            return Result.success()
        }
        marks.edit().putString(MARKS, encodeMarks(result.marks)).apply()
        if (!isAppVisible()) notifier.show(result.newMail)
        return Result.success()
    }

    private fun isAppVisible(): Boolean {
        val process = RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return process.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    companion object {
        private const val NAME = "new-mail"
        private const val MARKS = "marks"
        private const val INTERVAL_MINUTES = 15L
        private const val READ_TIMEOUT_SECONDS = 60L

        fun start(context: Context, now: Boolean = false) {
            val request = PeriodicWorkRequestBuilder<NewMailWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            val policy = if (now) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, policy, request)
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
            marks(context).edit().clear().apply()
            NewMailNotifier(context).clear()
        }

        private fun marks(context: Context) = context.getSharedPreferences("new-mail", Context.MODE_PRIVATE)
    }
}
