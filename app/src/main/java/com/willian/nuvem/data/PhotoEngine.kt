package com.willian.nuvem.data

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Cálculos do editor de fotos sobre pixels ARGB. Não inventa nem move conteúdo:
 * só muda luz, cor e nitidez de cada ponto, comparando no máximo com os vizinhos.
 */
object PhotoEngine {

    /** Ajustes manuais, de -100..100 (nitidez e vinheta 0..100). */
    data class Tune(
        val bri: Int = 0, val con: Int = 0, val sat: Int = 0, val tem: Int = 0,
        val sha: Int = 0, val cla: Int = 0, val nit: Int = 0, val vig: Int = 0
    )

    enum class Filter(val label: String, val tune: Tune) {
        NONE("Original", Tune()),
        VIVID("Vivo", Tune(con = 12, sat = 35)),
        GOLD("Ouro", Tune(bri = 4, con = 14, tem = 28, vig = 25)),
        NOIR("Noir", Tune(bri = -6, con = 38, sat = -100, vig = 45)),
        WARM("Quente", Tune(sat = 8, tem = 35)),
        COLD("Frio", Tune(con = 6, tem = -35)),
        BW("P&B", Tune(con = 14, sat = -100)),
        CINEMA("Cinema", Tune(con = 24, sat = -14, tem = 14, sha = -20)),
        SOFT("Suave", Tune(bri = 8, con = -16, sat = -8, sha = 18))
    }

    /** Correção calculada a partir da própria foto (botão Melhorar). */
    data class Fix(val black: Float, val white: Float, val gamma: Float, val wbR: Float, val wbG: Float, val wbB: Float)

    fun analyze(px: IntArray): Fix {
        val hist = IntArray(256)
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var n = 0; var count = 0
        var i = 0
        val step = max(1, px.size / 200_000)
        while (i < px.size) {
            val c = px[i]
            val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            val l = (r * 77 + g * 150 + b * 29) shr 8
            hist[l]++; count++
            // Para o balanço de branco, ignora pontos muito escuros ou estourados.
            if (l in 30..225) { sr += r; sg += g; sb += b; n++ }
            i += step
        }
        fun percentile(p: Double): Int {
            var acc = 0
            val target = count * p
            for (v in 0..255) { acc += hist[v]; if (acc >= target) return v }
            return 255
        }
        val black = min(percentile(0.005), 30)
        val white = max(percentile(0.995), 205)
        val median = ((percentile(0.5) - black).toFloat() / (white - black)).coerceIn(0.05f, 0.95f)
        // Clareia foto escura com moderação; quase não mexe em foto já equilibrada.
        val gamma = if (median < 0.42f) (ln(0.42f) / ln(median)).coerceAtLeast(0.72f) else 1f
        var wr = 1f; var wg = 1f; var wb = 1f
        if (n > count / 10) {
            val mr = sr / n; val mg = sg / n; val mb = sb / n
            val gray = (mr + mg + mb) / 3
            // Só 40% da correção e no máximo 8%, para não apagar pôr do sol ou luz quente de propósito.
            fun gain(m: Double) = (1 + (gray / max(m, 1.0) - 1) * 0.4).toFloat().coerceIn(0.92f, 1.08f)
            wr = gain(mr); wg = gain(mg); wb = gain(mb)
        }
        return Fix(black.toFloat(), white.toFloat(), gamma, wr, wg, wb)
    }

    private fun lum(c: Int) = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8

    /**
     * Redução de ruído e nitidez aplicadas na luminosidade, para não criar franjas coloridas.
     * O resultado fica limitado ao mais claro/escuro da vizinhança (com pequena folga): sem halos.
     */
    private fun detail(px: IntArray, w: Int, h: Int, sharpen: Float, denoise: Float) {
        if (w < 3 || h < 3 || (sharpen <= 0f && denoise <= 0f)) return
        // Guarda só três linhas originais por vez, para gastar pouca memória em fotos grandes.
        var prev = IntArray(w) { lum(px[it]) }
        var cur = IntArray(w) { lum(px[it]) }
        var next = IntArray(w) { lum(px[w + it]) }
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val l = cur[x]
                val xl = if (x > 0) x - 1 else 0
                val xr = if (x < w - 1) x + 1 else x
                var sum = 0; var lo = l; var hi = l; var near = 0; var nearN = 0
                fun look(v: Int, weight: Int) {
                    sum += v * weight
                    if (v < lo) lo = v
                    if (v > hi) hi = v
                    if (abs(v - l) <= 20) { near += v * weight; nearN += weight }
                }
                look(prev[xl], 1); look(prev[x], 2); look(prev[xr], 1)
                look(cur[xl], 2); look(l, 4); look(cur[xr], 2)
                look(next[xl], 1); look(next[x], 2); look(next[xr], 1)
                val blur = sum / 16f
                var out = l.toFloat()
                if (denoise > 0f && nearN > 0) out += (near.toFloat() / nearN - l) * denoise
                val edge = l - blur
                // Diferenças pequenas são ruído: só o que passa do limiar (um contorno de verdade) é realçado.
                val strong = abs(edge) - 4f
                if (sharpen > 0f && strong > 0f) {
                    out = (out + (if (edge > 0) strong else -strong) * sharpen).coerceIn(lo - 6f, hi + 6f)
                }
                val d = (out - l).toInt()
                if (d != 0) {
                    val c = px[row + x]
                    val r = ((c shr 16 and 255) + d).coerceIn(0, 255)
                    val g = ((c shr 8 and 255) + d).coerceIn(0, 255)
                    val b = ((c and 255) + d).coerceIn(0, 255)
                    px[row + x] = (c and -0x1000000) or (r shl 16) or (g shl 8) or b
                }
            }
            val recycled = prev
            prev = cur
            cur = next
            next = recycled
            val ny = min(h - 1, y + 2)
            for (x in 0 until w) next[x] = lum(px[ny * w + x])
        }
    }

    /**
     * Aplica tudo, alterando `px`.
     * @param fix correção do Melhorar (ou null) e sua força, 0..1
     * @param filterAmount força do filtro, 0..1
     */
    fun apply(px: IntArray, w: Int, h: Int, tune: Tune, filter: Filter, filterAmount: Float, fix: Fix?, fixAmount: Float) {
        val k = if (filter == Filter.NONE) 0f else filterAmount
        val f = filter.tune
        fun v(a: Int, b: Int) = a + b * k
        val a = if (fix == null) 0f else fixAmount.coerceIn(0f, 1f)

        detail(px, w, h, sharpen = tune.nit / 100f * 2f + a * 0.8f, denoise = a * 0.9f)

        // Curvas de cada canal calculadas uma vez só (Melhorar: balanço de branco, pretos, brancos e meios-tons).
        fun curve(gain: Float) = FloatArray(256) { i ->
            if (fix == null || a == 0f) i.toFloat() else {
                val t = ((i * gain - fix.black) / (fix.white - fix.black)).coerceIn(0f, 1f)
                i + (t.pow(fix.gamma) * 255f - i) * a
            }
        }
        val cr = curve(fix?.wbR ?: 1f)
        val cg = curve(fix?.wbG ?: 1f)
        val cb = curve(fix?.wbB ?: 1f)

        val contrast = 1f + v(tune.con, f.con) / 100f
        val saturation = 1f + v(tune.sat, f.sat) / 100f + a * 0.06f
        val brightness = v(tune.bri, f.bri) * 1.6f
        val temperature = v(tune.tem, f.tem) * 0.9f
        val shadows = v(tune.sha, f.sha) * 0.9f
        val highlights = v(tune.cla, f.cla) * 0.9f
        val vignette = max(0f, v(tune.vig, f.vig)) / 100f

        for (y in 0 until h) {
            val dy = y.toFloat() / h - 0.5f
            for (x in 0 until w) {
                val i = y * w + x
                val c = px[i]
                var r = cr[c shr 16 and 255]
                var g = cg[c shr 8 and 255]
                var b = cb[c and 255]
                val l = (0.3f * r + 0.59f * g + 0.11f * b) / 255f
                val dark = (1f - l) * (1f - l)
                val add = brightness + shadows * dark + highlights * l * l
                val gray = l * 255f
                r = (gray + (r - gray) * saturation - 128f) * contrast + 128f + add + temperature
                g = (gray + (g - gray) * saturation - 128f) * contrast + 128f + add
                b = (gray + (b - gray) * saturation - 128f) * contrast + 128f + add - temperature
                if (vignette > 0f) {
                    val dx = x.toFloat() / w - 0.5f
                    val m = 1f - vignette * min(1f, (dx * dx + dy * dy) * 2.4f)
                    r *= m; g *= m; b *= m
                }
                px[i] = (c and -0x1000000) or
                    (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or
                    b.toInt().coerceIn(0, 255)
            }
        }
    }
}
