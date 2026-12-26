package com.willian.nuvem.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.fmtTime
import com.willian.nuvem.player.VlcEngine
import kotlinx.coroutines.delay
import org.videolan.libvlc.util.VLCVideoLayout

/** Tela de vídeo dos formatos antigos, com o motor do VLC. */
@Composable
fun VlcPlayerUi(
    account: Account,
    file: CloudFile,
    mediaId: String,
    startMs: Long,
    immersive: Boolean,
    inPip: Boolean,
    onBack: () -> Unit,
    onPrev: (() -> Unit)?,
    onNext: (() -> Unit)?
) {
    val ctx = LocalContext.current
    val prev by rememberUpdatedState(onPrev)
    val next by rememberUpdatedState(onNext)
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var time by remember { mutableLongStateOf(startMs) }
    var length by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }       // aumenta para recomeçar do início
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var fit by remember { mutableIntStateOf(0) }
    var ended by remember { mutableStateOf(false) }

    fun setPlaying(on: Boolean) { playing = on }
    fun setBuffering(on: Boolean) { buffering = on }

    val engine = remember(round) {
        try {
            VlcEngine(ctx, account, file, if (round == 0) startMs else 0L, object : VlcEngine.Listener {
                override fun onPlaying(playing: Boolean) = setPlaying(playing)
                override fun onBuffering(buffering: Boolean) = setBuffering(buffering)
                override fun onTime(ms: Long) { time = ms }
                override fun onLength(ms: Long) { length = ms }
                override fun onEnd() { ended = true; buffering = false; controls = true; Nuvem.positions.clear(mediaId) }
                override fun onError() {
                    buffering = false
                    error = "Não foi possível reproduzir este vídeo. O arquivo pode estar danificado ou a conexão caiu."
                }
            })
        } catch (e: Throwable) {
            error = "Não foi possível abrir o vídeo: ${e.message ?: e.javaClass.simpleName}"
            null
        }
    }

    fun savePosition() {
        if (!ended && time > 0) Nuvem.positions.put(mediaId, time, length)
    }

    DisposableEffect(engine) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Ligação ou outro app tocando: pausa.
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
            )
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) engine?.pauseIf(playing) }
            .build()
        am.requestAudioFocus(focus)
        onDispose {
            savePosition()
            engine?.release()
            am.abandonAudioFocusRequest(focus)
        }
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, engine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { savePosition(); engine?.pauseIf(playing) }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(engine, playing) {
        while (playing) {
            delay(3000)
            savePosition()
        }
    }
    LaunchedEffect(controls, playing, touch) {
        if (controls && playing) {
            delay(3500)
            controls = false
        }
    }

    fun toggle() {
        touch++
        when {
            ended -> { ended = false; time = 0; buffering = true; round++ }
            playing -> engine?.pause()
            else -> engine?.play()
        }
    }

    fun seekBy(delta: Long) {
        touch++
        if (length <= 0 || ended) return
        val to = (time + delta).coerceIn(0L, (length - 1000).coerceAtLeast(0L))
        time = to
        engine?.seekTo(to)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val e = engine
        if (e != null) androidx.compose.runtime.key(e) {
            AndroidView(
                factory = { c ->
                    VLCVideoLayout(c).apply {
                        keepScreenOn = true
                        e.attach(this)
                        e.setFit(fit)
                        e.play()
                        if (speed != 1f) e.setSpeed(speed)
                    }
                },
                update = { it.keepScreenOn = playing || buffering },
                modifier = Modifier.fillMaxSize()
            )
        }
        // Camada de toques por cima do vídeo.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { controls = !controls; touch++ }) }
                .pointerInput(Unit) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total < -60.dp.toPx()) next?.invoke() else if (total > 60.dp.toPx()) prev?.invoke() }
                    ) { change, d -> total += d; change.consume() }
                }
        )

        if (buffering && error == null && !inPip) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        error?.let {
            Text(it, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(24.dp))
        }

        if (controls && !inPip && immersive) Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color(0x99000000)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Color.White) }
            Text(file.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            FavoriteStar(account, file, Color.White)
        }

        if (controls && !inPip && error == null) {
            if (!buffering) Row(
                Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                IconButton(onClick = { seekBy(-10_000) }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Replay10, "Voltar 10 segundos", Modifier.size(36.dp), tint = Color.White)
                }
                IconButton(onClick = { toggle() }, modifier = Modifier.size(72.dp).clip(CircleShape).background(Color(0x66000000))) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (playing) "Pausar" else "Reproduzir", Modifier.size(48.dp), tint = Color.White
                    )
                }
                IconButton(onClick = { seekBy(10_000) }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Forward10, "Avançar 10 segundos", Modifier.size(36.dp), tint = Color.White)
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(fmtTime(drag?.let { (it * length).toLong() } ?: time), color = Color.White)
                    Slider(
                        value = drag ?: if (length > 0) (time.toFloat() / length).coerceIn(0f, 1f) else 0f,
                        enabled = length > 0 && !ended,
                        onValueChange = { drag = it; touch++ },
                        onValueChangeFinished = {
                            drag?.let { val to = (it * length).toLong(); time = to; engine?.seekTo(to) }
                            drag = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Text(if (length > 0) fmtTime(length) else "--:--", color = Color.White)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("${speed}x".replace(".0x", "x").replace('.', ','), dark = true) {
                        val steps = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        speed = steps[(steps.indexOf(speed) + 1) % steps.size]
                        engine?.setSpeed(speed)
                        touch++
                    }
                    Pill(listOf("Ajustar", "Preencher", "Esticar")[fit], dark = true) {
                        fit = (fit + 1) % 3
                        engine?.setFit(fit)
                        touch++
                    }
                    if (e != null) {
                        TrackPill("Áudio", { e.audioTracks() }, { e.currentAudio() }) { e.setAudio(it); touch++ }
                        TrackPill("Legenda", { e.subtitles() }, { e.currentSubtitle() }) { e.setSubtitle(it); touch++ }
                    }
                }
            }
        }
    }
}

private fun VlcEngine.pauseIf(playing: Boolean) { if (playing) pause() }

/** Menu de faixas; a lista é lida ao abrir, porque o VLC só a conhece depois que o vídeo começa. */
@Composable
private fun TrackPill(label: String, tracks: () -> List<VlcEngine.Track>, current: () -> Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf<List<VlcEngine.Track>?>(null) }
    Box {
        Pill(label, dark = true) { open = tracks() }
        DropdownMenu(expanded = open != null, onDismissRequest = { open = null }) {
            val list = open.orEmpty()
            if (list.isEmpty()) DropdownMenuItem(text = { Text("Nenhuma opção") }, onClick = { open = null })
            val selected = current()
            list.forEach { t ->
                DropdownMenuItem(
                    text = { Text((if (t.id == selected) "✓ " else "") + if (t.id == -1) "Desligado" else t.name) },
                    onClick = { onPick(t.id); open = null }
                )
            }
        }
    }
}
