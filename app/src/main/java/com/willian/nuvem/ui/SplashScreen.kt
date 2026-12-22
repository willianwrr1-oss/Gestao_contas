package com.willian.nuvem.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private class Flying(val x: Float, val y: Float, val delay: Float, val color: Color)

private val files = listOf(
    Flying(-75f, -60f, 0.00f, Color(0xFFFF7A9C)),
    Flying(75f, -50f, 0.08f, Color(0xFF4FD1C0)),
    Flying(-70f, 60f, 0.16f, Color(0xFFFFC04D)),
    Flying(70f, 65f, 0.24f, Color(0xFF8FB0FF))
)

/** Abertura: arquivos voando para a nuvem. Toque na tela para pular. */
@Composable
fun SplashScreen(onDone: () -> Unit) {
    DarkSystemBars()
    val done by rememberUpdatedState(onDone)
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(1f, tween(1800, easing = LinearEasing))
        delay(350)
        done()
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF101634))
            .clickable(remember { MutableInteractionSource() }, indication = null) { done() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(Modifier.size(220.dp)) {
            val u = size.width / 150f
            val time = t.value
            // nuvem (dá um pequeno "pulo" quando os arquivos chegam)
            val pop = ((time - 0.6f) / 0.3f).coerceIn(0f, 1f)
            val s = 1f + 0.15f * sin(pop * PI.toFloat())
            scale(s, pivot = Offset(75f * u, 75f * u)) {
                drawCircle(Color.White, 24f * u, Offset(50f * u, 81f * u))
                drawCircle(Color.White, 31f * u, Offset(78f * u, 64f * u))
                drawCircle(Color.White, 26f * u, Offset(103f * u, 79f * u))
                drawRect(Color.White, Offset(50f * u, 80f * u), Size(53f * u, 25f * u))
            }
            for (f in files) {
                val p = ((time - f.delay) / 0.62f).coerceIn(0f, 1f)
                if (p <= 0f || p >= 1f) continue
                val e = FastOutSlowInEasing.transform(p)
                val alpha = if (p < 0.3f) p / 0.3f else 1f - (p - 0.3f) / 0.7f
                drawRoundRect(
                    f.color.copy(alpha = alpha.coerceIn(0f, 1f)),
                    topLeft = Offset((66f + f.x * (1f - e)) * u, (68f + f.y * (1f - e)) * u),
                    size = Size(18f * u, 24f * u),
                    cornerRadius = CornerRadius(3f * u)
                )
            }
        }
        Text(
            "Next Drive",
            color = Color.White,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.alpha(((t.value - 0.55f) / 0.35f).coerceIn(0f, 1f))
        )
    }
}
