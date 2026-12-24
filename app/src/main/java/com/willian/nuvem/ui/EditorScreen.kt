package com.willian.nuvem.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Details
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vignette
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.ColorModel
import com.willian.nuvem.data.FaceModel
import com.willian.nuvem.data.FaceStore
import androidx.compose.material.icons.filled.Face
import com.willian.nuvem.data.ModelStore
import com.willian.nuvem.data.SrStore
import com.willian.nuvem.data.UpscaleModel
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.ensureActive
import com.willian.nuvem.data.FileTypes
import com.willian.nuvem.data.Geometry
import com.willian.nuvem.data.PhotoEngine
import com.willian.nuvem.data.PhotoIO
import com.willian.nuvem.data.PhotoQualityDetector
import com.willian.nuvem.data.Provider
import com.willian.nuvem.data.ViewerCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val Cyan = Color(0xFF46E0FF)
private val Purple = Color(0xFFA855F7)
private val Pink = Color(0xFFFF4FA3)
private val Neon = Brush.linearGradient(listOf(Cyan, Purple, Pink))
private val Ink = Color(0xFF0B0B10)
private val Chip = Color(0xFF17171F)
private val Muted = Color(0xFF8C8C9E)

private data class Edit(
    val geo: Geometry = Geometry(),
    val tune: PhotoEngine.Tune = PhotoEngine.Tune(),
    val filter: PhotoEngine.Filter = PhotoEngine.Filter.NONE,
    val filterAmount: Int = 100,
    val enhance: Int = 0,
    val restore: Int = 0,
    val color: Int = 0
)

private enum class Adj(val label: String, val icon: ImageVector, val min: Int) {
    BRI("Brilho", Icons.Filled.WbSunny, -100),
    CON("Contraste", Icons.Filled.Contrast, -100),
    SAT("Saturação", Icons.Filled.InvertColors, -100),
    TEM("Temperatura", Icons.Filled.Thermostat, -100),
    SHA("Sombras", Icons.Filled.Tonality, -100),
    CLA("Luzes", Icons.Filled.Highlight, -100),
    NIT("Nitidez", Icons.Filled.Details, 0),
    VIG("Vinheta", Icons.Filled.Vignette, 0);

    fun get(t: PhotoEngine.Tune) = when (this) {
        BRI -> t.bri; CON -> t.con; SAT -> t.sat; TEM -> t.tem
        SHA -> t.sha; CLA -> t.cla; NIT -> t.nit; VIG -> t.vig
    }

    fun set(t: PhotoEngine.Tune, v: Int) = when (this) {
        BRI -> t.copy(bri = v); CON -> t.copy(con = v); SAT -> t.copy(sat = v); TEM -> t.copy(tem = v)
        SHA -> t.copy(sha = v); CLA -> t.copy(cla = v); NIT -> t.copy(nit = v); VIG -> t.copy(vig = v)
    }
}

/** @param colors versão colorida pela IA da foto inteira (sem cortes), de qualquer tamanho. */
private fun render(src: Bitmap, e: Edit, fix: PhotoEngine.Fix?, colors: Bitmap? = null): Bitmap {
    val b = PhotoIO.transform(src, e.geo)
    val px = PhotoIO.pixels(b)
    PhotoEngine.restore(px, b.width, b.height, e.restore / 100f)
    if (e.color > 0 && colors != null) {
        val full = Bitmap.createScaledBitmap(colors, src.width, src.height, true)
        PhotoEngine.tint(px, PhotoIO.pixels(PhotoIO.transform(full, e.geo)), e.color / 100f)
    }
    // Depois de restaurar, a correção do Melhorar precisa ser medida de novo.
    val f = if (e.restore > 0 && e.enhance > 0) PhotoEngine.analyze(px) else fix
    PhotoEngine.apply(px, b.width, b.height, e.tune, e.filter, e.filterAmount / 100f, f, e.enhance / 100f)
    b.setPixels(px, 0, b.width, 0, 0, b.width, b.height)
    return b
}

/** Roda a IA uma vez por foto e devolve a prévia colorida. */
private fun colorize(preview: Bitmap): Bitmap {
    val w = preview.width
    val h = preview.height
    val px = PhotoIO.pixels(preview)
    PhotoEngine.restore(px, w, h, 1f)
    val gray = PhotoEngine.shrink(IntArray(px.size) { PhotoEngine.lum(px[it]) }, w, h)
    val ab = ColorModel.predict(ModelStore.file.absolutePath, gray)
    return Bitmap.createBitmap(PhotoEngine.paint(px, w, h, ab), w, h, Bitmap.Config.ARGB_8888)
}

/** Resultado de uma IA aguardando o usuário comparar e salvar. `faces` = true tem controle de intensidade. */
private class Upscaled(val before: Bitmap, val after: Bitmap, val faces: Boolean = false)

/** Mistura o depois sobre o antes na intensidade escolhida. */
private fun blend(before: Bitmap, after: Bitmap, strength: Float): Bitmap {
    if (strength >= 0.995f) return after
    val out = before.copy(Bitmap.Config.ARGB_8888, true)
    val paint = android.graphics.Paint().apply { alpha = (strength * 255).roundToInt() }
    android.graphics.Canvas(out).drawBitmap(after, 0f, 0f, paint)
    return out
}

private class Loaded(val file: File, val preview: Bitmap, val thumb: Bitmap, val fix: PhotoEngine.Fix)

/** Editor de fotos. Nunca altera o original: salva sempre uma cópia. */
@Composable
fun EditorScreen(
    account: Account,
    file: CloudFile,
    folderId: String?,
    canSaveInFolder: Boolean,
    onClose: () -> Unit,
    onSaved: () -> Unit,
    onMessage: (String) -> Unit
) {
    DarkSystemBars()
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Loaded?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf(Edit()) }
    var history by remember { mutableStateOf(listOf(Edit())) }
    var pos by remember { mutableIntStateOf(0) }
    var tool by remember { mutableIntStateOf(1) }
    var adj by remember { mutableStateOf(Adj.BRI) }
    var comparing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Bitmap?>(null) }
    var askSave by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var colors by remember { mutableStateOf<Bitmap?>(null) }
    var coloring by remember { mutableStateOf(false) }
    var askModel by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf<Int?>(null) }
    var askUpscale by remember { mutableStateOf(false) }
    var askSrModel by remember { mutableStateOf(false) }
    var upscaling by remember { mutableStateOf<Int?>(null) }
    var result by remember { mutableStateOf<Upscaled?>(null) }
    var askFaces by remember { mutableStateOf(false) }
    var askFaceModel by remember { mutableStateOf(false) }
    // Texto do andamento da restauração de rostos; null = parada.
    var facing by remember { mutableStateOf<String?>(null) }
    var strength by remember { mutableFloatStateOf(0.8f) }
    // Zoom da prévia (só visual, não muda a foto salva).
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(edit.geo.turns, edit.geo.ratio) { zoom = 1f; shift = Offset.Zero }
    // Qual controle a régua da aba Filtros está ajustando: 0 = filtro, 1 = restaurar, 2 = colorir.
    var focus by remember { mutableIntStateOf(0) }

    fun commit() {
        if (history[pos] == edit) return
        history = history.take(pos + 1) + edit
        pos = history.lastIndex
    }
    fun change(e: Edit) { edit = e; commit() }
    fun close() { if (upscaling != null || facing != null) { onClose(); return }; if (saving) return; if (edit != Edit()) askDiscard = true else onClose() }
    BackHandler { close() }

    // A alta resolução demora: não deixa a tela apagar no meio.
    val view = LocalView.current
    DisposableEffect(upscaling != null || facing != null) {
        view.keepScreenOn = upscaling != null || facing != null
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(file.id) {
        try {
            val f = ViewerCache.fetch(Nuvem.provider(account), file)
            data = withContext(Dispatchers.Default) {
                val preview = PhotoIO.load(f, 1280)
                val k = 160f / maxOf(preview.width, preview.height)
                val thumb = Bitmap.createScaledBitmap(
                    preview, (preview.width * k).roundToInt().coerceAtLeast(1),
                    (preview.height * k).roundToInt().coerceAtLeast(1), true
                )
                Loaded(f, preview, thumb, PhotoEngine.analyze(PhotoIO.pixels(preview)))
            }
        } catch (e: Exception) {
            failed = e.message ?: "Não foi possível abrir a foto."
        } catch (e: OutOfMemoryError) {
            failed = "Foto grande demais para editar."
        }
    }

    // Redesenha a prévia; enquanto uma está sendo calculada, só a posição mais recente fica na fila.
    LaunchedEffect(data) {
        val d = data ?: return@LaunchedEffect
        snapshotFlow { if (comparing) Edit(geo = edit.geo) else edit }.conflate().collect { e ->
            shown = withContext(Dispatchers.Default) { render(d.preview, e, d.fix, colors) }
        }
    }

    fun addColor() {
        val d = data ?: return
        if (colors != null) {
            focus = 2
            change(edit.copy(color = 100, filter = PhotoEngine.Filter.NONE))
            return
        }
        coloring = true
        scope.launch {
            try {
                colors = withContext(Dispatchers.Default) { colorize(d.preview) }
                focus = 2
                change(edit.copy(color = 100, filter = PhotoEngine.Filter.NONE))
            } catch (e: Exception) {
                onMessage("Não foi possível colorir: ${e.message}")
            } catch (e: OutOfMemoryError) {
                onMessage("Falta memória para colorir. Feche outros apps e tente de novo.")
            }
            coloring = false
        }
    }

    fun tapColor() {
        if (coloring || downloading != null) return
        when {
            edit.color > 0 && focus == 2 -> change(edit.copy(color = 0))
            edit.color > 0 -> focus = 2
            ModelStore.ready -> addColor()
            else -> askModel = true
        }
    }

    fun downloadModel() {
        askModel = false
        downloading = 0
        scope.launch {
            try {
                ModelStore.download { p -> downloading = ((p ?: 0f) * 100).toInt() }
                downloading = null
                addColor()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                downloading = null
                onMessage("Falha ao baixar o modelo: ${e.message}")
            }
        }
    }

    fun save(toFolder: Boolean) {
        val d = data ?: return
        askSave = false
        saving = true
        scope.launch {
            try {
                val name = PhotoIO.editedName(file.name)
                val out = withContext(Dispatchers.Default) {
                    val full = render(PhotoIO.load(d.file, PhotoIO.MAX_SIDE), edit, d.fix, colors)
                    PhotoIO.encode(full, d.file, file.name)
                }
                try {
                    withContext(Dispatchers.IO) {
                        if (toFolder) out.inputStream().use {
                            Nuvem.provider(account).upload(folderId, name, out.length(), FileTypes.mime(name), it) { }
                        } else PhotoIO.saveToPhone(out, name)
                    }
                } finally {
                    out.delete()
                }
                onMessage(if (toFolder) "Cópia salva na mesma pasta: $name" else "Cópia salva em Download/Nuvem: $name")
                onSaved()
            } catch (e: Exception) {
                onMessage("Falha ao salvar: ${e.message}")
            } catch (e: OutOfMemoryError) {
                onMessage("Falta memória para salvar esta foto. Feche outros apps e tente de novo.")
            }
            saving = false
        }
    }

    fun tapUpscale() {
        if (saving || coloring || downloading != null || upscaling != null || facing != null) return
        if (SrStore.ready) askUpscale = true else askSrModel = true
    }

    fun downloadSrModel() {
        askSrModel = false
        upscaling = 0
        scope.launch {
            try {
                SrStore.download { }
                askUpscale = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Falha ao baixar o modelo: ${e.message}")
            }
            upscaling = null
        }
    }

    fun upscale() {
        val d = data ?: return
        askUpscale = false
        saving = true
        upscaling = 0
        scope.launch {
            try {
                result = withContext(Dispatchers.Default) {
                    val source = PhotoIO.load(d.file, UpscaleModel.CLEAN_INPUT_SIDE)
                    // O pontilhado é procurado na foto original, antes das edições.
                    val kind = PhotoQualityDetector.analyze(PhotoIO.pixels(source), source.width, source.height)
                    val side = if (kind == PhotoQualityDetector.Profile.PRINTED_OR_DITHERED)
                        UpscaleModel.PRINT_INPUT_SIDE else UpscaleModel.CLEAN_INPUT_SIDE
                    val base = render(source, edit, d.fix, colors)
                    val big = UpscaleModel.upscale(SrStore.file.absolutePath, base, side) { p ->
                        ensureActive()
                        upscaling = (p * 100).toInt()
                    }
                    Upscaled(base, big)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Falha na alta resolução: ${e.message}")
            } catch (e: OutOfMemoryError) {
                onMessage("Falta memória para a alta resolução. Feche outros apps e tente de novo.")
            }
            upscaling = null
            saving = false
        }
    }

    fun tapFaces() {
        if (saving || coloring || downloading != null || upscaling != null || facing != null) return
        if (FaceStore.ready) askFaces = true else askFaceModel = true
    }

    fun downloadFaceModel() {
        askFaceModel = false
        facing = "Baixando modelo de rostos…"
        scope.launch {
            try {
                FaceStore.download { p -> facing = "Baixando modelo de rostos… ${((p ?: 0f) * 100).toInt()}%" }
                askFaces = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Falha ao baixar o modelo: ${e.message}")
            }
            facing = null
        }
    }

    fun restoreFaces() {
        val d = data ?: return
        askFaces = false
        saving = true
        facing = "Procurando rostos…"
        scope.launch {
            try {
                val found = withContext(Dispatchers.Default) {
                    val base = render(PhotoIO.load(d.file, PhotoIO.MAX_SIDE), edit, d.fix, colors)
                    val px = PhotoIO.pixels(base)
                    val n = FaceModel.restore(px, base.width, base.height) { i, total ->
                        ensureActive()
                        facing = "Restaurando rosto $i de $total…  (X cancela)"
                    }
                    if (n == 0) null else Upscaled(
                        base, Bitmap.createBitmap(px, base.width, base.height, Bitmap.Config.ARGB_8888), faces = true
                    )
                }
                if (found == null) onMessage("Nenhum rosto encontrado nesta foto.")
                else { strength = 0.8f; result = found }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Falha ao restaurar os rostos: ${e.message}")
            } catch (e: OutOfMemoryError) {
                onMessage("Falta memória para restaurar os rostos. Feche outros apps e tente de novo.")
            }
            facing = null
            saving = false
        }
    }

    fun saveUpscaled(toFolder: Boolean) {
        val d = data ?: return
        val done = result ?: return
        val amount = strength
        saving = true
        scope.launch {
            try {
                val name = PhotoIO.editedName(file.name).replace("-editada.", if (done.faces) "-rostos." else "-alta.")
                val out = withContext(Dispatchers.Default) {
                    val big = if (done.faces) blend(done.before, done.after, amount) else done.after
                    PhotoIO.encode(big, d.file, file.name)
                }
                try {
                    withContext(Dispatchers.IO) {
                        if (toFolder) out.inputStream().use {
                            Nuvem.provider(account).upload(folderId, name, out.length(), FileTypes.mime(name), it) { }
                        } else PhotoIO.saveToPhone(out, name)
                    }
                } finally {
                    out.delete()
                }
                onMessage(if (toFolder) "Cópia salva na mesma pasta: $name" else "Cópia salva em Download/Nuvem: $name")
                result = null
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMessage("Falha ao salvar: ${e.message}")
            } catch (e: OutOfMemoryError) {
                onMessage("Falta memória para salvar esta foto. Feche outros apps e tente de novo.")
            }
            saving = false
        }
    }

    // A comparação ocupa a tela inteira no lugar do editor, para os toques não passarem para trás.
    result?.let { r ->
        CompareScreen(
            before = r.before, after = r.after, busy = saving,
            folderLabel = if (!canSaveInFolder) null
                else if (account.provider == Provider.LOCAL) "Na mesma pasta" else "Na nuvem",
            onSaveFolder = { saveUpscaled(true) },
            onSavePhone = { saveUpscaled(false) },
            onDiscard = { if (!saving) result = null },
            strength = strength,
            onStrength = if (r.faces) { v -> strength = v } else null
        )
        return
    }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        // ---- barra de cima ----
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Round(Icons.Filled.Close, "Fechar") { close() }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                Round(Icons.AutoMirrored.Filled.Undo, "Desfazer", pos > 0) { pos--; edit = history[pos] }
                Round(Icons.AutoMirrored.Filled.Redo, "Refazer", pos < history.lastIndex) { pos++; edit = history[pos] }
            }
            Text(
                "Salvar", color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(Neon)
                    .clickable(enabled = data != null && !saving) { askSave = true }
                    .padding(horizontal = 22.dp, vertical = 11.dp)
            )
        }

        // ---- foto ----
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val bmp = shown
            val d = data
            val dragCrop = tool == 0
            val current by rememberUpdatedState(edit)
            if (bmp != null) {
                val shownNow by rememberUpdatedState(bmp)
                // A caixa de fora recebe os toques sem ampliar; só a imagem de dentro recebe o zoom.
                Box(
                    Modifier.fillMaxSize().padding(10.dp).clipToBounds().pointerInput(dragCrop) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var twoFingers = false
                            var cropped = false
                            var moved = Offset.Zero
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.none { it.pressed }) break
                                val fingers = event.changes.count { it.pressed }
                                if (fingers >= 2) twoFingers = true
                                val pan = event.calculatePan()
                                moved += pan
                                // Pequenos tremores de um toque não movem nada.
                                if (!twoFingers && moved.getDistance() < viewConfiguration.touchSlop) continue
                                if (fingers >= 2 || (zoom > 1f && !dragCrop)) {
                                    val old = zoom
                                    if (fingers >= 2) zoom = (zoom * event.calculateZoom()).coerceIn(1f, 6f)
                                    // Mantém sob os dedos o mesmo ponto da foto.
                                    val centroid = event.changes.filter { it.pressed }
                                        .map { it.position }.reduce { x, y -> x + y } / fingers.toFloat()
                                    val fromCenter = centroid - Offset(size.width / 2f, size.height / 2f)
                                    val next = shift + pan + (fromCenter - pan - shift) * (1f - zoom / old)
                                    val fit = minOf(size.width / shownNow.width.toFloat(), size.height / shownNow.height.toFloat())
                                    val maxX = ((shownNow.width * fit * zoom - size.width) / 2f).coerceAtLeast(0f)
                                    val maxY = ((shownNow.height * fit * zoom - size.height) / 2f).coerceAtLeast(0f)
                                    shift = Offset(next.x.coerceIn(-maxX, maxX), next.y.coerceIn(-maxY, maxY))
                                } else if (dragCrop && !twoFingers) {
                                    val g = current.geo
                                    edit = current.copy(geo = g.copy(
                                        panX = (g.panX + pan.x / size.width * 3f / zoom).coerceIn(-1f, 1f),
                                        panY = (g.panY + pan.y / size.height * 3f / zoom).coerceIn(-1f, 1f)
                                    ))
                                    cropped = true
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            if (cropped) commit()
                        }
                    }
                ) {
                    Image(
                        bmp.asImageBitmap(), null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y
                        }
                    )
                }
            }
            if (failed != null) Text(failed!!, color = Color.White, modifier = Modifier.padding(24.dp))
            else if (d == null || saving || coloring) CircularProgressIndicator(color = Cyan)
            facing?.let {
                Text(
                    it, color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                        .clip(CircleShape).background(Color(0xDD12121A)).padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            upscaling?.let {
                Text(
                    "Alta resolução… $it%  (X cancela)", color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                        .clip(CircleShape).background(Color(0xDD12121A)).padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            downloading?.let {
                Text(
                    "Baixando modelo de cores… $it%", color = Color.White,
                    modifier = Modifier.clip(CircleShape).background(Color(0xDD12121A)).padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
            if (d != null) {
                if (tool == 1 && bmp != null) Histogram(bmp, Modifier.align(Alignment.TopStart).padding(10.dp))
                FloatPill(
                    "Melhorar", Icons.Filled.AutoAwesome, edit.enhance > 0,
                    Modifier.align(Alignment.BottomStart).padding(10.dp)
                        .clickable { change(edit.copy(enhance = if (edit.enhance > 0) 0 else 100)); tool = 3 }
                )
                FloatPill(
                    "Antes", Icons.Filled.Compare, comparing,
                    Modifier.align(Alignment.BottomEnd).padding(10.dp).pointerInput(Unit) {
                        detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false })
                    }
                )
            }
        }

        // ---- controles ----
        Column(
            Modifier.fillMaxWidth().height(190.dp).background(Ink).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val d = data ?: return@Column
            when (tool) {
                0 -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for ((label, r) in listOf("Original" to 0f, "1:1" to 1f, "4:5" to 0.8f, "16:9" to 16f / 9f, "3:4" to 0.75f)) {
                            Tag(label, edit.geo.ratio == r) { change(edit.copy(geo = edit.geo.copy(ratio = r, panX = 0f, panY = 0f))) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        Pill("Girar 90°", Icons.AutoMirrored.Filled.RotateLeft, false, true) {
                            change(edit.copy(geo = edit.geo.copy(turns = (edit.geo.turns + 3) % 4, panX = 0f, panY = 0f)))
                        }
                        Pill("Espelhar", Icons.Filled.Flip, edit.geo.flip, true) {
                            change(edit.copy(geo = edit.geo.copy(flip = !edit.geo.flip)))
                        }
                    }
                    Ruler(edit.geo.angle, -15, 15, "°", { edit = edit.copy(geo = edit.geo.copy(angle = it)) }, ::commit)
                }
                1 -> {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (a in Adj.entries) Dial(a, a.get(edit.tune), adj == a) { adj = a }
                    }
                    Ruler(adj.get(edit.tune), adj.min, 100, "", { edit = edit.copy(tune = adj.set(edit.tune, it)) }, ::commit)
                }
                2 -> {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AiCard("Restaurar", Icons.Filled.AutoFixHigh, edit.restore > 0) {
                            if (edit.restore > 0 && focus == 1) change(edit.copy(restore = 0))
                            else {
                                focus = 1
                                if (edit.restore == 0) change(edit.copy(restore = 100))
                            }
                        }
                        AiCard("Colorir IA", Icons.Filled.Palette, edit.color > 0) { tapColor() }
                        AiCard("Alta resol.", Icons.Filled.HighQuality, upscaling != null) { tapUpscale() }
                        AiCard("Rostos", Icons.Filled.Face, facing != null) { tapFaces() }
                        for (f in PhotoEngine.Filter.entries) {
                            val t = remember(d, f) { render(d.thumb, Edit(filter = f), null).asImageBitmap() }
                            Column(
                                Modifier.width(74.dp).clickable { focus = 0; change(edit.copy(filter = f, filterAmount = 100)) },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val shape = RoundedCornerShape(14.dp)
                                Image(
                                    t, f.label, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(74.dp).clip(shape)
                                        .then(if (edit.filter == f) Modifier.border(2.dp, Neon, shape) else Modifier)
                                )
                                Text(f.label, color = if (edit.filter == f) Cyan else Muted, fontSize = 11.sp)
                            }
                        }
                    }
                    when {
                        focus == 1 && edit.restore > 0 ->
                            Ruler(edit.restore, 0, 100, "%", { edit = edit.copy(restore = it) }, ::commit)
                        focus == 2 && edit.color > 0 ->
                            Ruler(edit.color, 0, 150, "%", { edit = edit.copy(color = it) }, ::commit)
                        edit.filter != PhotoEngine.Filter.NONE ->
                            Ruler(edit.filterAmount, 0, 100, "%", { edit = edit.copy(filterAmount = it) }, ::commit)
                    }
                }
                else -> {
                    Text("Melhorar: correção automática desta foto", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Equilibra cor e luz, reduz ruído e realça contornos. Não cria nem deforma nada.",
                        color = Muted, fontSize = 12.sp
                    )
                    Ruler(edit.enhance, 0, 100, "%", { edit = edit.copy(enhance = it) }, ::commit)
                }
            }
        }

        // ---- ferramentas ----
        Row(Modifier.fillMaxWidth().background(Ink).padding(horizontal = 8.dp, vertical = 8.dp)) {
            val tools = listOf(
                "Cortar" to Icons.Filled.Crop, "Ajustes" to Icons.Filled.Tune,
                "Filtros" to Icons.Filled.FilterVintage, "Melhorar" to Icons.Filled.AutoAwesome
            )
            tools.forEachIndexed { i, (label, icon) ->
                val on = tool == i
                Column(Modifier.weight(1f).clickable { tool = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, null, tint = if (on) Cyan else Muted)
                    Text(label, color = if (on) Cyan else Muted, fontSize = 11.sp)
                    Box(Modifier.padding(top = 3.dp).size(22.dp, 3.dp).clip(CircleShape).then(if (on) Modifier.background(Neon) else Modifier))
                }
            }
        }
    }

    if (askSave) {
        AlertDialog(
            onDismissRequest = { askSave = false },
            title = { Text("Salvar uma cópia") },
            text = { Text("A foto original não muda.") },
            confirmButton = {
                if (canSaveInFolder) TextButton(onClick = { save(true) }) {
                    Text(if (account.provider == Provider.LOCAL) "Na mesma pasta" else "Na mesma pasta da nuvem")
                }
            },
            dismissButton = { TextButton(onClick = { save(false) }) { Text("No celular (Download)") } }
        )
    }
    if (askModel) {
        AlertDialog(
            onDismissRequest = { askModel = false },
            title = { Text("Baixar o modelo de cores?") },
            text = { Text("É feito só uma vez (${ModelStore.SIZE_LABEL}); de preferência no Wi-Fi. A foto não sai do celular.") },
            confirmButton = { TextButton(onClick = { downloadModel() }) { Text("Baixar") } },
            dismissButton = { TextButton(onClick = { askModel = false }) { Text("Agora não") } }
        )
    }
    if (askSrModel) {
        AlertDialog(
            onDismissRequest = { askSrModel = false },
            title = { Text("Baixar o modelo de alta resolução?") },
            text = { Text("É feito só uma vez (${SrStore.SIZE_LABEL}). A foto não sai do celular.") },
            confirmButton = { TextButton(onClick = { downloadSrModel() }) { Text("Baixar") } },
            dismissButton = { TextButton(onClick = { askSrModel = false }) { Text("Agora não") } }
        )
    }
    if (askUpscale) {
        AlertDialog(
            onDismissRequest = { askUpscale = false },
            title = { Text("Alta resolução") },
            text = { Text("Pode levar alguns minutos. Depois você compara o antes e o depois e decide se salva. " +
                "O resultado tem até 4096 pontos no lado maior.") },
            confirmButton = { TextButton(onClick = { upscale() }) { Text("Gerar") } },
            dismissButton = { TextButton(onClick = { askUpscale = false }) { Text("Agora não") } }
        )
    }
    if (askFaceModel) {
        AlertDialog(
            onDismissRequest = { askFaceModel = false },
            title = { Text("Baixar o modelo de rostos?") },
            text = { Text("É feito só uma vez (${FaceStore.SIZE_LABEL}); use o Wi-Fi. A foto não sai do celular.") },
            confirmButton = { TextButton(onClick = { downloadFaceModel() }) { Text("Baixar") } },
            dismissButton = { TextButton(onClick = { askFaceModel = false }) { Text("Agora não") } }
        )
    }
    if (askFaces) {
        AlertDialog(
            onDismissRequest = { askFaces = false },
            title = { Text("Restaurar rostos") },
            text = { Text("A IA redesenha os detalhes dos rostos, e a fisionomia pode mudar um pouco. " +
                "Depois você compara, escolhe a intensidade e decide se salva.") },
            confirmButton = { TextButton(onClick = { restoreFaces() }) { Text("Restaurar") } },
            dismissButton = { TextButton(onClick = { askFaces = false }) { Text("Agora não") } }
        )
    }
    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text("Descartar as alterações?") },
            confirmButton = { TextButton(onClick = { askDiscard = false; onClose() }) { Text("Descartar") } },
            dismissButton = { TextButton(onClick = { askDiscard = false }) { Text("Continuar editando") } }
        )
    }
}

@Composable
private fun AiCard(label: String, icon: ImageVector, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(74.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier.size(74.dp).clip(shape).then(if (on) Modifier.background(Neon) else Modifier.background(Chip).border(1.dp, Neon, shape)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, Modifier.size(30.dp), tint = if (on) Color.White else Cyan) }
        Text(label, color = if (on) Cyan else Muted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun Round(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(Chip).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = if (enabled) Color.White else Color(0xFF4A4A58)) }
}

@Composable
private fun FloatPill(text: String, icon: ImageVector, on: Boolean, modifier: Modifier) {
    Row(
        modifier.clip(CircleShape).then(if (on) Modifier.background(Neon) else Modifier.background(Color(0xCC12121A)))
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = if (on) Color.White else Cyan)
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Tag(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (on) Color.White else Muted, fontSize = 13.sp,
        modifier = Modifier.clip(CircleShape).then(if (on) Modifier.background(Neon) else Modifier.background(Chip))
            .clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp)
    )
}

/** Botão redondo com um anel que mostra quanto o ajuste foi aplicado. */
@Composable
private fun Dial(a: Adj, value: Int, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(72.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val s = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                val inset = s.width / 2
                val arc = Size(size.width - s.width, size.height - s.width)
                if (selected) drawCircle(Color(0xFF262633))
                drawArc(Color(0xFF24242F), 0f, 360f, false, Offset(inset, inset), arc, style = s)
                drawArc(Neon, -90f, value / 100f * 360f, false, Offset(inset, inset), arc, style = s)
            }
            Icon(a.icon, null, Modifier.size(22.dp), tint = if (selected) Color.White else Muted)
        }
        Text(a.label, color = if (selected) Color.White else Muted, fontSize = 11.sp, maxLines = 1)
    }
}

/** Régua de precisão: arraste para os lados; toque duas vezes para zerar. */
@Composable
private fun Ruler(value: Int, min: Int, max: Int, suffix: String, onChange: (Int) -> Unit, onDone: () -> Unit) {
    val v by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${if (value > 0 && min < 0) "+" else ""}$value$suffix", color = Cyan, fontSize = 24.sp, fontWeight = FontWeight.Light)
        BoxWithConstraints(Modifier.fillMaxWidth().height(34.dp)) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(min, max) {
                        var exact = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { exact = v.toFloat() },
                            onDragEnd = { done() },
                            onDragCancel = { done() }
                        ) { c, dx ->
                            c.consume()
                            exact = (exact + dx / (size.width * 0.8f) * (max - min)).coerceIn(min.toFloat(), max.toFloat())
                            change(exact.roundToInt())
                        }
                    }
                    .pointerInput(min, max) {
                        detectTapGestures(onDoubleTap = { change(0); done() })
                    }
            ) {
                val gap = 8.dp.toPx()
                var x = 0f
                while (x <= size.width) {
                    drawLine(Color(0xFF55556A), Offset(x, size.height * 0.3f), Offset(x, size.height * 0.7f), 1.dp.toPx())
                    x += gap
                }
                val at = (value - min).toFloat() / (max - min) * (size.width - 8.dp.toPx()) + 4.dp.toPx()
                drawLine(Neon, Offset(at, 0f), Offset(at, size.height), 4.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun Histogram(b: Bitmap, modifier: Modifier) {
    val bins = remember(b) {
        val h = IntArray(48)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val c = b.getPixel(x, y)
                val l = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8
                h[l * 48 / 256]++
                x += 8
            }
            y += 8
        }
        h
    }
    Canvas(modifier.size(96.dp, 46.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xAA000000))) {
        val top = bins.maxOrNull()?.coerceAtLeast(1) ?: 1
        val w = size.width / bins.size
        bins.forEachIndexed { i, n ->
            val h = kotlin.math.sqrt(n.toFloat() / top) * size.height * 0.9f
            drawRect(Cyan, Offset(i * w, size.height - h), Size(w * 0.8f, h))
        }
    }
}
