package br.fantasmacam.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Catálogo de assombrações. */
enum class Effect(val label: String, val needsFace: Boolean = false, val needsPerson: Boolean = false) {
    WHITE_LADY("Dama de branco"),
    SHADOW_PERSON("Vulto"),
    PEEKING("Figura espiando"),
    CHILD("Criança fantasma"),
    DOPPELGANGER("Duplo espiritual", needsPerson = true),
    FACE_BEHIND("Rosto atrás de você", needsFace = true),
    POSSESSED("Olhos possuídos", needsFace = true),
    SHADOW_HAND("Mão de sombra"),
    ORBS("Orbes"),
    ECTOPLASM("Ectoplasma"),
    SPIRIT_LIGHT("Luz espiritual"),
    PRESENCE("Presença invisível"),
    DARK_FACE("Rosto na escuridão"),
    EYES("Olhos no escuro"),
}

object HauntEngine {

    fun available(scene: Scene): List<Effect> = Effect.entries.filter {
        (!it.needsFace || scene.faces.isNotEmpty()) &&
            (!it.needsPerson || scene.personBox != null) &&
            (it != Effect.POSSESSED || scene.faces.any { f -> f.eyesOpen })
    }

    /**
     * Gera a foto assombrada. Com [keepColors] a foto continua exatamente a mesma,
     * só com a aparição misturada; sem ele, ganha também um tom frio de filme antigo.
     */
    fun render(scene: Scene, effect: Effect, keepColors: Boolean, seed: Int, intensity: Float = 1f): Img {
        val out = scene.img.copy()
        val comp = Compositor(scene, out, seed, intensity)
        val rnd = Random(seed)
        val fx = Fx(scene, comp, rnd, Noise(seed))
        when (effect) {
            Effect.WHITE_LADY -> fx.whiteLady()
            Effect.SHADOW_PERSON -> fx.shadowPerson()
            Effect.PEEKING -> fx.peeking()
            Effect.CHILD -> fx.child()
            Effect.DOPPELGANGER -> fx.doppelganger()
            Effect.FACE_BEHIND -> fx.faceBehind()
            Effect.POSSESSED -> fx.possessed()
            Effect.SHADOW_HAND -> fx.shadowHand()
            Effect.ORBS -> fx.orbs()
            Effect.ECTOPLASM -> fx.ectoplasm()
            Effect.SPIRIT_LIGHT -> fx.spiritLight()
            Effect.PRESENCE -> fx.presence()
            Effect.DARK_FACE -> fx.darkFace()
            Effect.EYES -> fx.eyes()
        }
        if (!keepColors) oldFilm(out, Random(seed + 1))
        return out
    }

    /** Estilo opcional: tons frios, menos saturação, vinheta e granulado. */
    private fun oldFilm(img: Img, rnd: Random) {
        val cx = img.w / 2f; val cy = img.h / 2f
        val maxD = sqrt(cx * cx + cy * cy)
        val fr = FastRandom(rnd.nextInt())
        for (y in 0 until img.h) for (x in 0 until img.w) {
            val i = y * img.w + x
            val p = img.px[i]
            var r = ((p shr 16) and 255).toFloat()
            var g = ((p shr 8) and 255).toFloat()
            var b = (p and 255).toFloat()
            val l = 0.299f * r + 0.587f * g + 0.114f * b
            r = lerp(l, r, 0.4f) * 0.84f - 10f
            g = lerp(l, g, 0.4f) * 0.91f - 7f
            b = lerp(l, b, 0.4f) * 1.03f
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / maxD
            val v = 1f - smoothstep(0.45f, 1.05f, d) * 0.7f
            val n = fr.gauss() * 6f
            img.px[i] = rgb(clampByte(r * v + n), clampByte(g * v + n), clampByte(b * v + n))
        }
    }
}

/** Uma figura desenhada numa máscara: [unit] pixels da máscara = altura da figura. */
class Figure(val mask: Mask, val unit: Float, val ox: Float, val oy: Float, val headX: Float)

class Place(val cx: Float, val top: Float, val height: Float)

private class Fx(val scene: Scene, val comp: Compositor, val rnd: Random, val noise: Noise) {
    val w = scene.w.toFloat()
    val h = scene.h.toFloat()
    val minWH = min(w, h)

    fun Random.f(a: Float, b: Float) = a + nextFloat() * (b - a)

    // ------------------------------------------------------------ cores da cena

    /** Cor de aparição clara, puxada para a luz da própria foto. */
    fun ghostColor(): Int {
        val m = max(1f, max(scene.avgR, max(scene.avgG, scene.avgB)))
        val r = lerp(228f, 255f * scene.avgR / m, 0.3f)
        val g = lerp(236f, 255f * scene.avgG / m, 0.3f)
        val b = lerp(250f, 255f * scene.avgB / m, 0.3f)
        return rgb(clampByte(r), clampByte(g), clampByte(b))
    }

    /** Cor de sombra (quase preta) com o tom da própria cena. */
    fun shadowColor(depth: Float = 0.1f): Int {
        val m = max(1f, scene.avgLuma)
        return rgb(
            clampByte(255f * depth * (0.7f + 0.3f * scene.avgR / m)),
            clampByte(255f * depth * (0.7f + 0.3f * scene.avgG / m)),
            clampByte(255f * depth * (0.7f + 0.3f * scene.avgB / m)),
        )
    }

    // ------------------------------------------------------------ silhuetas

    private val legsLeft = floatArrayOf(
        -0.035f, 0.165f, -0.06f, 0.2f, -0.14f, 0.215f, -0.185f, 0.255f, -0.2f, 0.34f,
        -0.21f, 0.45f, -0.215f, 0.555f, -0.19f, 0.57f, -0.175f, 0.46f, -0.16f, 0.37f,
        -0.155f, 0.46f, -0.15f, 0.58f, -0.14f, 0.78f, -0.125f, 1.0f, -0.035f, 1.0f,
        -0.02f, 0.7f, 0f, 0.62f,
    )
    private val robeLeft = floatArrayOf(
        -0.035f, 0.165f, -0.06f, 0.2f, -0.14f, 0.215f, -0.185f, 0.255f, -0.2f, 0.34f,
        -0.215f, 0.45f, -0.225f, 0.56f, -0.2f, 0.575f, -0.18f, 0.47f, -0.165f, 0.38f,
        -0.17f, 0.5f, -0.19f, 0.7f, -0.23f, 0.9f, -0.25f, 1.0f, -0.19f, 0.965f,
        -0.13f, 1.0f, -0.065f, 0.96f, 0f, 1.0f,
    )

    /**
     * Silhueta humana suave, com bordas corroídas por ruído e o pé desaparecendo.
     * [wispy] deixa a figura esfiapada, como fumaça.
     */
    fun silhouette(robe: Boolean, wispy: Boolean, child: Boolean = false, res: Int = 380): Figure {
        val unit = res * 0.9f
        val mw = (res * 0.62f).toInt()
        val m = Mask(mw, res)
        val ox = mw / 2f
        val oy = res * 0.05f
        val pts = if (robe) robeLeft else legsLeft
        val n = pts.size / 2
        val widthK = if (child) 1.0f else rnd.f(0.76f, 0.88f)
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        val jl = FloatArray(n) { rnd.f(-0.007f, 0.007f) }
        val jr = FloatArray(n) { rnd.f(-0.007f, 0.007f) }
        val headDx = rnd.f(-0.012f, 0.012f)
        for (i in 0 until n) {
            xs += ox + (pts[2 * i] * widthK + jl[i]) * unit
            ys += oy + (pts[2 * i + 1] + jl[i] * 0.5f) * unit
        }
        for (i in n - 1 downTo 0) {
            if (pts[2 * i] == 0f) continue
            xs += ox + (-pts[2 * i] * widthK + jr[i]) * unit
            ys += oy + (pts[2 * i + 1] + jr[i] * 0.5f) * unit
        }
        val (sx, sy) = chaikin(xs.toFloatArray(), ys.toFloatArray(), 3)
        m.fillPolygon(sx, sy)
        val headK = if (child) 1.3f else 1f
        val headCx = ox + headDx * unit
        m.fillEllipse(headCx, oy + (0.0925f + (headK - 1f) * 0.02f) * unit, 0.052f * headK * unit, 0.083f * headK * unit, rnd.f(-0.15f, 0.15f))
        // pescoço
        m.fillCapsule(headCx, oy + 0.15f * unit, ox, oy + 0.21f * unit, 0.03f * unit)

        m.blur(max(1, res / 140))
        val ns = 1f / (res * 0.05f)
        m.map { x, y, v ->
            if (v <= 0f) 0f else {
                var a = smoothstep(0.12f, 0.62f, v * (0.8f + 0.4f * noise.fbm(x * ns, y * ns)))
                val yu = (y - oy) / unit
                a *= 1f - smoothstep(0.6f, 1.02f, yu) * 0.9f
                if (wispy) {
                    // a parte de baixo vira fumaça; cabeça e tronco continuam visíveis
                    val wisp = 0.55f + 0.45f * smoothstep(0.35f, 0.62f, noise.fbm(x * ns * 1.4f + 40f, y * ns * 0.3f))
                    a *= lerp(1f, wisp, smoothstep(0.25f, 0.8f, yu))
                    a *= 1f - 0.15f * smoothstep(0.3f, 0.9f, yu)
                }
                a
            }
        }
        m.blurVertical(max(1, res / 110))
        m.blur(1, 1)
        return Figure(m, unit, ox, oy, headDx)
    }

    fun stampFigure(fig: Figure, pl: Place, blend: Blend, color: Int, strength: Float, occlusion: Float, mask: Mask = fig.mask) {
        val k = pl.height / fig.unit
        comp.stamp(mask, pl.cx - fig.ox * k, pl.top - fig.oy * k, mask.w * k, mask.h * k, blend, color, strength, occlusion)
    }

    fun refractFigure(fig: Figure, pl: Place, amount: Float, occlusion: Float) {
        val k = pl.height / fig.unit
        comp.refract(fig.mask, pl.cx - fig.ox * k, pl.top - fig.oy * k, fig.mask.w * k, fig.mask.h * k, amount / k, occlusion)
    }

    /**
     * Aparição luminosa: refração do ar, brilho difuso em volta (aura),
     * corpo como névoa clara e um núcleo mais luminoso.
     */
    fun ghostly(fig: Figure, pl: Place, strength: Float) {
        refractFigure(fig, pl, pl.height * 0.007f, 1f)
        val aura = Mask(fig.mask.w, fig.mask.h)
        System.arraycopy(fig.mask.a, 0, aura.a, 0, aura.a.size)
        aura.blur(max(2, fig.mask.h / 45))
        aura.fadeBorder(6f)
        val col = ghostColor()
        stampFigure(fig, pl, Blend.LIGHT, col, strength * 0.4f, 1f, aura)
        stampFigure(fig, pl, Blend.HAZE, col, strength, 1f)
        val core = Mask(fig.mask.w, fig.mask.h)
        for (i in core.a.indices) core.a[i] = smoothstep(0.45f, 1f, fig.mask.a[i])
        stampFigure(fig, pl, Blend.LIGHT, col, strength * 0.35f, 1f, core)
    }

    /** Escolhe onde a figura fica: no mesmo chão das pessoas e, se possível, num espaço livre. */
    fun place(peek: Boolean, scale: Float = 1f): Place {
        val pb = scene.personBox
        var height: Float
        val bottom: Float
        if (pb != null && pb.height < 0.75f * h && pb.bottom > 0.45f * h) {
            height = pb.height * rnd.f(0.9f, 1.04f) * scale
            bottom = pb.bottom + rnd.f(-0.02f, 0.012f) * h
        } else if (pb != null) {
            // pessoa em primeiro plano (selfie): a figura fica no fundo, menor
            height = h * rnd.f(0.42f, 0.62f) * scale
            bottom = h * rnd.f(0.82f, 0.98f)
        } else {
            height = h * rnd.f(0.36f, 0.58f) * scale
            bottom = h * rnd.f(0.86f, 1.0f)
        }
        height = min(height, h * 1.05f)
        val figW = height * 0.3f
        val boxes = scene.personBoxes.filter { it.height < 0.95f * h }
        val cx: Float = if (peek && boxes.isNotEmpty()) {
            // escolhe um lado de alguém onde caiba a figura espiando
            val options = ArrayList<Float>()
            for (b in boxes) {
                if (b.left > figW * 0.5f) options += b.left - figW * rnd.f(0.25f, 0.45f)
                if (b.right < w - figW * 0.5f) options += b.right + figW * rnd.f(0.25f, 0.45f)
            }
            // fica com a opção menos tapada (só uma parte da figura deve sumir atrás da pessoa)
            options.minByOrNull { c ->
                var cov = 0f
                for (iy in 0..4) for (ix in -2..2) cov += scene.personAt(c + ix * figW * 0.2f, bottom - height * (0.15f + iy * 0.18f))
                cov + rnd.f(0f, 2f)
            } ?: (w * rnd.f(0.15f, 0.85f))
        } else if (peek) {
            if (rnd.nextBoolean()) figW * rnd.f(0.15f, 0.35f) else w - figW * rnd.f(0.15f, 0.35f)
        } else {
            var best = w / 2; var bestScore = Float.MAX_VALUE
            repeat(24) {
                val c = w * rnd.f(0.1f, 0.9f)
                var s = 0f
                for (iy in 0..4) for (ix in -3..3) s += scene.personAt(c + ix * figW * 0.17f, bottom - height * (0.15f + iy * 0.18f))
                // evita ficar atrás de alguém (caixa de cada pessoa) e o centro exato
                for (b in scene.personBoxes) {
                    val ov = min(c + figW * 0.6f, b.right) - max(c - figW * 0.6f, b.left)
                    if (ov > 0f && b.bottom > bottom - height && b.top < bottom) s += 12f * ov / figW
                }
                s += rnd.f(0f, 1.2f) + if (kotlin.math.abs(c - w / 2) < w * 0.12f) 1.5f else 0f
                if (s < bestScore) { bestScore = s; best = c }
            }
            best
        }
        return Place(cx, bottom - height, height)
    }

    // ------------------------------------------------------------ efeitos

    fun whiteLady() {
        val pl = place(peek = rnd.nextFloat() < 0.15f)
        val fig = silhouette(robe = true, wispy = true)
        val lum = scene.lumaAt(pl.cx, pl.top + pl.height * 0.4f) / 255f
        ghostly(fig, pl, rnd.f(0.74f, 0.84f) + 0.1f * lum)

        // cabelo comprido caindo sobre o rosto
        val hair = Mask(fig.mask.w, fig.mask.h)
        val hx = fig.ox + fig.headX * fig.unit
        hair.fillEllipse(hx, fig.oy + 0.085f * fig.unit, 0.052f * fig.unit, 0.07f * fig.unit)
        hair.fillCapsule(hx, fig.oy + 0.1f * fig.unit, hx, fig.oy + 0.3f * fig.unit, 0.048f * fig.unit, 0.068f * fig.unit)
        hair.blur(2)
        val ns = 1f / (fig.unit * 0.012f)
        hair.map { x, y, v -> v * (0.45f + 0.55f * noise.fbm(x * ns, y * ns * 0.08f)) * (1f - smoothstep(0.2f, 0.32f, (y - fig.oy) / fig.unit)) }
        stampFigure(fig, pl, Blend.SHADOW, shadowColor(0.1f), rnd.f(0.6f, 0.75f), 1f, hair)
    }

    fun shadowPerson() {
        val pl = place(peek = rnd.nextFloat() < 0.25f)
        val fig = silhouette(robe = rnd.nextFloat() < 0.2f, wispy = false)
        stampFigure(fig, pl, Blend.SHADOW, shadowColor(0.06f), rnd.f(0.8f, 0.92f), 1f)
        if (rnd.nextFloat() < 0.3f) figureEyes(fig, pl)
    }

    fun peeking() {
        val pl = place(peek = true)
        val fig = silhouette(robe = rnd.nextFloat() < 0.4f, wispy = rnd.nextBoolean())
        if (rnd.nextBoolean()) {
            stampFigure(fig, pl, Blend.SHADOW, shadowColor(0.06f), rnd.f(0.78f, 0.9f), 1f)
            if (rnd.nextFloat() < 0.4f) figureEyes(fig, pl)
        } else {
            ghostly(fig, pl, rnd.f(0.72f, 0.85f))
        }
    }

    fun child() {
        val pl = place(peek = rnd.nextFloat() < 0.5f, scale = rnd.f(0.5f, 0.62f))
        val fig = silhouette(robe = true, wispy = rnd.nextBoolean(), child = true)
        if (rnd.nextFloat() < 0.55f) {
            ghostly(fig, pl, rnd.f(0.72f, 0.85f))
        } else {
            stampFigure(fig, pl, Blend.SHADOW, shadowColor(0.06f), rnd.f(0.76f, 0.9f), 1f)
        }
    }

    private fun figureEyes(fig: Figure, pl: Place) {
        val red = rnd.nextFloat() < 0.6f
        val col = if (red) rgb(255, 50, 35) else rgb(220, 235, 255)
        val ex = pl.cx + fig.headX * pl.height
        val ey = pl.top + 0.085f * pl.height
        val r = max(1.2f, pl.height * 0.0045f)
        comp.glow(ex - pl.height * 0.018f, ey, r, col, 0.9f, 1f)
        comp.glow(ex + pl.height * 0.018f, ey, r, col, 0.9f, 1f)
    }

    /** Cópia translúcida da própria pessoa, deslocada para o lado — como dupla exposição. */
    fun doppelganger() {
        val pb = scene.personBox ?: return shadowPerson()
        var dx = pb.width * 0.35f
        var bestScore = Float.MAX_VALUE
        repeat(16) {
            val cand = (if (rnd.nextBoolean()) 1f else -1f) * pb.width * rnd.f(0.25f, 1.1f)
            var sc = 0f; var cnt = 0
            for (iy in 1..6) for (ix in 0..6) {
                val sx = pb.left + pb.width * ix / 6f; val sy = pb.top + pb.height * iy / 7f
                val m = scene.personAt(sx, sy)
                if (m < 0.5f) continue
                cnt++
                val tx = sx + cand
                sc += if (tx < 0f || tx > w) 0.6f else scene.personAt(tx, sy)
            }
            sc = sc / max(1, cnt) + kotlin.math.abs(cand) / w * 0.3f + rnd.f(0f, 0.08f)
            if (sc < bestScore) { bestScore = sc; dx = cand }
        }
        val dy = -pb.height * rnd.f(0f, 0.035f)
        val scale = rnd.f(0.97f, 1.04f)
        val strength = rnd.f(0.52f, 0.66f)
        val pcx = pb.cx; val pBottom = pb.bottom
        val x0 = max(0, (pb.left + dx - pb.width * 0.1f).toInt()); val x1 = min(scene.w - 1, (pb.right + dx + pb.width * 0.1f).toInt())
        val y0 = max(0, (pb.top + dy - pb.height * 0.06f).toInt()); val y1 = min(scene.h - 1, (pb.bottom + dy).toInt())
        val ns = 1f / (pb.height * 0.06f)
        for (y in y0..y1) for (x in x0..x1) {
            val sx = pcx + (x + 0.5f - dx - pcx) / scale
            val sy = pBottom + (y + 0.5f - dy - pBottom) / scale
            val m = scene.personAt(sx, sy)
            if (m < 0.02f) continue
            val yu = (sy - pb.top) / pb.height
            var a = m * strength * (1f - smoothstep(0.5f, 1.0f, yu) * 0.9f)
            a *= 1f - scene.personAt(x + 0.5f, y + 0.5f)
            a *= 0.7f + 0.3f * noise.fbm(x * ns, y * ns * 0.4f)
            if (a < 0.003f) continue
            val c = ghostPixel(sx, sy, 0.5f, 0.8f, 26f)
            comp.blendPixel(y * scene.w + x, Blend.NORMAL, c[0], c[1], c[2], a, 1f)
        }
    }

    /** Cor da foto num ponto, desbotada e pálida (para cópias espirituais). */
    private fun ghostPixel(sx: Float, sy: Float, blurMix: Float, desat: Float, lift: Float): FloatArray {
        val sharp = sampleImg(scene.img, sx, sy)
        val soft = sampleImg(scene.smallBlur, sx * scene.smallScale, sy * scene.smallScale)
        var r = lerp(((sharp shr 16) and 255).toFloat(), ((soft shr 16) and 255).toFloat(), blurMix)
        var g = lerp(((sharp shr 8) and 255).toFloat(), ((soft shr 8) and 255).toFloat(), blurMix)
        var b = lerp((sharp and 255).toFloat(), (soft and 255).toFloat(), blurMix)
        val l = 0.299f * r + 0.587f * g + 0.114f * b
        r = lerp(r, l, desat); g = lerp(g, l, desat); b = lerp(b, l, desat)
        val k = 1f - lift / 255f
        return floatArrayOf(r * k + lift, g * k + lift + 2f, b * k + lift + 8f)
    }

    private fun eyesOf(f: Face): Pair<Pt, Pt> {
        val l = f.leftEye ?: Pt(f.cx - f.width * 0.2f, f.top + f.height * 0.4f)
        val r = f.rightEye ?: Pt(f.cx + f.width * 0.2f, f.top + f.height * 0.4f)
        return l to r
    }

    /** O rosto de alguém da foto aparece de novo, pálido e de olhos vazios, atrás do ombro. */
    fun faceBehind() {
        val f = scene.faces.maxByOrNull { it.width } ?: return shadowPerson()
        val (le, re) = eyesOf(f)
        val dir = if (rnd.nextFloat() < 0.75f) (if (f.cx < w / 2) 1f else -1f) else (if (rnd.nextBoolean()) 1f else -1f)
        val s = rnd.f(0.85f, 1.0f)
        val tcx = f.cx + dir * f.width * rnd.f(0.8f, 1.15f)
        val tcy = f.cy - f.height * rnd.f(0.05f, 0.3f)
        val rx = f.width * 0.6f * s; val ry = f.height * 0.8f * s
        val strength = rnd.f(0.62f, 0.76f)
        val eyeR = f.width * 0.11f
        val ns = 1f / (f.width * 0.15f)
        for (y in max(0, (tcy - ry).toInt())..min(scene.h - 1, (tcy + ry).toInt())) {
            for (x in max(0, (tcx - rx).toInt())..min(scene.w - 1, (tcx + rx).toInt())) {
                val lx = (x + 0.5f - tcx) / s; val ly = (y + 0.5f - tcy) / s
                val e = sqrt((lx / (f.width * 0.52f)) * (lx / (f.width * 0.52f)) + (ly / (f.height * 0.68f)) * (ly / (f.height * 0.68f)))
                var a = (1f - smoothstep(0.4f, 1f, e)) * strength
                a *= 1f - scene.personAt(x + 0.5f, y + 0.5f)
                a *= 0.75f + 0.25f * noise.fbm(x * ns, y * ns)
                if (a < 0.003f) continue
                val sx = f.cx + lx; val sy = f.cy + ly
                val c = ghostPixel(sx, sy, 0.3f, 0.85f, 45f)
                val dark = max(
                    1f - smoothstep(0.45f, 1f, dist(sx, sy, le.x, le.y) / eyeR),
                    1f - smoothstep(0.45f, 1f, dist(sx, sy, re.x, re.y) / eyeR),
                )
                val k = 1f - 0.88f * dark
                comp.blendPixel(y * scene.w + x, Blend.NORMAL, c[0] * k, c[1] * k, c[2] * k, a, 1f)
            }
        }
    }

    /** Olhos totalmente pretos nas pessoas da foto, mantendo o brilho natural do olho. */
    fun possessed() {
        val faces = scene.faces.filter { it.eyesOpen }.ifEmpty { scene.faces }
        for (f in faces) {
            val (le, re) = eyesOf(f)
            val ew = max(2f, f.width * 0.085f)
            val eh = ew * 0.5f
            val ang = (f.roll * PI / 180f).toFloat()
            val ca = cos(-ang); val sa = sin(-ang)
            for (eye in listOf(le, re)) {
                val R = ew * 2.2f
                for (y in max(0, (eye.y - R).toInt())..min(scene.h - 1, (eye.y + R).toInt())) {
                    for (x in max(0, (eye.x - R).toInt())..min(scene.w - 1, (eye.x + R).toInt())) {
                        val dx = x + 0.5f - eye.x; val dy = y + 0.5f - eye.y
                        val lx = dx * ca - dy * sa; val ly = dx * sa + dy * ca
                        val d = sqrt((lx / ew) * (lx / ew) + (ly / eh) * (ly / eh))
                        val core = 1f - smoothstep(0.82f, 1.12f, d)
                        val ring = (1f - smoothstep(1f, 2.1f, d)) * 0.3f
                        if (core <= 0f && ring <= 0f) continue
                        val i = y * scene.w + x
                        val spec = smoothstep(200f, 245f, luma(comp.out.px[i])) * 0.75f
                        val amt = max(core * 0.97f * (1f - spec), ring)
                        comp.blendPixel(i, Blend.SHADOW, 12f, 9f, 11f, amt, 0.6f)
                    }
                }
                // reflexo de luz no olho preto, como num olho úmido de verdade
                comp.glow(eye.x - ew * 0.25f, eye.y - eh * 0.3f, max(0.8f, ew * 0.1f), rgb(255, 255, 255), 0.55f, 0f)
            }
        }
    }

    /** Sombra de uma mão de dedos longos no ombro de alguém ou entrando pela borda. */
    fun shadowHand() {
        val res = 256
        val m = Mask(res, res)
        val f = scene.faces.maxByOrNull { it.width }
        val angle: Float
        val cx: Float; val cy: Float; val size: Float
        if (f != null && rnd.nextFloat() < 0.8f) {
            // ombro mais claro: a sombra aparece melhor
            val ly = f.bottom + f.height * 0.5f
            val lumL = scene.lumaAt(f.cx - f.width * 0.9f, ly); val lumR = scene.lumaAt(f.cx + f.width * 0.9f, ly)
            val dir = if (rnd.nextFloat() < 0.75f) (if (lumR > lumL) 1f else -1f) else (if (rnd.nextBoolean()) 1f else -1f)
            cx = f.cx + dir * f.width * rnd.f(0.75f, 1.0f)
            cy = f.bottom + f.height * rnd.f(0.35f, 0.65f)
            size = f.height * rnd.f(2.0f, 2.4f)
            angle = (PI + dir * rnd.f(0.1f, 0.4f)).toFloat()
        } else {
            val left = rnd.nextBoolean()
            cx = if (left) w * rnd.f(0.02f, 0.1f) else w * rnd.f(0.9f, 0.98f)
            cy = h * rnd.f(0.3f, 0.7f)
            size = minWH * rnd.f(0.45f, 0.6f)
            angle = ((if (left) PI / 2 else -PI / 2) + rnd.f(-0.35f, 0.35f)).toFloat()
        }
        val c = 128f
        val ca = cos(angle); val sa = sin(angle)
        // dedos apontam para cima (-y) antes de girar
        fun tx(x: Float, y: Float) = c + (x - c) * ca - (y - c) * sa
        fun ty(x: Float, y: Float) = c + (x - c) * sa + (y - c) * ca
        fun capsule(x1: Float, y1: Float, x2: Float, y2: Float, r1: Float, r2: Float) =
            m.fillCapsule(tx(x1, y1), ty(x1, y1), tx(x2, y2), ty(x2, y2), r1, r2)
        m.fillEllipse(tx(c, 168f), ty(c, 168f), 36f, 44f, angle)
        capsule(c, 190f, c + rnd.f(-6f, 6f), 300f, 26f, 30f) // antebraço
        val baseX = floatArrayOf(-26f, -9f, 8f, 25f)
        val len = floatArrayOf(72f, 90f, 94f, 78f)
        val curl = rnd.f(-0.05f, 0.25f)
        for (i in 0..3) {
            val bx = c + baseX[i]; val by = 136f
            val l = len[i] * rnd.f(1.0f, 1.18f)
            val spread = (i - 1.5f) * rnd.f(0.05f, 0.12f)
            val kx = bx + sin(spread) * l * 0.55f; val ky = by - cos(spread) * l * 0.55f
            val a2 = spread + curl * (if (i < 2) -1f else 1f) * 0.5f
            val ex = kx + sin(a2) * l * 0.45f; val ey = ky - cos(a2) * l * 0.45f
            capsule(bx, by, kx, ky, 9.5f, 8f)
            capsule(kx, ky, ex, ey, 8f, 5.5f)
        }
        capsule(c - 32f, 172f, c - 64f, 128f, 11f, 8f)
        capsule(c - 64f, 128f, c - 78f, 102f, 8f, 6f)
        m.blur(3)
        val ns = 1f / 30f
        m.map { x, y, v -> v * (0.85f + 0.15f * noise.fbm(x * ns, y * ns)) }
        m.fadeBorder(40f)
        val x0 = cx - size / 2; val y0 = cy - size / 2
        comp.stamp(m, x0, y0, size, size, Blend.SHADOW, shadowColor(0.08f), rnd.f(0.8f, 0.9f), 0f)
    }

    fun orbs() {
        val n = 3 + rnd.nextInt(6)
        repeat(n) { i ->
            val big = i < 2
            val r = minWH * (if (big) rnd.f(0.03f, 0.075f) else rnd.f(0.008f, 0.025f))
            val x = w * rnd.f(0.05f, 0.95f); val y = h * rnd.f(0.08f, 0.85f)
            val lum = scene.lumaAt(x, y) / 255f
            val col = when (rnd.nextInt(4)) {
                0 -> rgb(255, 238, 215)
                1 -> rgb(215, 230, 255)
                else -> rgb(245, 245, 245)
            }
            comp.orb(x, y, r, col, rnd.f(0.4f, 0.65f) * (1.3f - 0.6f * lum), noise)
        }
    }

    fun ectoplasm() {
        val pb = scene.personBox
        val rw: Float; val rh: Float; val rx: Float; val ry: Float
        if (pb != null && rnd.nextFloat() < 0.7f) {
            rw = min(w, pb.width * rnd.f(1.1f, 1.6f)); rh = min(h, pb.height * rnd.f(0.85f, 1.15f))
            rx = pb.cx - rw / 2 + rnd.f(-0.2f, 0.2f) * pb.width; ry = pb.top - rh * 0.1f
        } else {
            rw = w * rnd.f(0.35f, 0.6f); rh = h * rnd.f(0.45f, 0.75f)
            rx = rnd.f(0f, w - rw); ry = rnd.f(0f, h - rh)
        }
        val mw = 260; val mh = max(60, (260 * rh / rw).toInt().coerceAtMost(520))
        val m = Mask(mw, mh)
        val s1 = rnd.f(3.5f, 5.5f)
        val sigX = rnd.f(0.16f, 0.24f); val sigY = rnd.f(0.22f, 0.32f)
        m.map { x, y, _ ->
            val u = x / mw.toFloat(); val v = y / mh.toFloat()
            val q = noise.fbm(u * s1, v * s1 * 0.6f)
            val n = noise.fbm(u * s1 * 1.3f + q * 2.6f + 7f, v * s1 * 0.5f + q * 1.6f, 5)
            val env = exp(-((u - 0.5f) * (u - 0.5f) / (2 * sigX * sigX) + (v - 0.55f) * (v - 0.55f) / (2 * sigY * sigY)))
            // filamentos (cristas do ruído) + nuvens: aspecto de fumaça
            val ridge = 1f - kotlin.math.abs(n - 0.5f) * 2f
            val r2 = ridge * ridge; val filament = r2 * r2 * r2
            (0.55f * smoothstep(0.47f, 0.6f, n) + 0.85f * filament) * env
        }
        m.blur(2, 2)
        m.blurVertical(3, 1)
        m.fadeBorder(12f)
        // contraste: partes densas bem visíveis, resto quase transparente
        val mx = max(1e-4f, m.a.max())
        for (i in m.a.indices) m.a[i] = smoothstep(0.12f, 0.85f, m.a[i] / mx)
        val col = ghostColor()
        comp.stamp(m, rx, ry, rw, rh, Blend.HAZE, col, rnd.f(0.8f, 0.92f), 0.5f)
        comp.stamp(m, rx, ry, rw, rh, Blend.LIGHT, col, rnd.f(0.3f, 0.4f), 0.5f)
    }

    fun spiritLight() {
        val mw = min(480, scene.w / 3).coerceAtLeast(64)
        val mh = (mw * h / w).toInt().coerceAtLeast(64)
        val core = Mask(mw, mh)
        val ribbons = 1 + rnd.nextInt(2)
        repeat(ribbons) {
            val p0x = rnd.f(-0.1f, 0.5f) * mw; val p0y = rnd.f(0.1f, 0.9f) * mh
            val p3x = rnd.f(0.5f, 1.1f) * mw; val p3y = rnd.f(0.1f, 0.9f) * mh
            val p1x = rnd.f(0f, 1f) * mw; val p1y = rnd.f(-0.2f, 1.2f) * mh
            val p2x = rnd.f(0f, 1f) * mw; val p2y = rnd.f(-0.2f, 1.2f) * mh
            val width = mw * rnd.f(0.004f, 0.012f)
            var lx = p0x; var ly = p0y
            val steps = 160
            for (i in 1..steps) {
                val t = i / steps.toFloat(); val u = 1 - t
                val x = u * u * u * p0x + 3 * u * u * t * p1x + 3 * u * t * t * p2x + t * t * t * p3x
                val y = u * u * u * p0y + 3 * u * u * t * p1y + 3 * u * t * t * p2y + t * t * t * p3y
                val r = width * (0.4f + 0.6f * sin(t * PI.toFloat())) * (0.8f + 0.4f * noise.value(t * 8f, 3f))
                core.fillCapsule(lx, ly, x, y, r, r, 0.6f + 0.4f * sin(t * PI.toFloat()))
                lx = x; ly = y
            }
        }
        val glow = Mask(mw, mh)
        System.arraycopy(core.a, 0, glow.a, 0, core.a.size)
        glow.blur(max(2, mw / 70))
        core.blur(1, 2)
        for (i in core.a.indices) core.a[i] = min(1f, max(core.a[i], glow.a[i] * 1.6f))
        val col = when (rnd.nextInt(3)) { 0 -> rgb(255, 225, 180); 1 -> rgb(200, 225, 255); else -> rgb(255, 250, 240) }
        comp.stamp(core, 0f, 0f, w, h, Blend.LIGHT, col, rnd.f(0.65f, 0.9f), if (rnd.nextBoolean()) 1f else 0f, 0.6f)
    }

    fun presence() {
        val pl = place(peek = false)
        val fig = silhouette(robe = false, wispy = false)
        refractFigure(fig, pl, pl.height * 0.03f, 1f)
        stampFigure(fig, pl, Blend.HAZE, ghostColor(), 0.2f, 1f)
    }

    /** Rosto pálido surgindo da parte mais escura da foto. */
    fun darkFace() {
        val sm = scene.small
        val win = max(6, (min(sm.w, sm.h) * rnd.f(0.22f, 0.32f)).toInt())
        var best = Float.MAX_VALUE; var bx = 0; var by = 0
        val step = max(1, win / 4)
        var y = 0
        while (y + win <= sm.h) {
            var x = 0
            while (x + win <= sm.w) {
                var s = 0f; var cnt = 0
                var yy = y
                while (yy < y + win) {
                    var xx = x
                    while (xx < x + win) { s += luma(sm.px[yy * sm.w + xx]); cnt++; xx += 2 }
                    yy += 2
                }
                s /= cnt
                val fx = (x + win / 2f) / scene.smallScale; val fy = (y + win / 2f) / scene.smallScale
                s += scene.personAt(fx, fy) * 200f + rnd.f(0f, 12f)
                if (s < best) { best = s; bx = x; by = y }
                x += step
            }
            y += step
        }
        val size = win / scene.smallScale
        val x0 = bx / scene.smallScale; val y0 = by / scene.smallScale
        val fw = 200; val fh = 260
        val skin = Mask(fw, fh)
        skin.fillEllipse(100f, 125f, 60f, 88f)
        skin.blur(5)
        val ns = 1f / 22f
        skin.map { x, yy, v -> v * (0.4f + 0.6f * noise.fbm(x * ns, yy * ns)) * (1f - smoothstep(0.6f, 1f, yy / fh.toFloat())) }
        val holes = Mask(fw, fh)
        // órbitas fundas (mais largas que altas) e boca entreaberta, sem contornos
        holes.fillEllipse(77f, 114f, 17f, 12f, 0.12f)
        holes.fillEllipse(123f, 114f, 17f, 12f, -0.12f)
        holes.fillEllipse(100f, 188f, 10f, 14f, 0f, 0.75f)
        holes.fillEllipse(100f, 152f, 7f, 6f, 0f, 0.35f)
        holes.blur(5)
        holes.map { x, yy, v -> v * (0.6f + 0.4f * noise.fbm(x * ns * 1.5f, yy * ns * 1.5f)) }
        val sh = size * fh / fw
        val lum = best / 255f
        comp.stamp(skin, x0, y0, size, sh, Blend.LIGHT, ghostColor(), rnd.f(0.34f, 0.44f) + 0.15f * lum, 1f)
        comp.stamp(holes, x0, y0, size, sh, Blend.SHADOW, shadowColor(0.05f), rnd.f(0.6f, 0.72f), 1f)
    }

    fun eyes() {
        val pairs = 1 + rnd.nextInt(3)
        repeat(pairs) {
            // procura um ponto escuro, sem pessoas
            var bx = w / 2; var byy = h / 2; var best = Float.MAX_VALUE
            repeat(30) {
                val x = w * rnd.f(0.08f, 0.92f); val y = h * rnd.f(0.12f, 0.75f)
                val s = scene.lumaAt(x, y) + scene.personAt(x, y) * 300f + rnd.f(0f, 25f)
                if (s < best) { best = s; bx = x; byy = y }
            }
            val e = minWH * rnd.f(0.005f, 0.012f)
            val red = rnd.nextFloat() < 0.55f
            val col = if (red) rgb(255, 45, 30) else if (rnd.nextBoolean()) rgb(255, 235, 160) else rgb(220, 240, 255)
            val gap = e * rnd.f(2.6f, 3.4f)
            comp.glow(bx - gap, byy, e, col, rnd.f(0.75f, 0.95f), 1f)
            comp.glow(bx + gap, byy, e, col, rnd.f(0.75f, 0.95f), 1f)
        }
    }
}
