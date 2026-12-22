package com.willian.nuvem.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.FileKind
import com.willian.nuvem.data.FileTypes

/** Faixa de miniaturas das fotos e vídeos da pasta. */
@Composable
fun MediaStrip(account: Account, files: List<CloudFile>, currentId: String, onSelect: (CloudFile) -> Unit) {
    val current = files.indexOfFirst { it.id == currentId }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().background(Color.Black),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        itemsIndexed(files, key = { _, f -> f.id }) { i, f ->
            val selected = i == current
            Box(
                Modifier.size(58.dp)
                    .border(2.dp, if (selected) Color(0xFF5B7CFF) else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { if (!selected) onSelect(f) }
                    .padding(3.dp)
                    .alpha(if (selected) 1f else 0.55f),
                contentAlignment = Alignment.Center
            ) {
                Thumb(account, f, 22.dp, 200, Modifier.fillMaxSize())
                if (FileTypes.kind(f) == FileKind.VIDEO) Icon(Icons.Filled.PlayArrow, "Vídeo", tint = Color.White)
            }
        }
    }
}

/** Deslizar para os lados enquanto a foto ainda está carregando. */
fun Modifier.swipeNav(onPrev: (() -> Unit)?, onNext: (() -> Unit)?): Modifier = composed {
    val prev by rememberUpdatedState(onPrev)
    val next by rememberUpdatedState(onNext)
    pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (total < -60.dp.toPx()) next?.invoke() else if (total > 60.dp.toPx()) prev?.invoke()
            }
        ) { _, d -> total += d }
    }
}
