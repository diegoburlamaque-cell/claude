package br.fantasmacam.engine

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Código puro em Kotlin (sem android.*), para poder ser testado fora do celular.

/** Imagem ARGB empacotada (o mesmo formato de Bitmap.getPixels). */
class Img(val w: Int, val h: Int, val px: IntArray) {
    fun copy() = Img(w, h, px.copyOf())
}

fun clamp(v: Float, a: Float = 0f, b: Float = 1f) = if (v < a) a else if (v > b) b else v
fun clampByte(v: Float): Int = if (v < 0f) 0 else if (v > 255f) 255 else (v + 0.5f).toInt()

fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = clamp((x - e0) / (e1 - e0))
    return t * t * (3f - 2f * t)
}

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

fun luma(p: Int): Float =
    0.299f * ((p shr 16) and 255) + 0.587f * ((p shr 8) and 255) + 0.114f * (p and 255)

fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

/** Amostra bilinear de uma imagem; devolve o pixel empacotado. */
fun sampleImg(img: Img, x: Float, y: Float): Int {
    val fx = clamp(x - 0.5f, 0f, (img.w - 1).toFloat())
    val fy = clamp(y - 0.5f, 0f, (img.h - 1).toFloat())
    val x0 = fx.toInt(); val y0 = fy.toInt()
    val x1 = min(x0 + 1, img.w - 1); val y1 = min(y0 + 1, img.h - 1)
    val tx = fx - x0; val ty = fy - y0
    val p00 = img.px[y0 * img.w + x0]; val p10 = img.px[y0 * img.w + x1]
    val p01 = img.px[y1 * img.w + x0]; val p11 = img.px[y1 * img.w + x1]
    fun ch(s: Int): Int {
        val a = lerp(((p00 shr s) and 255).toFloat(), ((p10 shr s) and 255).toFloat(), tx)
        val b = lerp(((p01 shr s) and 255).toFloat(), ((p11 shr s) and 255).toFloat(), tx)
        return clampByte(lerp(a, b, ty))
    }
    return rgb(ch(16), ch(8), ch(0))
}

/** Redução por média de blocos (qualidade boa e rápida). */
fun downscale(src: Img, tw: Int, th: Int): Img {
    val out = IntArray(tw * th)
    for (ty in 0 until th) {
        val y0 = ty * src.h / th
        val y1 = max(y0 + 1, (ty + 1) * src.h / th)
        for (tx in 0 until tw) {
            val x0 = tx * src.w / tw
            val x1 = max(x0 + 1, (tx + 1) * src.w / tw)
            var r = 0L; var g = 0L; var b = 0L; var n = 0
            val stepY = max(1, (y1 - y0) / 4)
            val stepX = max(1, (x1 - x0) / 4)
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val p = src.px[y * src.w + x]
                    r += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255; n++
                    x += stepX
                }
                y += stepY
            }
            out[ty * tw + tx] = rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }
    }
    return Img(tw, th, out)
}

/** Desfoque de caixa separável sobre uma imagem pequena. */
fun blurImg(img: Img, radius: Int, passes: Int = 2): Img {
    if (radius <= 0) return img
    val w = img.w; val h = img.h
    val r = FloatArray(w * h); val g = FloatArray(w * h); val b = FloatArray(w * h)
    for (i in img.px.indices) {
        val p = img.px[i]
        r[i] = ((p shr 16) and 255).toFloat(); g[i] = ((p shr 8) and 255).toFloat(); b[i] = (p and 255).toFloat()
    }
    repeat(passes) {
        boxBlur(r, w, h, radius, true, true); boxBlur(g, w, h, radius, true, true); boxBlur(b, w, h, radius, true, true)
    }
    return Img(w, h, IntArray(w * h) { rgb(clampByte(r[it]), clampByte(g[it]), clampByte(b[it])) })
}

fun boxBlur(a: FloatArray, w: Int, h: Int, radius: Int, horizontal: Boolean, vertical: Boolean) {
    if (radius <= 0) return
    val tmp = FloatArray(max(w, h))
    if (horizontal) for (y in 0 until h) {
        val o = y * w
        var sum = 0f
        for (k in -radius..radius) sum += a[o + clampI(k, 0, w - 1)]
        for (x in 0 until w) {
            tmp[x] = sum / (2 * radius + 1)
            sum += a[o + clampI(x + radius + 1, 0, w - 1)] - a[o + clampI(x - radius, 0, w - 1)]
        }
        System.arraycopy(tmp, 0, a, o, w)
    }
    if (vertical) for (x in 0 until w) {
        var sum = 0f
        for (k in -radius..radius) sum += a[clampI(k, 0, h - 1) * w + x]
        for (y in 0 until h) {
            tmp[y] = sum / (2 * radius + 1)
            sum += a[clampI(y + radius + 1, 0, h - 1) * w + x] - a[clampI(y - radius, 0, h - 1) * w + x]
        }
        for (y in 0 until h) a[y * w + x] = tmp[y]
    }
}

fun clampI(v: Int, a: Int, b: Int) = if (v < a) a else if (v > b) b else v

/** Máscara de opacidade (0..1) em baixa resolução, ampliada suavemente na hora de aplicar. */
class Mask(val w: Int, val h: Int) {
    val a = FloatArray(w * h)

    /** Amostra bilinear; fora da máscara vale 0. Coordenadas em pixels da máscara. */
    fun sample(u: Float, v: Float): Float {
        if (u < -1f || v < -1f || u > w || v > h) return 0f
        val fx = floor(u); val fy = floor(v)
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val tx = u - fx; val ty = v - fy
        fun at(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0f else a[y * w + x]
        return lerp(lerp(at(x0, y0), at(x0 + 1, y0), tx), lerp(at(x0, y0 + 1), at(x0 + 1, y0 + 1), tx), ty)
    }

    fun put(x: Int, y: Int, v: Float) {
        if (x < 0 || y < 0 || x >= w || y >= h) return
        val i = y * w + x
        if (v > a[i]) a[i] = v
    }

    fun fillPolygon(xs: FloatArray, ys: FloatArray, value: Float = 1f) {
        val n = xs.size
        val yMin = max(0, floor(ys.min()).toInt()); val yMax = min(h - 1, ys.max().toInt() + 1)
        val cross = FloatArray(n)
        for (y in yMin..yMax) {
            val sy = y + 0.5f
            var c = 0
            for (i in 0 until n) {
                val j = (i + 1) % n
                val y1 = ys[i]; val y2 = ys[j]
                if ((y1 <= sy && y2 > sy) || (y2 <= sy && y1 > sy)) {
                    cross[c++] = xs[i] + (sy - y1) / (y2 - y1) * (xs[j] - xs[i])
                }
            }
            java.util.Arrays.sort(cross, 0, c)
            var k = 0
            while (k + 1 < c) {
                val xa = max(0, (cross[k] + 0.5f).toInt()); val xb = min(w - 1, (cross[k + 1] - 0.5f).toInt())
                for (x in xa..xb) put(x, y, value)
                k += 2
            }
        }
    }

    fun fillEllipse(cx: Float, cy: Float, rx: Float, ry: Float, angle: Float = 0f, value: Float = 1f, soft: Float = 1.5f) {
        val r = max(rx, ry) + soft + 1
        val ca = cos(-angle); val sa = sin(-angle)
        for (y in max(0, (cy - r).toInt())..min(h - 1, (cy + r).toInt())) {
            for (x in max(0, (cx - r).toInt())..min(w - 1, (cx + r).toInt())) {
                val dx = x + 0.5f - cx; val dy = y + 0.5f - cy
                val lx = dx * ca - dy * sa; val ly = dx * sa + dy * ca
                val d = sqrt((lx / rx) * (lx / rx) + (ly / ry) * (ly / ry))
                val edge = 1f - smoothstep(1f - soft / min(rx, ry), 1f, d)
                if (edge > 0f) put(x, y, edge * value)
            }
        }
    }

    /** Segmento grosso com pontas redondas (dedos, braços, faixas de luz). */
    fun fillCapsule(x1: Float, y1: Float, x2: Float, y2: Float, r1: Float, r2: Float = r1, value: Float = 1f) {
        val rr = max(r1, r2) + 2
        val minX = max(0, (min(x1, x2) - rr).toInt()); val maxX = min(w - 1, (max(x1, x2) + rr).toInt())
        val minY = max(0, (min(y1, y2) - rr).toInt()); val maxY = min(h - 1, (max(y1, y2) + rr).toInt())
        val dx = x2 - x1; val dy = y2 - y1
        val len2 = max(1e-6f, dx * dx + dy * dy)
        for (y in minY..maxY) for (x in minX..maxX) {
            val px = x + 0.5f - x1; val py = y + 0.5f - y1
            val t = clamp((px * dx + py * dy) / len2)
            val ex = px - t * dx; val ey = py - t * dy
            val d = sqrt(ex * ex + ey * ey)
            val r = lerp(r1, r2, t)
            val edge = 1f - smoothstep(r - 1.2f, r + 0.3f, d)
            if (edge > 0f) put(x, y, edge * value)
        }
    }

    /** Faz a máscara sumir suavemente perto das bordas (evita cortes retos). */
    fun fadeBorder(px: Float) {
        for (y in 0 until h) for (x in 0 until w) {
            val d = min(min(x + 0.5f, w - x - 0.5f), min(y + 0.5f, h - y - 0.5f))
            if (d < px) a[y * w + x] *= smoothstep(0f, px, d)
        }
    }

    fun blur(radius: Int, passes: Int = 3) = repeat(passes) { boxBlur(a, w, h, radius, true, true) }
    fun blurVertical(radius: Int, passes: Int = 2) = repeat(passes) { boxBlur(a, w, h, radius, false, true) }

    inline fun map(f: (x: Int, y: Int, v: Float) -> Float) {
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            a[i] = f(x, y, a[i])
        }
    }
}

/** Ruído suave (value noise com fBm) para bordas esfumaçadas e névoa. */
class Noise(private val seed: Int) {
    private fun hash(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    fun value(x: Float, y: Float): Float {
        val fx = floor(x); val fy = floor(y)
        val xi = fx.toInt(); val yi = fy.toInt()
        var tx = x - fx; var ty = y - fy
        tx = tx * tx * (3 - 2 * tx); ty = ty * ty * (3 - 2 * ty)
        return lerp(lerp(hash(xi, yi), hash(xi + 1, yi), tx), lerp(hash(xi, yi + 1), hash(xi + 1, yi + 1), tx), ty)
    }

    fun fbm(x: Float, y: Float, octaves: Int = 4): Float {
        var sum = 0f; var amp = 0.5f; var f = 1f; var norm = 0f
        for (o in 0 until octaves) {
            sum += value(x * f + o * 17.3f, y * f - o * 9.1f) * amp
            norm += amp; amp *= 0.5f; f *= 2f
        }
        return sum / norm
    }
}

/** Suaviza um polígono fechado (algoritmo de Chaikin). */
fun chaikin(xs: FloatArray, ys: FloatArray, iterations: Int): Pair<FloatArray, FloatArray> {
    var cx = xs; var cy = ys
    repeat(iterations) {
        val n = cx.size
        val nx = FloatArray(n * 2); val ny = FloatArray(n * 2)
        for (i in 0 until n) {
            val j = (i + 1) % n
            nx[2 * i] = 0.75f * cx[i] + 0.25f * cx[j]; ny[2 * i] = 0.75f * cy[i] + 0.25f * cy[j]
            nx[2 * i + 1] = 0.25f * cx[i] + 0.75f * cx[j]; ny[2 * i + 1] = 0.25f * cy[i] + 0.75f * cy[j]
        }
        cx = nx; cy = ny
    }
    return cx to cy
}

/** Gerador rápido para o granulado. */
class FastRandom(seed: Int) {
    private var s = seed.toLong() xor 0x5DEECE66DL or 1L
    fun next(): Float {
        s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17)
        return ((s ushr 40) and 0xFFFFFF).toFloat() / 16777215f
    }

    /** Aproximadamente normal, desvio 1. */
    fun gauss(): Float = (next() + next() + next() - 1.5f) * 2f
}

fun dist(ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = ax - bx; val dy = ay - by
    return sqrt(dx * dx + dy * dy)
}
