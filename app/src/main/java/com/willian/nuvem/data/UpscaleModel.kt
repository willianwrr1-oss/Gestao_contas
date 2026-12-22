package com.willian.nuvem.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Alta resolução com Real-ESRGAN, rodando no próprio celular. */
object UpscaleModel {
    /** Maior lado que entra na IA; a saída é 4× isso (4096). */
    const val INPUT_SIDE = 1024

    /** Devolve a foto 4× maior. `progress` recebe de 0 a 1 e pode lançar exceção para cancelar. */
    fun upscale(modelPath: String, src: Bitmap, progress: (Float) -> Unit): Bitmap {
        var w = src.width
        var h = src.height
        var px = PhotoIO.pixels(src)
        val k = INPUT_SIDE.toFloat() / maxOf(w, h)
        if (k < 1f) {
            val nw = (w * k).toInt().coerceAtLeast(1)
            val nh = (h * k).toInt().coerceAtLeast(1)
            px = PhotoEngine.reduce(px, w, h, nw, nh)
            w = nw
            h = nh
        }
        val out = Bitmap.createBitmap(w * 4, h * 4, Bitmap.Config.ARGB_8888)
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
                }, emit = { x, y, pw, ph, part -> out.setPixels(part, 0, pw, x, y, pw, ph) }, progress = progress)
            }
        }
        return out
    }
}
