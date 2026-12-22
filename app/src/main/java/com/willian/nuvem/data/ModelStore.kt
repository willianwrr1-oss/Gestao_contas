package com.willian.nuvem.data

import com.willian.nuvem.Nuvem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Guarda o modelo de cores (DDColor tiny, Apache-2.0). É baixado uma única vez e conferido por SHA-256. */
object ModelStore {
    private const val URL =
        "https://huggingface.co/toolsmonk/ddcolor-tiny/resolve/main/ddcolor_tiny_512_int8.onnx"
    private const val SHA256 = "e983347272b8e218edc974a0af2bd66f53b73212abb800e103c64806e4c14a14"
    const val SIZE_LABEL = "cerca de 110 MB"

    val file: File get() = File(Nuvem.app.filesDir, "modelos/ddcolor-tiny-512.onnx")
    val ready: Boolean get() = file.exists()

    suspend fun download(onProgress: (Float?) -> Unit) = withContext(Dispatchers.IO) {
        // Apaga o modelo da 1.8.0, que não devolvia cor, para liberar espaço.
        File(file.parentFile, "ddcolor-tiny-256.onnx").delete()
        fetch(URL, SHA256, file, onProgress)
    }
}

/** Modelo de alta resolução (Real-ESRGAN general x4v3, BSD-3). São dois arquivos que ficam juntos. */
object SrStore {
    private const val BASE =
        "https://huggingface.co/TheGuy444/Real-ESRGAN-ONNX/resolve/4c80f3da1a8a85f0757a9e7f79e08d0307220eb5/onnx/"
    const val SIZE_LABEL = "cerca de 5 MB"

    private val dir: File get() = File(Nuvem.app.filesDir, "modelos/alta")
    val file: File get() = File(dir, "model.onnx")
    private val weights: File get() = File(dir, "model.data")
    val ready: Boolean get() = file.exists() && weights.exists()

    suspend fun download(onProgress: (Float?) -> Unit) = withContext(Dispatchers.IO) {
        fetch(BASE + "model.data", "512d0ec9940c2e9d85d27f2952f12a0b77b7841dc22df4ce9f3ea458bc98f37f", weights, onProgress)
        fetch(BASE + "model.onnx", "2d1810f8b75c6a899487decf933697241eafbe6327d7b723674ba6df73a08fda", file) { }
    }
}

private suspend fun fetch(url: String, sha256: String, file: File, onProgress: (Float?) -> Unit) {
    file.parentFile?.mkdirs()
    val tmp = File(file.path + ".part")
    try {
        OkHttpClient().newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("O servidor do modelo respondeu HTTP ${r.code}.")
            val body = r.body ?: throw IOException("O servidor não enviou o modelo.")
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            body.byteStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        onProgress(if (total > 0) done.toFloat() / total else null)
                    }
                }
            }
            val got = digest.digest().joinToString("") { "%02x".format(it) }
            if (got != sha256) throw IOException("O arquivo baixado não confere com o modelo esperado. Nada foi instalado.")
        }
        if (!tmp.renameTo(file)) throw IOException("Não foi possível guardar o modelo.")
    } finally {
        tmp.delete()
    }
}
