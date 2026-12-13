package br.fantasmacam.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class Blend {
    /** Clareia como luz (tela): nunca escurece a foto. */
    LIGHT,
    /** Escurece como sombra (multiplicar): a textura da foto continua aparecendo. */
    SHADOW,
    /** Cor por cima, com transparência. */
    NORMAL,
    /** Véu: clareia e tira contraste/cor, como névoa luminosa (visível até em fotos claras). */
    HAZE,
}

/**
 * Mistura os efeitos na foto pixel a pixel, respeitando quem está na frente
 * (pessoas tapam a aparição) e repondo o granulado do sensor onde a aparição
 * apagaria a textura original.
 */
class Compositor(val scene: Scene, val out: Img, seed: Int, gain: Float = 1f) {
    /** Intensidade geral das aparições (1 = normal). */
    val gain = clamp(gain, 0.2f, 3f)
    private val rand = FastRandom(seed)
    val w = out.w
    val h = out.h

    fun blendPixel(i: Int, blend: Blend, cr: Float, cg: Float, cb: Float, a0: Float, grain: Float) {
        val p = out.px[i]
        val r = ((p shr 16) and 255).toFloat()
        val g = ((p shr 8) and 255).toFloat()
        val b = (p and 255).toFloat()
        val tr: Float; val tg: Float; val tb: Float
        when (blend) {
            Blend.LIGHT -> {
                tr = 255f - (255f - r) * (255f - cr) / 255f
                tg = 255f - (255f - g) * (255f - cg) / 255f
                tb = 255f - (255f - b) * (255f - cb) / 255f
            }
            Blend.SHADOW -> { tr = r * cr / 255f; tg = g * cg / 255f; tb = b * cb / 255f }
            Blend.NORMAL -> { tr = cr; tg = cg; tb = cb }
            Blend.HAZE -> {
                val l = 0.299f * r + 0.587f * g + 0.114f * b
                // tira a cor e o contraste e puxa para a cor da aparição
                val v = 255f - (255f - l) * (255f - 0.6f * l) / 255f
                tr = lerp(v, cr, 0.45f); tg = lerp(v, cg, 0.45f); tb = lerp(v, cb, 0.45f)
            }
        }
        val a = min(a0 * gain, 0.97f)
        var nr = r + (tr - r) * a
        var ng = g + (tg - g) * a
        var nb = b + (tb - b) * a
        if (grain > 0f) {
            val n = rand.gauss() * scene.noiseSigma * min(1f, a * 1.3f) * grain
            nr += n; ng += n; nb += n
        }
        out.px[i] = rgb(clampByte(nr), clampByte(ng), clampByte(nb))
    }

    /**
     * Aplica uma máscara esticada sobre o retângulo (x0, y0, sw, sh) da foto.
     * [occlusion] = 1 faz a aparição ficar inteiramente atrás das pessoas.
     */
    fun stamp(
        mask: Mask, x0: Float, y0: Float, sw: Float, sh: Float,
        blend: Blend, color: Int, strength: Float, occlusion: Float, grain: Float = 1f,
    ) {
        val kx = mask.w / sw; val ky = mask.h / sh
        val xa = max(0, floor(x0).toInt()); val xb = min(w - 1, ceil(x0 + sw).toInt())
        val ya = max(0, floor(y0).toInt()); val yb = min(h - 1, ceil(y0 + sh).toInt())
        val cr = ((color shr 16) and 255).toFloat()
        val cg = ((color shr 8) and 255).toFloat()
        val cb = (color and 255).toFloat()
        for (y in ya..yb) {
            val v = (y + 0.5f - y0) * ky - 0.5f
            for (x in xa..xb) {
                val u = (x + 0.5f - x0) * kx - 0.5f
                var a = mask.sample(u, v) * strength
                if (a < 0.003f) continue
                if (occlusion > 0f) {
                    a *= 1f - occlusion * scene.personAt(x + 0.5f, y + 0.5f)
                    if (a < 0.003f) continue
                }
                blendPixel(y * w + x, blend, cr, cg, cb, min(a, 1f), grain)
            }
        }
    }

    /**
     * Distorce a foto como ar quente/vidro ao longo das bordas da máscara:
     * uma "presença" que só se vê pela refração.
     */
    fun refract(mask: Mask, x0: Float, y0: Float, sw: Float, sh: Float, amount: Float, occlusion: Float) {
        val src = out.copy()
        val kx = mask.w / sw; val ky = mask.h / sh
        val xa = max(0, floor(x0).toInt()); val xb = min(w - 1, ceil(x0 + sw).toInt())
        val ya = max(0, floor(y0).toInt()); val yb = min(h - 1, ceil(y0 + sh).toInt())
        for (y in ya..yb) {
            val v = (y + 0.5f - y0) * ky - 0.5f
            for (x in xa..xb) {
                val u = (x + 0.5f - x0) * kx - 0.5f
                val gx = mask.sample(u + 1f, v) - mask.sample(u - 1f, v)
                val gy = mask.sample(u, v + 1f) - mask.sample(u, v - 1f)
                if (gx * gx + gy * gy < 1e-6f) continue
                var k = amount * gain
                if (occlusion > 0f) k *= 1f - occlusion * scene.personAt(x + 0.5f, y + 0.5f)
                out.px[y * w + x] = sampleImg(src, x + 0.5f + gx * k, y + 0.5f + gy * k)
            }
        }
    }

    /** Orbe: poeira/gota desfocada perto da lente, com franja colorida. */
    fun orb(cx: Float, cy: Float, r: Float, color: Int, strength: Float, noise: Noise) {
        val cr = ((color shr 16) and 255).toFloat()
        val cg = ((color shr 8) and 255).toFloat()
        val cb = (color and 255).toFloat()
        val xa = max(0, (cx - r * 1.1f).toInt()); val xb = min(w - 1, (cx + r * 1.1f).toInt())
        val ya = max(0, (cy - r * 1.1f).toInt()); val yb = min(h - 1, (cy + r * 1.1f).toInt())
        val soft = max(0.04f, 2.5f / r)
        for (y in ya..yb) for (x in xa..xb) {
            val d = sqrt((x + 0.5f - cx) * (x + 0.5f - cx) + (y + 0.5f - cy) * (y + 0.5f - cy)) / r
            if (d > 1.06f) continue
            val tex = noise.fbm((x - cx) / r * 2.5f + cx, (y - cy) / r * 2.5f + cy, 3)
            fun prof(dd: Float): Float {
                val edge = 1f - smoothstep(1f - soft, 1f, dd)
                val ring = smoothstep(0.55f, 0.98f, dd) * 0.55f
                return (0.3f + ring + (tex - 0.5f) * 0.25f) * edge
            }
            val sg = min(strength * gain, 0.95f)
            val ar = prof(d * 0.985f) * sg
            val ag = prof(d) * sg
            val ab = prof(d * 1.015f) * sg
            if (ar + ag + ab < 0.004f) continue
            val i = y * w + x
            val p = out.px[i]
            val pr = ((p shr 16) and 255).toFloat()
            val pg = ((p shr 8) and 255).toFloat()
            val pb = (p and 255).toFloat()
            val nr = pr + (255f - (255f - pr) * (255f - cr) / 255f - pr) * ar
            val ng = pg + (255f - (255f - pg) * (255f - cg) / 255f - pg) * ag
            val nb = pb + (255f - (255f - pb) * (255f - cb) / 255f - pb) * ab
            out.px[i] = rgb(clampByte(nr), clampByte(ng), clampByte(nb))
        }
    }

    /** Ponto de luz com brilho (olhos na escuridão). */
    fun glow(cx: Float, cy: Float, r: Float, color: Int, strength: Float, occlusion: Float) {
        val cr = ((color shr 16) and 255).toFloat()
        val cg = ((color shr 8) and 255).toFloat()
        val cb = (color and 255).toFloat()
        val R = r * 5f
        for (y in max(0, (cy - R).toInt())..min(h - 1, (cy + R).toInt())) {
            for (x in max(0, (cx - R).toInt())..min(w - 1, (cx + R).toInt())) {
                val dx = (x + 0.5f - cx) / r; val dy = (y + 0.5f - cy) / (r * 0.7f)
                val d = sqrt(dx * dx + dy * dy)
                val core = 1f - smoothstep(0.6f, 1.1f, d)
                val halo = (1f - smoothstep(0f, 5f, d)) * 0.45f
                var a = max(core, halo * halo) * strength
                if (occlusion > 0f) a *= 1f - occlusion * scene.personAt(x + 0.5f, y + 0.5f)
                if (a < 0.003f) continue
                // o centro tende ao branco, como uma luz forte estourando
                val white = core * 0.6f
                blendPixel(
                    y * w + x, Blend.LIGHT,
                    lerp(cr, 255f, white), lerp(cg, 255f, white), lerp(cb, 255f, white),
                    min(a, 1f), 0.5f,
                )
            }
        }
    }
}
