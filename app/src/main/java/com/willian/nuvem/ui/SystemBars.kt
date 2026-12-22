package com.willian.nuvem.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Ícones claros nas barras do sistema enquanto uma tela escura está aberta. */
@Composable
fun DarkSystemBars() {
    val view = LocalView.current
    val themeIsLight by rememberUpdatedState(MaterialTheme.colorScheme.background.luminance() > 0.5f)
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        val c = WindowCompat.getInsetsController(window, view)
        c.isAppearanceLightStatusBars = false
        c.isAppearanceLightNavigationBars = false
    }
    DisposableEffect(Unit) {
        onDispose {
            view.context.findActivity()?.window?.let {
                val c = WindowCompat.getInsetsController(it, view)
                c.isAppearanceLightStatusBars = themeIsLight
                c.isAppearanceLightNavigationBars = themeIsLight
            }
        }
    }
}
