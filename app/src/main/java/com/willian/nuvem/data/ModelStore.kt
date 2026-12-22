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
        "https://huggingface.co/RonngZ/free-tool-models/resolve/main/image-colorizer/ddcolor-tiny-256-fp16.onnx"
    private const val SHA256 = "c50ff07e9c02285208bac88130dce46c3eb0961464f01e4597fe8f663761f8c7"
    const val SIZE_LABEL = "cerca de 110 MB"

    val file: File get() = File(Nuvem.app.filesDir, "modelos/ddcolor-tiny-256.onnx")
    val ready: Boolean get() = file.exists()

    suspend fun download(onProgress: (Float?) -> Unit) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".part")
        try {
            OkHttpClient().newCall(Request.Builder().url(URL).build()).execute().use { r ->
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
                if (got != SHA256) throw IOException("O arquivo baixado não confere com o modelo esperado. Nada foi instalado.")
            }
            if (!tmp.renameTo(file)) throw IOException("Não foi possível guardar o modelo.")
        } finally {
            tmp.delete()
        }
    }
}
