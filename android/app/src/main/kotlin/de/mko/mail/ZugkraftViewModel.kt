/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mko.mail.core.HttpException
import de.mko.mail.core.InboxItem
import de.mko.mail.core.InquiryDraft
import de.mko.mail.core.KnownSender
import de.mko.mail.core.MailRepository
import de.mko.mail.core.ZugkraftAccess
import de.mko.mail.core.ZugkraftApi
import de.mko.mail.core.parseServerUrl
import de.mko.mail.core.toInquiryDraft
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class SenderInfo(
    val messageId: Int,
    val draft: InquiryDraft,
    val known: List<KnownSender>,
    val sending: Boolean = false,
    val failed: Boolean = false,
)

data class ZugkraftState(
    val access: ZugkraftAccess? = null,
    val connecting: Boolean = false,
    @StringRes val error: Int? = null,
    val sender: SenderInfo? = null,
)

class ZugkraftViewModel(application: Application) : AndroidViewModel(application) {
    private val api = ZugkraftApi(OkHttpClient())
    private val store = ZugkraftStore(application)
    private var connectJob: Job? = null
    private var senderJob: Job? = null

    private val mutableState = MutableStateFlow(ZugkraftState(access = store.load()))
    val state = mutableState.asStateFlow()

    fun connect(address: String, email: String, password: String, totp: String) {
        val server = parseServerUrl(address)
            ?: return mutableState.update { it.copy(error = R.string.error_address) }
        connectJob?.cancel()
        mutableState.update { it.copy(connecting = true, error = null) }
        connectJob = viewModelScope.launch {
            try {
                val access = api.connect(server, email, password, totp)
                store.save(access)
                mutableState.value = ZugkraftState(access = access)
            } catch (e: IOException) {
                val rejected = e is HttpException && e.code == MailRepository.UNAUTHORIZED
                val error = if (rejected) R.string.zugkraft_error_login else R.string.zugkraft_error_server
                mutableState.update { it.copy(connecting = false, error = error) }
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        val access = state.value.access ?: return
        forget(error = null)
        viewModelScope.launch {
            try {
                api.disconnect(access)
            } catch (_: IOException) {
                // The device has already forgotten the token; it stays revocable on the Zugkraft server.
            }
        }
    }

    fun lookUp(item: InboxItem) {
        senderJob?.cancel()
        mutableState.update { it.copy(sender = null) }
        val access = state.value.access ?: return
        val draft = item.message.toInquiryDraft() ?: return
        if (draft.contact.equals(item.account.email, ignoreCase = true)) return
        senderJob = viewModelScope.launch {
            try {
                val known = api.sender(access, draft.contact)
                mutableState.update { it.copy(sender = SenderInfo(item.message.id, draft, known)) }
            } catch (e: IOException) {
                // Reading mail must not depend on Zugkraft, so the hint is just missing.
                forgetIfRevoked(e)
            }
        }
    }

    fun takeOver(tenant: String, draft: InquiryDraft) {
        val access = state.value.access ?: return
        val sender = state.value.sender ?: return
        if (sender.sending) return
        updateSender(sender.messageId) { it.copy(sending = true, failed = false) }
        viewModelScope.launch {
            try {
                api.takeOver(access, tenant, draft)
            } catch (e: IOException) {
                updateSender(sender.messageId) { it.copy(sending = false, failed = true) }
                return@launch forgetIfRevoked(e)
            }
            val name = access.tenants.first { it.slug == tenant }.name
            val taken = KnownSender(tenant, name, KnownSender.INQUIRY, draft.name ?: draft.contact, "/t/$tenant/inquiries")
            updateSender(sender.messageId) { it.copy(sending = false, known = listOf(taken)) }
        }
    }

    private fun updateSender(messageId: Int, change: (SenderInfo) -> SenderInfo) = mutableState.update { current ->
        val sender = current.sender
        if (sender?.messageId == messageId) current.copy(sender = change(sender)) else current
    }

    private fun forgetIfRevoked(e: IOException) {
        if (e is HttpException && e.code == MailRepository.UNAUTHORIZED) forget(R.string.zugkraft_error_revoked)
    }

    private fun forget(@StringRes error: Int?) {
        senderJob?.cancel()
        store.clear()
        mutableState.value = ZugkraftState(error = error)
    }
}
