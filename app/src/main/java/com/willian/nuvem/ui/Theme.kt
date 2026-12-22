package com.willian.nuvem.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import android.app.Activity
import androidx.core.view.WindowCompat

private val Light = lightColorScheme(
    primary = Color(0xFF3553D1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE3FF),
    onPrimaryContainer = Color(0xFF0B1B5C),
    secondaryContainer = Color(0xFFE2E7FB),
    onSecondaryContainer = Color(0xFF17235A),
    background = Color(0xFFF3F5FC),
    surface = Color(0xFFF3F5FC),
    surfaceVariant = Color(0xFFE3E7F5),
    onSurface = Color(0xFF121833),
    onSurfaceVariant = Color(0xFF4B5378),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFFFFFFF),
    outlineVariant = Color(0xFFDCE1F2),
    error = Color(0xFFBA1A1A)
)

/** Visual escuro do app (o mesmo da tela inicial). */
internal val PremiumDark = darkColorScheme(
    primary = Color(0xFF8AA4FF),
    onPrimary = Color(0xFF0B1024),
    secondaryContainer = Color(0xFF2A3566),
    onSecondaryContainer = Color(0xFFE0E6FF),
    background = Color(0xFF0B1024),
    onBackground = Color(0xFFEEF1FF),
    surface = Color(0xFF0B1024),
    onSurface = Color(0xFFEEF1FF),
    surfaceVariant = Color(0xFF232C55),
    onSurfaceVariant = Color(0xFFAAB4DE),
    surfaceContainerLow = Color(0xFF141B38),
    surfaceContainer = Color(0xFF141B38),
    surfaceContainerHigh = Color(0xFF1A2244),
    surfaceContainerHighest = Color(0xFF222B55),
    outlineVariant = Color(0xFF232C55),
    error = Color(0xFFFFB4AB)
)

/** mode: 1 = claro; qualquer outro valor = escuro (padrão). */
@Composable
fun NuvemTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = mode != 1
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val c = WindowCompat.getInsetsController(window, view)
        c.isAppearanceLightStatusBars = !dark
        c.isAppearanceLightNavigationBars = !dark
    }
    MaterialTheme(colorScheme = if (dark) PremiumDark else Light, content = content)
}
