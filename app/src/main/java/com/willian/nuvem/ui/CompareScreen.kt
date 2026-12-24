package com.willian.nuvem.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/**
 * Antes e depois: as duas imagens ficam no mesmo zoom e na mesma posição.
 * Com `onStrength`, o depois é misturado sobre o antes na intensidade escolhida (mesmo tamanho).
 */
@Composable
fun CompareScreen(
    before: Bitmap,
    after: Bitmap,
    busy: Boolean,
    folderLabel: String?,
    onSaveFolder: () -> Unit,
    onSavePhone: () -> Unit,
    onDiscard: () -> Unit,
    strength: Float = 1f,
    onStrength: ((Float) -> Unit)? = null
) {
    var original by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val small = remember(before) { before.asImageBitmap() }
    val large = remember(after) { after.asImageBitmap() }
    BackHandler { onDiscard() }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Text(
            "${if (original) "ANTES" else "DEPOIS"}  ·  use dois dedos para ampliar",
            color = Color.White, modifier = Modifier.padding(16.dp)
        )
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(Unit) {
                detectTransformGestures { _, drag, factor, _ ->
                    zoom = (zoom * factor).coerceIn(1f, 8f)
                    val maxX = size.width * (zoom - 1f) / 2f
                    val maxY = size.height * (zoom - 1f) / 2f
                    val moved = pan + drag
                    pan = Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
                }
            },
            contentAlignment = Alignment.Center
        ) {
            val placed = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
            }
            if (original || onStrength != null) {
                Image(small, null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium, modifier = placed)
            }
            if (!original) {
                Image(
                    large, null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium,
                    modifier = placed, alpha = if (onStrength != null) strength else 1f
                )
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onStrength != null) {
                Text("Intensidade: ${(strength * 100).toInt()}%", color = Color.White)
                Slider(value = strength, onValueChange = onStrength, enabled = !busy)
            }
            OutlinedButton(onClick = { original = !original }, modifier = Modifier.fillMaxWidth()) {
                Text(if (original) "Ver depois" else "Ver antes")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (folderLabel != null) Button(onClick = onSaveFolder, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(folderLabel)
                }
                Button(onClick = onSavePhone, enabled = !busy, modifier = Modifier.weight(1f)) { Text("No celular") }
            }
            TextButton(onClick = onDiscard, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(if (busy) "Salvando…" else "Descartar")
            }
        }
    }
}
