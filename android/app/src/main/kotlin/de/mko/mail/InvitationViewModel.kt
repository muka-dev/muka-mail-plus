/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.mko.mail.core.Invitation
import de.mko.mail.core.InvitationAnswers
import de.mko.mail.core.InvitationMethod
import de.mko.mail.core.Participation
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Without an [answer] the invitation cannot be answered, or that is not known yet. */
data class AnswerState(
    val messageId: Int? = null,
    val answer: Participation? = null,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
)

class InvitationViewModel(application: Application) : AndroidViewModel(application) {
    private val store = CredentialStore(application)
    private var job: Job? = null
    private val mutableState = MutableStateFlow(AnswerState())
    val state = mutableState.asStateFlow()

    fun lookUp(messageId: Int, invitation: Invitation) {
        if (state.value.messageId == messageId && state.value.error == null) return
        job?.cancel()
        mutableState.value = AnswerState(messageId)
        if (invitation.method != InvitationMethod.REQUEST || invitation.isOver(Instant.now(), ZoneId.systemDefault())) return
        work(R.string.error_calendar) { answers -> answers.current(invitation) }
    }

    fun answer(invitation: Invitation, participation: Participation) {
        if (state.value.busy) return
        work(R.string.error_answer) { answers ->
            answers.answer(invitation, participation)
            participation
        }
    }

    fun clear() {
        job?.cancel()
        mutableState.value = AnswerState()
    }

    private fun work(@StringRes failure: Int, block: suspend (InvitationAnswers) -> Participation?) {
        val credentials = store.load() ?: return
        mutableState.update { it.copy(busy = true, error = null) }
        job = viewModelScope.launch {
            try {
                val answer = block(InvitationAnswers(httpClient, credentials))
                mutableState.update { it.copy(answer = answer, busy = false) }
            } catch (_: IOException) {
                mutableState.update { it.copy(busy = false, error = failure) }
            }
        }
    }
}
