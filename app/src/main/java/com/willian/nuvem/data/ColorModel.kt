package com.willian.nuvem.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot

/**
 * Colorização com o modelo DDColor (versão pequena). O modelo só estima a cor (canais a e b);
 * a luz e os detalhes continuam sendo os da foto, então nada se deforma.
 */
object ColorModel {
    const val SIDE = PhotoEngine.AB_SIDE

    /**
     * @param gray foto em tons de cinza reduzida a SIDE×SIDE (0..1). Devolve a e b, um depois do outro.
     * Se a IA quase não der cor (foto impressa, com retícula), tenta de novo com versões alisadas e junta.
     */
    fun predict(modelPath: String, gray: FloatArray): FloatArray {
        val n = SIDE * SIDE
        require(gray.size == n)
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(4)
            env.createSession(modelPath, options).use { session ->
                fun run(image: FloatArray): FloatArray {
                    val input = ByteBuffer.allocateDirect(3 * n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                    repeat(3) { input.put(image) }
                    input.rewind()
                    return OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())).use { tensor ->
                        session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                            val out = (result.get(0) as OnnxTensor).floatBuffer
                            FloatArray(2 * n).also { out.get(it) }
                        }
                    }
                }
                var ab = run(gray)
                if (chroma(ab) < 6.0) {
                    val sum = FloatArray(2 * n)
                    for (k in 0 until PhotoEngine.SMOOTH_COUNT) {
                        val one = run(PhotoEngine.smoothed(gray, k))
                        for (i in sum.indices) sum[i] += one[i] / PhotoEngine.SMOOTH_COUNT
                    }
                    ab = sum
                }
                // Se a cor vier praticamente nula, avisa em vez de fingir que coloriu.
                check(chroma(ab) >= 2.0) { "a IA não encontrou cores para esta foto." }
                return ab
            }
        }
    }

    private fun chroma(ab: FloatArray): Double {
        val n = ab.size / 2
        var total = 0.0
        for (i in 0 until n) total += hypot(ab[i], ab[n + i])
        return total / n
    }
}
