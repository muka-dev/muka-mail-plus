/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mko.mail.core.CloudFile
import de.mko.mail.core.CloudFiles
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CloudState(
    val folder: String = "/",
    val files: List<CloudFile> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

class CloudViewModel(application: Application) : AndroidViewModel(application) {
    private val store = CredentialStore(application)
    private var job: Job? = null
    private val mutableState = MutableStateFlow(CloudState())
    val state = mutableState.asStateFlow()

    fun open(folder: String) {
        val credentials = store.load() ?: return
        job?.cancel()
        mutableState.value = CloudState(folder, loading = true)
        job = viewModelScope.launch {
            mutableState.value = try {
                CloudState(folder, CloudFiles(httpClient, credentials).list(folder))
            } catch (_: IOException) {
                CloudState(folder, failed = true)
            }
        }
    }

    fun clear() {
        job?.cancel()
        mutableState.value = CloudState()
    }
}
