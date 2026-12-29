/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    private val viewModel: MailViewModel by viewModels()
    private val zugkraft: ZugkraftViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                val state by viewModel.state.collectAsState()
                val zugkraftState by zugkraft.state.collectAsState()
                var showZugkraft by rememberSaveable { mutableStateOf(false) }
                NewMailAlerts(state.signedIn)
                val reader = state.reader
                when {
                    !state.signedIn -> LoginScreen(
                        waiting = state.waitingForBrowser,
                        error = state.error,
                        onSignIn = { viewModel.signIn(it, ::openLink) },
                        onCancel = viewModel::cancelSignIn,
                    )
                    reader != null -> {
                        BackHandler(onBack = viewModel::closeReader)
                        LaunchedEffect(reader.item.message.id) { zugkraft.lookUp(reader.item) }
                        ReaderScreen(reader, onBack = viewModel::closeReader, onLink = ::openLink) {
                            val access = zugkraftState.access
                            val sender = zugkraftState.sender?.takeIf { it.messageId == reader.item.message.id }
                            if (access != null && sender != null) {
                                ZugkraftPanel(access, sender, onTakeOver = zugkraft::takeOver, onLink = ::openLink)
                            }
                        }
                    }
                    else -> InboxScreen(
                        state = state,
                        onSelect = viewModel::select,
                        onOpen = viewModel::open,
                        onRefresh = viewModel::refresh,
                        onLoadMore = viewModel::loadMore,
                        onSignOut = {
                            zugkraft.disconnect()
                            viewModel.signOut()
                        },
                        onZugkraft = { showZugkraft = true },
                    )
                }
                if (showZugkraft && state.signedIn) {
                    ZugkraftDialog(
                        state = zugkraftState,
                        onConnect = zugkraft::connect,
                        onDisconnect = zugkraft::disconnect,
                        onDismiss = { showZugkraft = false },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.refresh()
    }

    private fun openLink(url: String): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}
