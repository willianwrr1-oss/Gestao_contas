package com.willian.nuvem.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.TextureView
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.nuvem.data.PhotoIO
import com.willian.nuvem.Nuvem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

/** Ajustes de imagem do vídeo, aplicados só na exibição. lift e sharp 0..1; os demais -1..1. */
data class VideoLook(
    val lift: Float = 0f, val bright: Float = 0f, val contrast: Float = 0f,
    val sat: Float = 0f, val sharp: Float = 0f
) {
    val neutral get() = this == VideoLook()
}

/** A luz do vídeo usa um shader, disponível do Android 13 em diante. */
val videoLightSupported: Boolean get() = Build.VERSION.SDK_INT >= 33

private const val SHADER = """
uniform shader img;
uniform float lift;
uniform float bright;
uniform float contrast;
uniform float sat;
uniform float sharp;
half4 main(float2 p) {
    half4 c = img.eval(p);
    float3 x = float3(c.rgb);
    if (sharp > 0.0) {
        float3 n = (float3(img.eval(p + float2(1.5, 0.0)).rgb) + float3(img.eval(p - float2(1.5, 0.0)).rgb)
                  + float3(img.eval(p + float2(0.0, 1.5)).rgb) + float3(img.eval(p - float2(0.0, 1.5)).rgb)) * 0.25;
        x += (x - n) * sharp * 1.5;
    }
    x = clamp(x, 0.0, 1.0);
    x = pow(x, float3(1.0 / (1.0 + lift * 1.4)));
    x = (x - 0.5) * (1.0 + contrast * 0.6) + 0.5 + bright * 0.35;
    float gray = dot(x, float3(0.299, 0.587, 0.114));
    x = mix(float3(gray), x, 1.0 + sat);
    return half4(half3(clamp(x, 0.0, 1.0)) * c.a, c.a);
}
"""

@RequiresApi(33)
private fun effect(l: VideoLook): RenderEffect {
    val s = RuntimeShader(SHADER)
    s.setFloatUniform("lift", l.lift)
    s.setFloatUniform("bright", l.bright)
    s.setFloatUniform("contrast", l.contrast)
    s.setFloatUniform("sat", l.sat)
    s.setFloatUniform("sharp", l.sharp)
    return RenderEffect.createRuntimeShaderEffect(s, "img")
}

fun applyLook(video: View, look: VideoLook) {
    if (Build.VERSION.SDK_INT >= 33) {
        video.setRenderEffect(if (look.neutral) null else runCatching { effect(look) }.getOrNull())
    }
}

/** Gira em passos de 90° e espelha só a imagem, encaixando na tela. */
fun applyTurns(video: View, box: View, turns: Int, flip: Boolean) {
    val odd = turns % 2 != 0
    val k = if (odd && video.width > 0 && video.height > 0 && box.width > 0 && box.height > 0)
        min(box.width.toFloat() / video.height, box.height.toFloat() / video.width) else 1f
    video.pivotX = video.width / 2f
    video.pivotY = video.height / 2f
    video.rotation = turns * 90f
    video.scaleX = if (flip && !odd) -k else k
    video.scaleY = if (flip && odd) -k else k
}

/** Salva a cena atual em Download/Nuvem (com o giro escolhido; sem os ajustes de luz). */
suspend fun captureFrame(video: View, width: Int, height: Int, turns: Int, flip: Boolean, title: String, atMs: Long): String {
    val tv = video as? TextureView ?: throw IOException("Captura indisponível.")
    val w = if (width > 0) width else tv.width
    val h = if (height > 0) height else tv.height
    val frame = tv.getBitmap(w, h) ?: throw IOException("Ainda não há imagem para capturar.")
    val m = Matrix().apply {
        postRotate(turns * 90f)
        if (flip) postScale(-1f, 1f)
    }
    val out = Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, m, true)
    val name = "${title.substringBeforeLast('.')}-${atMs / 1000}s.jpg"
    // A imagem é lida na tela; a gravação vai para segundo plano para o vídeo não engasgar.
    withContext(Dispatchers.IO) {
        val tmp = File(Nuvem.app.cacheDir, "quadro.jpg")
        try {
            tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            PhotoIO.saveToPhone(tmp, name)
        } finally {
            tmp.delete()
        }
    }
    return name
}

private val presets = listOf(
    "Desligado" to VideoLook(),
    "Clarear leve" to VideoLook(lift = 0.3f),
    "Clarear médio" to VideoLook(lift = 0.6f, contrast = 0.08f, sat = 0.08f),
    "Clarear forte" to VideoLook(lift = 1f, contrast = 0.15f, sat = 0.12f)
)

@Composable
fun LightPanel(look: VideoLook, onChange: (VideoLook) -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp))
            .background(Color(0xE60B0B10)).heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(12.dp)
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, p) in presets) Pill(label, selected = look == p, dark = true) { onChange(p) }
            Pill("Fechar", dark = true, onClick = onClose)
        }
        Line("Sombras", look.lift, 0f) { onChange(look.copy(lift = it)) }
        Line("Brilho", look.bright, -1f) { onChange(look.copy(bright = it)) }
        Line("Contraste", look.contrast, -1f) { onChange(look.copy(contrast = it)) }
        Line("Saturação", look.sat, -1f) { onChange(look.copy(sat = it)) }
        Line("Nitidez", look.sharp, 0f) { onChange(look.copy(sharp = it)) }
    }
}

@Composable
private fun Line(label: String, value: Float, min: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(82.dp), color = Color.White, fontSize = 13.sp)
        Slider(value, onChange, Modifier.weight(1f), valueRange = min..1f)
        Text("${(value * 100).roundToInt()}", Modifier.width(40.dp).padding(start = 8.dp), color = Color.White, fontSize = 13.sp)
    }
}
