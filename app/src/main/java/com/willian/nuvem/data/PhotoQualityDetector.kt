package com.willian.nuvem.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Detecta a retícula (pontilhado) de foto impressa e escaneada.
 * Olha 9 recortes no tamanho real, sem encolher (encolher apaga o pontilhado), e procura
 * no espectro (FFT) um padrão que se repete. Só conta se aparecer na maior parte da foto.
 */
object PhotoQualityDetector {
    enum class Profile { CLEAN, PRINTED_OR_DITHERED }

    private const val N = 256
    private const val PEAK = 40f
    private const val TILES_NEEDED = 5

    fun analyze(px: IntArray, w: Int, h: Int): Profile {
        if (w < N || h < N) return Profile.CLEAN
        val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
        var periodic = 0
        for (fy in 1..3) for (fx in 1..3) {
            val x0 = (w * fx / 4 - N / 2).coerceIn(0, w - N)
            val y0 = (h * fy / 4 - N / 2).coerceIn(0, h - N)
            if (peak(px, w, x0, y0, window) > PEAK) periodic++
        }
        return if (periodic >= TILES_NEEDED) Profile.PRINTED_OR_DITHERED else Profile.CLEAN
    }

    /** Maior pico do espectro em relação à mediana das frequências vizinhas (mesmo raio). */
    private fun peak(px: IntArray, w: Int, x0: Int, y0: Int, window: FloatArray): Float {
        val re = FloatArray(N * N)
        val im = FloatArray(N * N)
        var sum = 0f
        for (y in 0 until N) for (x in 0 until N) {
            val c = px[(y0 + y) * w + x0 + x]
            val l = (c shr 16 and 255) * .299f + (c shr 8 and 255) * .587f + (c and 255) * .114f
            re[y * N + x] = l
            sum += l
        }
        val mean = sum / (N * N)
        for (y in 0 until N) for (x in 0 until N)
            re[y * N + x] = (re[y * N + x] - mean) * window[x] * window[y]
        for (y in 0 until N) fft(re, im, y * N, 1)
        for (x in 0 until N) fft(re, im, x, N)

        val rings = Array(182) { ArrayList<Float>() }
        val outer = ArrayList<Pair<Int, Float>>()
        for (v in 0 until N) for (u in 0 until N) {
            val dx = if (u < N / 2) u else u - N
            val dy = if (v < N / 2) v else v - N
            val r = sqrt((dx * dx + dy * dy).toFloat()).toInt()
            val i = v * N + u
            val mag = sqrt(re[i] * re[i] + im[i] * im[i])
            rings[r].add(mag)
            // Ignora frequências baixas (formas da cena) e os eixos (bordas retas, blocos de JPEG).
            if (r in 31..126 && dx !in -3..3 && dy !in -3..3) outer.add(r to mag)
        }
        val median = FloatArray(rings.size) { r ->
            val a = rings[r]
            if (a.isEmpty()) 1f else { a.sort(); a[a.size / 2] }
        }
        var best = 0f
        for ((r, mag) in outer) {
            val ratio = mag / (median[r] + 1e-6f)
            if (ratio > best) best = ratio
        }
        return best
    }

    /** FFT radix-2 no próprio vetor; `start` e `step` escolhem a linha ou a coluna. */
    private fun fft(re: FloatArray, im: FloatArray, start: Int, step: Int) {
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) {
                val a = start + i * step
                val b = start + j * step
                re[a] = re[b].also { re[b] = re[a] }
                im[a] = im[b].also { im[b] = im[a] }
            }
        }
        var len = 2
        while (len <= N) {
            val ang = -2 * PI / len
            for (k in 0 until len / 2) {
                val wr = cos(ang * k).toFloat()
                val wi = sin(ang * k).toFloat()
                var i = k
                while (i < N) {
                    val a = start + i * step
                    val b = start + (i + len / 2) * step
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                    i += len
                }
            }
            len = len shl 1
        }
    }
}
