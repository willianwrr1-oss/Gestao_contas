package com.willian.nuvem.data

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Contas da restauração de rostos, sem nada de Android: detectar (YuNet), alinhar o rosto
 * no quadro de 512 px que o GFPGAN espera e colar o resultado de volta na foto.
 */
object FaceEngine {
    const val DET = 640
    const val FACE = 512
    private const val MIN_SCORE = 0.6f
    private const val MAX_FACES = 8

    /** pts: olho, olho, nariz, canto da boca, canto da boca (x,y), na ordem da imagem. */
    class Face(val score: Float, val x: Float, val y: Float, val w: Float, val h: Float, val pts: FloatArray)

    /** Posições dos 5 pontos no quadro de 512 usado no treino do GFPGAN. */
    private val TEMPLATE = floatArrayOf(
        192.98f, 239.95f, 318.90f, 240.19f, 256.63f, 314.02f, 201.26f, 371.41f, 313.09f, 371.15f
    )

    /** Entrada do detector: foto reduzida para caber em 640×640 (canto superior esquerdo), em BGR 0..255. */
    fun detectorInput(px: IntArray, w: Int, h: Int): FloatArray {
        val k = DET.toFloat() / max(w, h)
        val nw = max(1, (w * k).toInt()); val nh = max(1, (h * k).toInt())
        val small = if (k < 1f) PhotoEngine.reduce(px, w, h, nw, nh) else null
        val n = DET * DET
        val out = FloatArray(3 * n)
        for (y in 0 until min(nh, DET)) for (x in 0 until min(nw, DET)) {
            val c = if (small != null) small[y * nw + x]
                else px[min(h - 1, (y / k).toInt()) * w + min(w - 1, (x / k).toInt())]
            val i = y * DET + x
            out[i] = (c and 255).toFloat()
            out[n + i] = (c shr 8 and 255).toFloat()
            out[2 * n + i] = (c shr 16 and 255).toFloat()
        }
        return out
    }

    /** Lê as saídas do YuNet (listas por passo 8, 16 e 32) e devolve os rostos em pontos da foto. */
    fun decode(cls: List<FloatArray>, obj: List<FloatArray>, box: List<FloatArray>, kps: List<FloatArray>, w: Int, h: Int): List<Face> {
        val k = DET.toFloat() / max(w, h)
        val found = ArrayList<Face>()
        for ((level, stride) in intArrayOf(8, 16, 32).withIndex()) {
            val cols = DET / stride
            for (i in 0 until cols * cols) {
                val score = sqrt(cls[level][i].coerceIn(0f, 1f) * obj[level][i].coerceIn(0f, 1f))
                if (score < MIN_SCORE) continue
                val col = i % cols; val row = i / cols
                val bw = exp(box[level][i * 4 + 2]) * stride / k
                val bh = exp(box[level][i * 4 + 3]) * stride / k
                val cx = (col + box[level][i * 4]) * stride / k
                val cy = (row + box[level][i * 4 + 1]) * stride / k
                val pts = FloatArray(10) { p ->
                    (kps[level][i * 10 + p] + if (p % 2 == 0) col else row) * stride / k
                }
                found.add(Face(score, cx - bw / 2, cy - bh / 2, bw, bh, pts))
            }
        }
        val kept = ArrayList<Face>()
        for (f in found.sortedByDescending { it.score }) if (kept.none { overlap(it, f) > 0.3f }) kept.add(f)
        return kept.sortedByDescending { it.w * it.h }.take(MAX_FACES)
    }

    private fun overlap(a: Face, b: Face): Float {
        val iw = max(0f, min(a.x + a.w, b.x + b.w) - max(a.x, b.x))
        val ih = max(0f, min(a.y + a.h, b.y + b.h) - max(a.y, b.y))
        val inter = iw * ih
        return inter / (a.w * a.h + b.w * b.h - inter)
    }

    /** Transformação foto → quadro: u = a·x − b·y + tx, v = b·x + a·y + ty (mínimos quadrados). */
    class Align(val a: Float, val b: Float, val tx: Float, val ty: Float)

    fun align(pts: FloatArray): Align {
        var mx = 0f; var my = 0f; var mu = 0f; var mv = 0f
        for (i in 0 until 5) {
            mx += pts[2 * i] / 5; my += pts[2 * i + 1] / 5
            mu += TEMPLATE[2 * i] / 5; mv += TEMPLATE[2 * i + 1] / 5
        }
        var num = 0f; var rot = 0f; var den = 0f
        for (i in 0 until 5) {
            val x = pts[2 * i] - mx; val y = pts[2 * i + 1] - my
            val u = TEMPLATE[2 * i] - mu; val v = TEMPLATE[2 * i + 1] - mv
            num += x * u + y * v; rot += x * v - y * u; den += x * x + y * y
        }
        val a = num / den; val b = rot / den
        return Align(a, b, mu - a * mx + b * my, mv - b * mx - a * my)
    }

    private fun sample(px: IntArray, w: Int, h: Int, x: Float, y: Float, out: FloatArray) {
        val cx = x.coerceIn(0f, w - 1f); val cy = y.coerceIn(0f, h - 1f)
        val x0 = cx.toInt(); val y0 = cy.toInt()
        val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val tx = cx - x0; val ty = cy - y0
        val p = px[y0 * w + x0]; val q = px[y0 * w + x1]
        val r = px[y1 * w + x0]; val s = px[y1 * w + x1]
        for ((n, shift) in intArrayOf(16, 8, 0).withIndex()) {
            val top = (p shr shift and 255) * (1 - tx) + (q shr shift and 255) * tx
            val bottom = (r shr shift and 255) * (1 - tx) + (s shr shift and 255) * tx
            out[n] = top * (1 - ty) + bottom * ty
        }
    }

    /** Recorta o rosto alinhado: 3×512×512, RGB de −1 a 1. */
    fun crop(px: IntArray, w: Int, h: Int, t: Align): FloatArray {
        val n = FACE * FACE
        val out = FloatArray(3 * n)
        val rgb = FloatArray(3)
        val d = t.a * t.a + t.b * t.b
        for (v in 0 until FACE) for (u in 0 until FACE) {
            val du = u - t.tx; val dv = v - t.ty
            sample(px, w, h, (t.a * du + t.b * dv) / d, (t.a * dv - t.b * du) / d, rgb)
            for (c in 0 until 3) out[c * n + v * FACE + u] = rgb[c] / 127.5f - 1f
        }
        return out
    }

    /** Quanto do rosto restaurado entra em cada ponto do quadro: 1 no meio, sumindo nas bordas. */
    private fun weight(u: Float, v: Float): Float {
        val d = hypot((u - 256f) / 170f, (v - 280f) / 215f)
        val s = ((1.18f - d) / 0.36f).coerceIn(0f, 1f)
        return s * s * (3 - 2 * s)
    }

    /** Cola o rosto restaurado (3×512×512, −1 a 1) na foto `px`, alterando-a. */
    fun paste(px: IntArray, w: Int, h: Int, t: Align, face: FloatArray) {
        // Retângulo da foto coberto pelo quadro de 512.
        val d = t.a * t.a + t.b * t.b
        var left = w.toFloat(); var top = h.toFloat(); var right = 0f; var bottom = 0f
        for (cu in intArrayOf(0, FACE)) for (cv in intArrayOf(0, FACE)) {
            val x = (t.a * (cu - t.tx) + t.b * (cv - t.ty)) / d
            val y = (t.a * (cv - t.ty) - t.b * (cu - t.tx)) / d
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
        }
        // Rosto pequeno na foto: tira a média de vários pontos para não serrilhar ao reduzir.
        val steps = sqrt(d).let { if (it > 1f) min(4, it.toInt() + 1) else 1 }
        val n = FACE * FACE
        for (y in max(0, top.toInt()) until min(h, bottom.toInt() + 1))
            for (x in max(0, left.toInt()) until min(w, right.toInt() + 1)) {
                val u = t.a * x - t.b * y + t.tx
                val v = t.b * x + t.a * y + t.ty
                if (u < 0 || v < 0 || u > FACE - 1 || v > FACE - 1) continue
                val k = weight(u, v)
                if (k <= 0f) continue
                var r = 0f; var g = 0f; var b = 0f
                for (j in 0 until steps) for (i in 0 until steps) {
                    val ox = (i + 0.5f) / steps - 0.5f; val oy = (j + 0.5f) / steps - 0.5f
                    val su = (u + t.a * ox - t.b * oy).coerceIn(0f, FACE - 1f)
                    val sv = (v + t.b * ox + t.a * oy).coerceIn(0f, FACE - 1f)
                    val x0 = su.toInt(); val y0 = sv.toInt()
                    val x1 = min(x0 + 1, FACE - 1); val y1 = min(y0 + 1, FACE - 1)
                    val fx = su - x0; val fy = sv - y0
                    fun at(off: Int) =
                        (face[off + y0 * FACE + x0] * (1 - fx) + face[off + y0 * FACE + x1] * fx) * (1 - fy) +
                        (face[off + y1 * FACE + x0] * (1 - fx) + face[off + y1 * FACE + x1] * fx) * fy
                    r += at(0); g += at(n); b += at(2 * n)
                }
                val count = steps * steps
                val c = px[y * w + x]
                fun mix(old: Int, new: Float): Int {
                    val target = ((new / count).coerceIn(-1f, 1f) + 1f) * 127.5f
                    return (old + (target - old) * k + 0.5f).toInt().coerceIn(0, 255)
                }
                px[y * w + x] = (c and -0x1000000) or (mix(c shr 16 and 255, r) shl 16) or
                    (mix(c shr 8 and 255, g) shl 8) or mix(c and 255, b)
            }
    }
}
