package com.willian.nuvem.data

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.provider.MediaStore
import com.willian.nuvem.Nuvem
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Corte, giro, espelho e alinhamento. ratio 0 = proporção original; panX/panY movem o corte (-1..1). */
data class Geometry(
    val turns: Int = 0, val flip: Boolean = false, val angle: Int = 0,
    val ratio: Float = 0f, val panX: Float = 0f, val panY: Float = 0f
)

object PhotoIO {
    /** Maior lado da cópia salva (cerca de 12 MP), para caber na memória. */
    const val MAX_SIDE = 4096

    /** Lê a foto já na posição certa (ImageDecoder respeita a orientação do EXIF). */
    fun load(f: File, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val k = min(1f, maxSide.toFloat() / max(w, h))
            if (k < 1f) dec.setTargetSize((w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1))
        }

    fun transform(src: Bitmap, g: Geometry): Bitmap {
        val side = g.turns % 2 != 0
        val rw = if (side) src.height else src.width
        val rh = if (side) src.width else src.height
        var cw = rw.toFloat()
        var ch = rh.toFloat()
        if (g.ratio > 0f) {
            if (cw / ch > g.ratio) cw = ch * g.ratio else ch = cw / g.ratio
        }
        val out = Bitmap.createBitmap(max(1, cw.roundToInt()), max(1, ch.roundToInt()), Bitmap.Config.ARGB_8888)
        // Ao endireitar, amplia o necessário para não sobrar canto vazio.
        val rad = Math.toRadians(abs(g.angle).toDouble())
        val zoom = (cos(rad) + sin(rad) * max(rw.toDouble() / rh, rh.toDouble() / rw)).toFloat()
        val spareX = max(0f, rw - cw) / 2f
        val spareY = max(0f, rh - ch) / 2f
        val m = Matrix().apply {
            postTranslate(-src.width / 2f, -src.height / 2f)
            postRotate(g.turns * 90f)
            if (g.flip) postScale(-1f, 1f)
            postRotate(g.angle.toFloat())
            postScale(zoom, zoom)
            postTranslate(out.width / 2f + g.panX * spareX, out.height / 2f + g.panY * spareY)
        }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    fun pixels(b: Bitmap): IntArray = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** Grava o resultado em arquivo temporário (JPEG, ou PNG quando o original é PNG). */
    fun encode(b: Bitmap, original: File, originalName: String): File {
        val png = FileTypes.ext(originalName) == "png"
        val out = File(Nuvem.app.cacheDir, "editada_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}")
        val target = if (png || !b.hasAlpha()) b else Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
        }
        out.outputStream().use {
            if (!target.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it))
                throw IOException("Não foi possível gravar a imagem.")
        }
        if (!png) copyExif(original, out)
        return out
    }

    /** Mantém data, câmera e local da foto original na cópia. */
    private fun copyExif(from: File, to: File) {
        runCatching {
            val a = ExifInterface(from.absolutePath)
            val b = ExifInterface(to.absolutePath)
            listOf(
                ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF
            ).forEach { tag -> a.getAttribute(tag)?.let { b.setAttribute(tag, it) } }
            b.saveAttributes()
        }
    }

    fun editedName(name: String): String {
        val png = FileTypes.ext(name) == "png"
        return "${name.substringBeforeLast('.')}-editada.${if (png) "png" else "jpg"}"
    }

    /** Salva no celular, em Download/Nuvem. */
    fun saveToPhone(f: File, name: String) {
        val cr = Nuvem.app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, FileTypes.mime(name))
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Nuvem")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Não foi possível criar o arquivo em Downloads.")
        try {
            (cr.openOutputStream(uri) ?: throw IOException("Não foi possível gravar em Downloads."))
                .use { out -> f.inputStream().use { it.copyTo(out) } }
            cr.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            throw e
        }
    }
}
