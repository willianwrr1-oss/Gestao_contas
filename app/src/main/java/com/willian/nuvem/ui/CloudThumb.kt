package com.willian.nuvem.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.Path.Companion.toOkioPath
import okio.source
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Miniatura gerada baixando a própria imagem (para nuvens que não entregam miniatura, como a Mega).
 * O Coil reduz a imagem ao tamanho da célula na hora de decodificar.
 */
data class CloudThumb(val account: Account, val file: CloudFile)

private val gate = Semaphore(3)

class CloudThumbKeyer : Keyer<CloudThumb> {
    override fun key(data: CloudThumb, options: Options): String =
        "cloud:${data.account.id}:${data.file.id}:${data.file.size}:${data.file.modified}"
}

class CloudThumbFetcher(private val m: CloudThumb, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        val dir = File(options.context.cacheDir, "thumbs").apply { mkdirs() }
        val key = "${m.account.id}:${m.file.id}:${m.file.size}:${m.file.modified}"
        val name = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        val small = File(dir, "$name.webp")
        var source = DataSource.DISK
        if (!small.exists()) {
            gate.withPermit {
                if (!small.exists()) create(small)
            }
            source = DataSource.NETWORK
        }
        SourceResult(source = ImageSource(file = small.toOkioPath()), mimeType = "image/webp", dataSource = source)
    }

    /** Baixa a foto uma única vez e grava uma cópia pequena (lado maior de até 640 px). */
    private suspend fun create(out: File) {
        val buf = Buffer()
        Nuvem.provider(m.account).open(m.file, 0).use { buf.writeAll(it.source()) }
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(buf.readByteArray()))) { d, info, _ ->
            val big = maxOf(info.size.width, info.size.height)
            if (big > 640) {
                d.setTargetSize(
                    (info.size.width * 640 / big).coerceAtLeast(1),
                    (info.size.height * 640 / big).coerceAtLeast(1)
                )
            }
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val tmp = File(out.path + ".tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) }
        bitmap.recycle()
        tmp.renameTo(out)
    }

    class Factory : Fetcher.Factory<CloudThumb> {
        override fun create(data: CloudThumb, options: Options, imageLoader: ImageLoader): Fetcher =
            CloudThumbFetcher(data, options)
    }
}
