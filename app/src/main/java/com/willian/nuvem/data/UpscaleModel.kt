package com.willian.nuvem.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Alta resolução com Real-ESRGAN, rodando no próprio celular. */
object UpscaleModel {
    /** Foto nítida entra quase inteira; foto impressa é reduzida antes, o que disfarça o pontilhado. */
    const val CLEAN_INPUT_SIDE = 2048
    const val PRINT_INPUT_SIDE = 1024
    /** Maior lado da foto final. */
    const val OUTPUT_SIDE = 4096

    /** Amplia até 4×, limitado a OUTPUT_SIDE. `progress` recebe de 0 a 1 e pode lançar exceção para cancelar. */
    fun upscale(modelPath: String, src: Bitmap, inputSide: Int, progress: (Float) -> Unit): Bitmap {
        var w = src.width
        var h = src.height
        var px = PhotoIO.pixels(src)
        val k = inputSide.toFloat() / maxOf(w, h)
        if (k < 1f) {
            val nw = (w * k).toInt().coerceAtLeast(1)
            val nh = (h * k).toInt().coerceAtLeast(1)
            px = PhotoEngine.reduce(px, w, h, nw, nh)
            w = nw
            h = nh
        }
        // A IA sempre gera 4×; cada bloco já é desenhado no tamanho final, sem criar imagem gigante.
        val scale = minOf(4f, OUTPUT_SIDE.toFloat() / maxOf(w, h))
        fun at(v4: Int) = Math.round(v4 * scale / 4f)
        val out = Bitmap.createBitmap(at(w * 4), at(h * 4), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        val side = PhotoEngine.SR_TILE
        val shape = longArrayOf(1, 3, side.toLong(), side.toLong())
        val input = ByteBuffer.allocateDirect(3 * side * side * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(4)
            env.createSession(modelPath, options).use { session ->
                val name = session.inputNames.first()
                PhotoEngine.upscale(px, w, h, run = { tile ->
                    input.clear()
                    input.put(tile)
                    input.rewind()
                    OnnxTensor.createTensor(env, input, shape).use { tensor ->
                        session.run(mapOf(name to tensor)).use { result ->
                            val data = (result.get(0) as OnnxTensor).floatBuffer
                            FloatArray(data.remaining()).also { data.get(it) }
                        }
                    }
                }, emit = { x, y, pw, ph, part ->
                    val tile = Bitmap.createBitmap(part, pw, ph, Bitmap.Config.ARGB_8888)
                    canvas.drawBitmap(tile, null, Rect(at(x), at(y), at(x + pw), at(y + ph)), smooth)
                    tile.recycle()
                }, progress = progress)
            }
        }
        return out
    }
}
