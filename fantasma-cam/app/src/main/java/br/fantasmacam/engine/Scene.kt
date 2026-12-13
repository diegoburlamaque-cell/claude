package br.fantasmacam.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class Pt(val x: Float, val y: Float)

/** Rosto encontrado na foto (coordenadas da foto em tamanho real). */
class Face(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val leftEye: Pt?, val rightEye: Pt?,
    /** Inclinação da cabeça em graus. */
    val roll: Float,
    val eyesOpen: Boolean,
) {
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2
    val width get() = right - left
    val height get() = bottom - top
}

class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val cx get() = (left + right) / 2
}

/**
 * A foto e o que se sabe sobre ela: onde estão as pessoas (máscara), os rostos,
 * a cor média da luz e o nível de granulado do sensor. Os efeitos usam isso para
 * se misturar à foto.
 */
class Scene(
    val img: Img,
    /** Probabilidade de haver pessoa em cada ponto (baixa resolução, cobre a foto toda). */
    val person: Mask?,
    val faces: List<Face>,
) {
    val w = img.w
    val h = img.h

    /** Versão pequena da foto, para análises. */
    val small: Img
    /** Versão pequena e desfocada, para cópias "fantasmas" suaves. */
    val smallBlur: Img
    val smallScale: Float

    val avgR: Float
    val avgG: Float
    val avgB: Float
    val avgLuma: Float
    /** Desvio do ruído do sensor (em níveis 0..255). */
    val noiseSigma: Float
    val personBox: Box?

    init {
        smallScale = min(1f, 480f / max(w, h))
        val sw = max(8, (w * smallScale).roundToInt())
        val sh = max(8, (h * smallScale).roundToInt())
        small = downscale(img, sw, sh)
        smallBlur = blurImg(small, max(1, max(sw, sh) / 160), 2)

        var r = 0f; var g = 0f; var b = 0f
        for (p in small.px) { r += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255 }
        val n = small.px.size
        avgR = r / n; avgG = g / n; avgB = b / n
        avgLuma = 0.299f * avgR + 0.587f * avgG + 0.114f * avgB

        noiseSigma = estimateNoise(img)
        personBox = computePersonBox()
    }

    fun personAt(x: Float, y: Float): Float {
        val m = person ?: return 0f
        return m.sample(x / w * m.w - 0.5f, y / h * m.h - 0.5f)
    }

    /** Luminância média ao redor de um ponto da foto (0..255). */
    fun lumaAt(x: Float, y: Float): Float = luma(sampleImg(smallBlur, x * smallScale, y * smallScale))

    /** Uma caixa por pessoa (aproximada pelas colunas ocupadas da máscara), maior primeiro. */
    val personBoxes: List<Box> by lazy { computePersonBoxes() }

    private fun computePersonBox(): Box? = computePersonBoxes().firstOrNull()

    private fun computePersonBoxes(): List<Box> {
        val m = person ?: return emptyList()
        val col = IntArray(m.w)
        for (y in 0 until m.h) for (x in 0 until m.w) if (m.a[y * m.w + x] > 0.5f) col[x]++
        val boxes = ArrayList<Box>()
        val sx = w.toFloat() / m.w; val sy = h.toFloat() / m.h
        var x = 0
        while (x < m.w) {
            if (col[x] < 2) { x++; continue }
            val start = x
            var end = x
            var gap = 0
            while (x < m.w && gap <= 1) {
                if (col[x] >= 2) { end = x; gap = 0 } else gap++
                x++
            }
            var minY = m.h; var maxY = -1; var count = 0
            for (cx in start..end) for (y in 0 until m.h) if (m.a[y * m.w + cx] > 0.5f) {
                count++
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            if (count >= m.w * m.h * 0.004f && end - start >= 2) {
                boxes += Box(start * sx, minY * sy, (end + 1) * sx, (maxY + 1) * sy)
            }
        }
        return boxes.sortedByDescending { it.width * it.height }
    }

    private fun estimateNoise(img: Img): Float {
        val size = min(256, min(img.w, img.h) - 2)
        if (size < 16) return 3f
        val x0 = (img.w - size) / 2; val y0 = (img.h - size) / 2
        val res = FloatArray((size - 2) * (size - 2))
        var k = 0
        for (y in y0 + 1 until y0 + size - 1) for (x in x0 + 1 until x0 + size - 1) {
            val c = luma(img.px[y * img.w + x])
            val s = luma(img.px[y * img.w + x - 1]) + luma(img.px[y * img.w + x + 1]) +
                luma(img.px[(y - 1) * img.w + x]) + luma(img.px[(y + 1) * img.w + x])
            res[k++] = abs(c - s / 4f)
        }
        res.sort()
        val median = res[res.size / 2]
        return clamp(median * 1.4826f / 1.118f, 1.2f, 14f)
    }
}
