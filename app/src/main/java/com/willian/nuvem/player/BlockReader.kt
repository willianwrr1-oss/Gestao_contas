package com.willian.nuvem.player

import java.io.IOException
import java.io.InputStream

/**
 * Lê trechos de um arquivo da nuvem em qualquer posição, guardando os últimos blocos na memória.
 * O player pula entre o índice (no fim do arquivo) e o vídeo; sem isto, cada pulo abriria uma conexão.
 */
class BlockReader(
    private val size: Long,
    private val block: Int = 256 * 1024,
    private val keep: Int = 48,
    private val open: (offset: Long) -> InputStream
) {
    private val cache = object : LinkedHashMap<Long, ByteArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ByteArray>) = this.size > keep
    }
    @Volatile private var stream: InputStream? = null
    @Volatile private var closed = false
    private var at = -1L   // próximo bloco que a conexão aberta vai entregar

    /** Preenche `out` a partir de `offset`; devolve quantos bytes leu (menos que o pedido só no fim do arquivo). */
    @Synchronized
    fun read(offset: Long, length: Int, out: ByteArray): Int {
        var done = 0
        while (done < length) {
            val pos = offset + done
            if (pos >= size) break
            val index = pos / block
            val data = cache[index] ?: load(index)
            val from = (pos - index * block).toInt()
            val n = minOf(length - done, data.size - from)
            if (n <= 0) break
            System.arraycopy(data, from, out, done, n)
            done += n
        }
        return done
    }

    private fun load(index: Long): ByteArray {
        var last: IOException? = null
        // A conexão pode cair no meio de um filme: tenta de novo do ponto em que parou.
        repeat(3) { attempt ->
            if (closed) throw IOException("fechado")
            try {
                // Pulo curto para a frente: ler o que falta sai mais barato que abrir outra conexão.
                if (stream == null || at < 0 || index < at || index - at > 4) {
                    drop()
                    stream = open(index * block)
                    at = index
                }
                while (true) {
                    val data = next()
                    val current = at++
                    cache[current] = data
                    if (current == index) return data
                }
            } catch (e: IOException) {
                last = e
                drop()
                if (!closed && attempt < 2) Thread.sleep(400L * (attempt + 1))
            }
        }
        throw last ?: IOException("falha ao ler")
    }

    private fun next(): ByteArray {
        val length = minOf(block.toLong(), size - at * block).toInt()
        val data = ByteArray(length)
        var n = 0
        val s = stream ?: throw IOException("fechado")
        while (n < length) {
            val r = s.read(data, n, length - n)
            if (r < 0) throw IOException("a conexão terminou antes do esperado")
            n += r
        }
        return data
    }

    private fun drop() {
        val s = stream
        stream = null
        at = -1
        runCatching { s?.close() }
    }

    /** Pode ser chamado de outra linha de execução, para soltar uma leitura parada na rede. */
    fun close() {
        closed = true
        runCatching { stream?.close() }
    }
}
