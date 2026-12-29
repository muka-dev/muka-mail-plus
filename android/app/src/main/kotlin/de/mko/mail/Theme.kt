/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> DARK_COLORS
        else -> LIGHT_COLORS
    }
    MaterialTheme(colorScheme = colors, typography = TYPOGRAPHY, content = content)
}

@Immutable
data class AccountTone(val container: Color, val content: Color)

@Composable
fun accountTone(accountId: Int): AccountTone {
    val tones = if (isSystemInDarkTheme()) DARK_TONES else LIGHT_TONES
    return tones[accountId.mod(tones.size)]
}

private val DISPLAY = FontFamily(Font(R.font.familjen_grotesk, FontWeight.Medium))

private val DEFAULTS = Typography()

private fun TextStyle.display() = copy(fontFamily = DISPLAY, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp)

private val TYPOGRAPHY = Typography(
    headlineLarge = DEFAULTS.headlineLarge.display(),
    headlineMedium = DEFAULTS.headlineMedium.display(),
    headlineSmall = DEFAULTS.headlineSmall.display(),
    titleLarge = DEFAULTS.titleLarge.display(),
)

private val LIGHT_TONES = listOf(
    AccountTone(Color(0xFFD9E2FF), Color(0xFF1F4AA8)),
    AccountTone(Color(0xFFFFDBCB), Color(0xFF8F3D10)),
    AccountTone(Color(0xFFC9EFD0), Color(0xFF1B6434)),
    AccountTone(Color(0xFFEEDBFF), Color(0xFF6D3BA3)),
    AccountTone(Color(0xFFFFE08A), Color(0xFF6A5100)),
    AccountTone(Color(0xFFB9EDF0), Color(0xFF00616A)),
)

private val DARK_TONES = listOf(
    AccountTone(Color(0xFF26407A), Color(0xFFB9CBFF)),
    AccountTone(Color(0xFF6B3214), Color(0xFFFFB693)),
    AccountTone(Color(0xFF1D4F2D), Color(0xFFA2D8AD)),
    AccountTone(Color(0xFF543577), Color(0xFFDDB8FF)),
    AccountTone(Color(0xFF544100), Color(0xFFEBC248)),
    AccountTone(Color(0xFF0A4F56), Color(0xFF86D4DA)),
)

private val LIGHT_COLORS = lightColorScheme(
    primary = Color(0xFF0B57D0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E2FF),
    onPrimaryContainer = Color(0xFF001946),
    secondary = Color(0xFF575E71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBE2F9),
    onSecondaryContainer = Color(0xFF141B2C),
    background = Color(0xFFFAF9FF),
    onBackground = Color(0xFF1A1B20),
    surface = Color(0xFFFAF9FF),
    onSurface = Color(0xFF1A1B20),
    onSurfaceVariant = Color(0xFF44474F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F3FA),
    surfaceContainer = Color(0xFFEEEDF4),
    surfaceContainerHigh = Color(0xFFE8E7EE),
    surfaceContainerHighest = Color(0xFFE2E2E9),
    outline = Color(0xFF757780),
    outlineVariant = Color(0xFFC5C6D0),
    inversePrimary = Color(0xFFB0C6FF),
)

private val DARK_COLORS = darkColorScheme(
    primary = Color(0xFFB0C6FF),
    onPrimary = Color(0xFF002D6E),
    primaryContainer = Color(0xFF00429B),
    onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = Color(0xFFBFC6DC),
    onSecondary = Color(0xFF293041),
    secondaryContainer = Color(0xFF3F4759),
    onSecondaryContainer = Color(0xFFDBE2F9),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE2E2E9),
    onSurfaceVariant = Color(0xFFC5C6D0),
    surfaceContainerLowest = Color(0xFF0D0E13),
    surfaceContainerLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF292A2F),
    surfaceContainerHighest = Color(0xFF33343A),
    outline = Color(0xFF8F9099),
    outlineVariant = Color(0xFF44474F),
    inversePrimary = Color(0xFF0B57D0),
)
