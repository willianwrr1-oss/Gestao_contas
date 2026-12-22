package com.willian.nuvem.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Colorização com o modelo DDColor (versão pequena). O modelo só estima a cor (canais a e b);
 * a luz e os detalhes continuam sendo os da foto, então nada se deforma.
 */
object ColorModel {
    const val SIDE = PhotoEngine.AB_SIDE

    /** @param gray foto em tons de cinza já reduzida a SIDE×SIDE (0..255). Devolve a e b, um depois do outro. */
    fun predict(modelPath: String, gray: IntArray): FloatArray {
        val n = SIDE * SIDE
        require(gray.size == n)
        val input = ByteBuffer.allocateDirect(3 * n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        repeat(3) { for (v in gray) input.put(v / 255f) }
        input.rewind()
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(4)
            env.createSession(modelPath, options).use { session ->
                OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { tensor ->
                    session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                        val out = (result.get(0) as OnnxTensor).floatBuffer
                        return FloatArray(2 * n).also { out.get(it) }
                    }
                }
            }
        }
    }
}
