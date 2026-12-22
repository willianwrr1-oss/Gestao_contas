package com.willian.nuvem.data

import kotlin.math.abs
import kotlin.math.exp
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

    fun lum(c: Int) = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8

    /** Lado do mapa de cores que o modelo devolve. */
    const val AB_SIDE = 512

    private fun linear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    private fun gamma(c: Float): Int {
        val v = if (c <= 0.0031308f) 12.92f * c else 1.055f * c.coerceAtLeast(0f).pow(1f / 2.4f) - 0.055f
        return (v * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    /** Junta a claridade de um ponto cinza com as cores a e b (CIE Lab) e devolve ARGB. */
    fun compose(gray: Int, a: Float, b: Float): Int {
        val y = linear(gray / 255f)
        val fy = if (y > 0.008856f) y.pow(1f / 3f) else 7.787f * y + 16f / 116f
        fun inv(t: Float) = if (t > 0.206893f) t * t * t else (t - 16f / 116f) / 7.787f
        val x = 0.95047f * inv(fy + a / 500f)
        val z = 1.08883f * inv(fy - b / 200f)
        val r = gamma(3.2406f * x - 1.5372f * y - 0.4986f * z)
        val g = gamma(-0.9689f * x + 1.8758f * y + 0.0415f * z)
        val bl = gamma(0.0557f * x - 0.2040f * y + 1.0570f * z)
        return -0x1000000 or (r shl 16) or (g shl 8) or bl
    }

    /** Reduz um cinza para AB_SIDE×AB_SIDE fazendo a média de cada área (não cria padrões falsos). */
    fun shrink(gray: IntArray, w: Int, h: Int): FloatArray {
        val s = AB_SIDE
        return FloatArray(s * s) { i ->
            val x0 = i % s * w / s; val x1 = max(x0 + 1, (i % s + 1) * w / s)
            val y0 = i / s * h / s; val y1 = max(y0 + 1, (i / s + 1) * h / s)
            var sum = 0
            for (y in y0 until y1) for (x in x0 until x1) sum += gray[y * w + x]
            sum / (255f * (x1 - x0) * (y1 - y0))
        }
    }

    private class Prep(val radius: Int, val color: Float, val space: Float, val lo: Float, val hi: Float,
                       val gamma: Float, val passes: Int)

    /**
     * Foto impressa tem retícula (pontinhos) e a IA deixa de enxergar os objetos. Estas versões
     * alisadas, usadas só para a IA escolher as cores, resolvem isso.
     */
    private val preps = listOf(
        Prep(4, 0.15f, 5f, 0f, 1f, 1f, 2),
        Prep(4, 0.15f, 5f, 0.1f, 0.9f, 1f, 2),
        Prep(5, 0.30f, 7f, 0.1f, 0.9f, 1f, 2),
        Prep(4, 0.15f, 5f, 0.15f, 0.8f, 1.6f, 1)
    )
    val SMOOTH_COUNT: Int get() = preps.size

    /** Versão alisada número `k` de uma imagem AB_SIDE×AB_SIDE com valores de 0 a 1. */
    fun smoothed(src: FloatArray, k: Int): FloatArray {
        val p = preps[k]
        var img = FloatArray(src.size) { ((src[it] - p.lo) / (p.hi - p.lo)).coerceIn(0f, 1f).pow(p.gamma) }
        repeat(p.passes) { img = bilateral(img, p.radius, p.color, p.space) }
        return img
    }

    /** Alisa as áreas parecidas sem apagar os contornos. */
    private fun bilateral(img: FloatArray, r: Int, sigmaColor: Float, sigmaSpace: Float): FloatArray {
        val s = AB_SIDE
        val dxs = ArrayList<Int>(); val dys = ArrayList<Int>(); val near = ArrayList<Float>()
        for (dy in -r..r) for (dx in -r..r) if (dx * dx + dy * dy <= r * r) {
            dxs.add(dx); dys.add(dy); near.add(exp(-(dx * dx + dy * dy) / (2f * sigmaSpace * sigmaSpace)))
        }
        val ox = dxs.toIntArray(); val oy = dys.toIntArray(); val ws = near.toFloatArray()
        val tone = FloatArray(1001) { val d = it / 1000f; exp(-(d * d) / (2f * sigmaColor * sigmaColor)) }
        fun mirror(v: Int) = if (v < 0) -v else if (v >= s) 2 * s - 2 - v else v
        return FloatArray(s * s) { i ->
            val x = i % s; val y = i / s; val c = img[i]
            var sum = 0f; var total = 0f
            for (k in ox.indices) {
                val v = img[mirror(y + oy[k]) * s + mirror(x + ox[k])]
                val weight = ws[k] * tone[(abs(v - c) * 1000f).toInt()]
                sum += v * weight; total += weight
            }
            sum / total
        }
    }

    /** Reduz uma foto colorida fazendo a média de cada área. */
    fun reduce(px: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray = IntArray(nw * nh) { i ->
        val x0 = i % nw * w / nw; val x1 = max(x0 + 1, (i % nw + 1) * w / nw)
        val y0 = i / nw * h / nh; val y1 = max(y0 + 1, (i / nw + 1) * h / nh)
        var r = 0; var g = 0; var b = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val c = px[y * w + x]
            r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255
        }
        val n = (x1 - x0) * (y1 - y0)
        -0x1000000 or ((r + n / 2) / n shl 16) or ((g + n / 2) / n shl 8) or ((b + n / 2) / n)
    }

    const val SR_TILE = 128
    private const val SR_PAD = 10

    /**
     * Amplia 4× em blocos, para caber na memória. Cada bloco leva uma margem extra, descartada
     * depois, para não aparecerem emendas.
     * @param run recebe um bloco SR_TILE×SR_TILE (R, G e B separados, 0..1) e devolve o bloco 4× maior.
     * @param emit recebe cada pedaço pronto: posição, largura, altura e pontos.
     */
    fun upscale(
        px: IntArray, w: Int, h: Int,
        run: (FloatArray) -> FloatArray,
        emit: (Int, Int, Int, Int, IntArray) -> Unit,
        progress: (Float) -> Unit
    ) {
        val t = SR_TILE; val step = t - 2 * SR_PAD; val big = t * 4; val n = t * t
        fun mirror(v: Int, size: Int): Int {
            if (size == 1) return 0
            val m = Math.floorMod(v, 2 * size - 2)
            return if (m < size) m else 2 * size - 2 - m
        }
        val total = ((w + step - 1) / step) * ((h + step - 1) / step)
        var done = 0
        for (y in 0 until h step step) for (x in 0 until w step step) {
            val input = FloatArray(3 * n)
            for (j in 0 until t) for (i in 0 until t) {
                val c = px[mirror(y - SR_PAD + j, h) * w + mirror(x - SR_PAD + i, w)]
                input[j * t + i] = (c shr 16 and 255) / 255f
                input[n + j * t + i] = (c shr 8 and 255) / 255f
                input[2 * n + j * t + i] = (c and 255) / 255f
            }
            val out = run(input)
            val ow = min(step, w - x) * 4; val oh = min(step, h - y) * 4
            fun byte(at: Int) = (out[at].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val part = IntArray(ow * oh) { k ->
                val at = (k / ow + SR_PAD * 4) * big + k % ow + SR_PAD * 4
                -0x1000000 or (byte(at) shl 16) or (byte(big * big + at) shl 8) or byte(2 * big * big + at)
            }
            emit(x * 4, y * 4, ow, oh, part)
            progress(++done / total.toFloat())
        }
    }

    /** Aplica o mapa de cores (AB_SIDE×AB_SIDE) sobre a foto, ampliando-o suavemente. */
    fun paint(px: IntArray, w: Int, h: Int, ab: FloatArray): IntArray {
        val n = AB_SIDE * AB_SIDE
        return IntArray(w * h) { i ->
            val fx = ((i % w + 0.5f) * AB_SIDE / w - 0.5f).coerceIn(0f, AB_SIDE - 1f)
            val fy = ((i / w + 0.5f) * AB_SIDE / h - 0.5f).coerceIn(0f, AB_SIDE - 1f)
            val x0 = fx.toInt(); val y0 = fy.toInt()
            val x1 = minOf(x0 + 1, AB_SIDE - 1); val y1 = minOf(y0 + 1, AB_SIDE - 1)
            val tx = fx - x0; val ty = fy - y0
            fun at(off: Int) =
                (ab[off + y0 * AB_SIDE + x0] * (1 - tx) + ab[off + y0 * AB_SIDE + x1] * tx) * (1 - ty) +
                (ab[off + y1 * AB_SIDE + x0] * (1 - tx) + ab[off + y1 * AB_SIDE + x1] * tx) * ty
            compose(lum(px[i]), at(0), at(n))
        }
    }
    /**
     * Restauração de foto antiga: tira o amarelado, recupera o contraste e suaviza o granulado
     * (inclusive a retícula de foto impressa) sem borrar os contornos.
     */
    fun restore(px: IntArray, w: Int, h: Int, amount: Float) {
        val a = amount.coerceIn(0f, 1f)
        if (a == 0f || w < 3 || h < 3) return
        val src = ByteArray(w * h) { lum(px[it]).toByte() }
        fun at(b: ByteArray, x: Int, y: Int) = b[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)].toInt() and 255

        // 1) mediana 3×3: remove pontos soltos de poeira e granulado
        val med = ByteArray(w * h)
        val v = IntArray(9)
        for (y in 0 until h) for (x in 0 until w) {
            var k = 0
            for (dy in -1..1) for (dx in -1..1) v[k++] = at(src, x + dx, y + dy)
            v.sort()
            med[y * w + x] = v[4].toByte()
        }
        // 2) média só entre vizinhos parecidos; o alcance acompanha o tamanho da foto
        val r = max(1, (max(w, h) + 600) / 1200)
        val smooth = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = at(med, x, y)
            var sum = 0; var n = 0
            for (dy in -r..r) for (dx in -r..r) {
                val o = at(med, x + dx, y + dy)
                if (abs(o - c) <= 26) { sum += o; n++ }
            }
            smooth[y * w + x] = (sum / n).toByte()
        }
        // 3) níveis: o tom mais escuro e o mais claro voltam a ocupar a faixa toda
        val hist = IntArray(256)
        for (b in smooth) hist[b.toInt() and 255]++
        fun percentile(p: Double): Int {
            var acc = 0
            for (i in 0..255) { acc += hist[i]; if (acc >= smooth.size * p) return i }
            return 255
        }
        val black = min(percentile(0.01), 90)
        val white = max(percentile(0.99), 170)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val l = at(smooth, x, y)
            val around = (at(smooth, x - r - 1, y) + at(smooth, x + r + 1, y) +
                at(smooth, x, y - r - 1) + at(smooth, x, y + r + 1)) / 4f
            // leve reforço de contorno, só onde há contorno de verdade
            val edge = l - around
            val sharp = if (abs(edge) > 8f) l + (edge - if (edge > 0) 8f else -8f) * 0.5f else l.toFloat()
            val out = (8f + (sharp - black) / (white - black) * 239f).coerceIn(0f, 255f)
            val c = px[i]
            fun mix(old: Int) = (old + (out - old) * a).toInt().coerceIn(0, 255)
            px[i] = (c and -0x1000000) or (mix(c shr 16 and 255) shl 16) or (mix(c shr 8 and 255) shl 8) or mix(c and 255)
        }
    }

    /** Passa para a foto só a cor de `color`, mantendo a claridade de `px`. */
    fun tint(px: IntArray, color: IntArray, amount: Float) {
        for (i in px.indices) {
            val c = px[i]; val k = color[i]
            val y = lum(c); val ky = lum(k)
            val r = (y + ((k shr 16 and 255) - ky) * amount).toInt().coerceIn(0, 255)
            val g = (y + ((k shr 8 and 255) - ky) * amount).toInt().coerceIn(0, 255)
            val b = (y + ((k and 255) - ky) * amount).toInt().coerceIn(0, 255)
            px[i] = (c and -0x1000000) or (r shl 16) or (g shl 8) or b
        }
    }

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
