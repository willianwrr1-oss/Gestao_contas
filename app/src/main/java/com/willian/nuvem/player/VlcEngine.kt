package com.willian.nuvem.player

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import com.willian.nuvem.Nuvem
import com.willian.nuvem.data.Account
import com.willian.nuvem.data.CloudFile
import com.willian.nuvem.data.Provider
import kotlinx.coroutines.runBlocking
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.IOException
import kotlin.concurrent.thread

/** Motor do VLC para os formatos que o player do Android não lê (RMVB, WMV, FLV, MPG...). */
class VlcEngine(ctx: Context, account: Account, file: CloudFile, startMs: Long, private val listener: Listener) {
    interface Listener {
        fun onPlaying(playing: Boolean)
        fun onBuffering(buffering: Boolean)
        fun onTime(ms: Long)
        fun onLength(ms: Long)
        fun onEnd()
        fun onError()
    }

    class Track(val id: Int, val name: String)

    private var reader: BlockReader? = null
    private var pfd: ParcelFileDescriptor? = null
    private var io: HandlerThread? = null
    private val vlc = LibVLC(ctx.applicationContext, arrayListOf("--audio-time-stretch"))
    private val player = MediaPlayer(vlc)
    private var released = false

    init {
        try {
            val media = if (account.provider == Provider.LOCAL) Media(vlc, file.id)
                else Media(vlc, cloudFile(ctx, account, file).fileDescriptor)
            media.setHWDecoderEnabled(true, false)
            media.addOption(":file-caching=2000")
            if (startMs > 0) media.addOption(":start-time=${startMs / 1000}")
            player.setMedia(media)
            media.release()
            player.setEventListener { e ->
                when (e.type) {
                    MediaPlayer.Event.Playing -> { listener.onPlaying(true); listener.onBuffering(false) }
                    MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> listener.onPlaying(false)
                    MediaPlayer.Event.Buffering -> listener.onBuffering(e.buffering < 100f)
                    MediaPlayer.Event.TimeChanged -> listener.onTime(e.timeChanged)
                    MediaPlayer.Event.LengthChanged -> listener.onLength(e.lengthChanged)
                    MediaPlayer.Event.EndReached -> { listener.onPlaying(false); listener.onEnd() }
                    MediaPlayer.Event.EncounteredError -> { listener.onPlaying(false); listener.onError() }
                }
            }
        } catch (e: Throwable) {
            release()
            throw e
        }
    }

    /** Apresenta o arquivo da nuvem ao VLC como se fosse um arquivo comum do celular, lido aos poucos. */
    private fun cloudFile(ctx: Context, account: Account, file: CloudFile): ParcelFileDescriptor {
        if (file.size <= 0) throw IOException("A nuvem não informou o tamanho deste vídeo.")
        val provider = Nuvem.provider(account)
        val source = BlockReader(file.size) { offset -> runBlocking { provider.open(file, offset) } }
        reader = source
        val worker = HandlerThread("vlc-nuvem").also { it.start() }
        io = worker
        val callback = object : ProxyFileDescriptorCallback() {
            override fun onGetSize(): Long = file.size
            override fun onRead(offset: Long, size: Int, data: ByteArray): Int = try {
                source.read(offset, size, data)
            } catch (e: Exception) {
                throw ErrnoException("onRead", OsConstants.EIO)
            }
            override fun onRelease() { source.close() }
        }
        val storage = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, callback, Handler(worker.looper))
            .also { pfd = it }
    }

    fun attach(view: VLCVideoLayout) { if (!released) player.attachViews(view, null, true, true) }
    fun play() { if (!released) player.play() }
    fun pause() { if (!released) player.pause() }
    fun seekTo(ms: Long) { if (!released) player.setTime(ms) }
    fun setSpeed(rate: Float) { if (!released) player.setRate(rate) }

    /** 0 = ajustar, 1 = preencher cortando, 2 = esticar. */
    fun setFit(mode: Int) {
        if (!released) player.setVideoScale(
            when (mode) {
                1 -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                2 -> MediaPlayer.ScaleType.SURFACE_FILL
                else -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
            }
        )
    }

    fun audioTracks(): List<Track> =
        if (released) emptyList() else player.audioTracks.orEmpty().map { Track(it.id, it.name ?: "Faixa ${it.id}") }
    fun subtitles(): List<Track> =
        if (released) emptyList() else player.spuTracks.orEmpty().map { Track(it.id, it.name ?: "Legenda ${it.id}") }
    fun currentAudio(): Int = if (released) -1 else player.audioTrack
    fun currentSubtitle(): Int = if (released) -1 else player.spuTrack
    fun setAudio(id: Int) { if (!released) player.setAudioTrack(id) }
    fun setSubtitle(id: Int) { if (!released) player.setSpuTrack(id) }

    /** Parar o VLC pode esperar a rede; por isso a parte demorada sai da tela principal. */
    fun release() {
        if (released) return
        released = true
        player.setEventListener(null)
        runCatching { player.detachViews() }
        reader?.close()
        thread(name = "vlc-fim") {
            runCatching { player.stop() }
            runCatching { player.release() }
            runCatching { vlc.release() }
            runCatching { pfd?.close() }
            io?.quitSafely()
        }
    }
}
