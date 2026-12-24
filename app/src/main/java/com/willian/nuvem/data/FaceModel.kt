package com.willian.nuvem.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Restaura os rostos com YuNet (detecção) e GFPGAN 1.4, rodando no próprio celular. */
object FaceModel {
    private fun tensor(env: OrtEnvironment, data: FloatArray, side: Int): OnnxTensor {
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data); buf.rewind()
        return OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, side.toLong(), side.toLong()))
    }

    private fun options() = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(4)
        // O modelo é grande: sem reservar memória adiantada, para caber no celular.
        setMemoryPatternOptimization(false)
        setCPUArenaAllocator(false)
    }

    private fun detect(env: OrtEnvironment, px: IntArray, w: Int, h: Int): List<FaceEngine.Face> =
        options().use { o ->
            env.createSession(FaceStore.detector.absolutePath, o).use { session ->
                tensor(env, FaceEngine.detectorInput(px, w, h), FaceEngine.DET).use { input ->
                    session.run(mapOf(session.inputNames.first() to input)).use { result ->
                        fun read(name: String): FloatArray {
                            val data = (result.get(name).get() as OnnxTensor).floatBuffer
                            return FloatArray(data.remaining()).also { data.get(it) }
                        }
                        fun all(prefix: String) = listOf(8, 16, 32).map { read("${prefix}_$it") }
                        FaceEngine.decode(all("cls"), all("obj"), all("bbox"), all("kps"), w, h)
                    }
                }
            }
        }

    /**
     * Restaura os rostos direto em `px` e devolve quantos encontrou.
     * `progress` recebe (rosto atual, total) e pode lançar exceção para cancelar.
     */
    fun restore(px: IntArray, w: Int, h: Int, progress: (Int, Int) -> Unit): Int {
        val env = OrtEnvironment.getEnvironment()
        val faces = detect(env, px, w, h)
        if (faces.isEmpty()) return 0
        progress(1, faces.size)
        // Os recortes saem da foto como ela era, mesmo que um rosto encoste no outro.
        val original = px.copyOf()
        options().use { o ->
            env.createSession(FaceStore.restorer.absolutePath, o).use { session ->
                val name = session.inputNames.first()
                faces.forEachIndexed { i, face ->
                    progress(i + 1, faces.size)
                    val t = FaceEngine.align(face.pts)
                    tensor(env, FaceEngine.crop(original, w, h, t), FaceEngine.FACE).use { input ->
                        session.run(mapOf(name to input)).use { result ->
                            val data = (result.get(0) as OnnxTensor).floatBuffer
                            val out = FloatArray(data.remaining()).also { data.get(it) }
                            FaceEngine.paste(px, w, h, t, out)
                        }
                    }
                }
            }
        }
        return faces.size
    }
}
