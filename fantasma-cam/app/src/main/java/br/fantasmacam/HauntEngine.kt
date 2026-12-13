package br.fantasmacam

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** O que apareceu na foto. */
enum class Apparition(val label: String) {
    GHOST("um espírito"),
    SHADOW("um vulto"),
    FACE("um rosto"),
    EYES("olhos na escuridão"),
}

/**
 * Desenha a assombração por cima da foto. Tudo é gerado por código
 * (sem imagens externas): cada foto sai diferente.
 */
object HauntEngine {

    fun haunt(src: Bitmap, rnd: Random = Random.Default, avoid: Apparition? = null): Pair<Bitmap, Apparition> {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)

        // 1) Foto mais fria, escura e dessaturada
        c.drawBitmap(src, 0f, 0f, gradePaint())

        // 2) A aparição
        val options = Apparition.entries.filter { it != avoid }
        val kind = options[rnd.nextInt(options.size)]
        when (kind) {
            Apparition.GHOST -> drawGhost(c, w, h, rnd)
            Apparition.SHADOW -> drawShadowFigure(c, w, h, rnd)
            Apparition.FACE -> drawFace(c, w, h, rnd)
            Apparition.EYES -> drawEyes(c, w, h, rnd, 1 + rnd.nextInt(3))
        }
        if (kind != Apparition.EYES && rnd.nextFloat() < 0.25f) {
            drawEyes(c, w, h, rnd, 1)
        }

        // 3) Vinheta e granulado de filme antigo
        drawVignette(c, w, h)
        drawGrain(c, w, h, rnd)
        return out to kind
    }

    // ---------------------------------------------------------------- utilidades

    private fun Random.f(a: Float, b: Float) = a + nextFloat() * (b - a)

    /** Posição horizontal num dos lados (fica mais natural que no centro). */
    private fun Random.side() = if (nextBoolean()) f(0.12f, 0.32f) else f(0.68f, 0.88f)

    private fun blur(radius: Float) = BlurMaskFilter(max(radius, 1f), BlurMaskFilter.Blur.NORMAL)

    private fun gradePaint(): Paint {
        val cm = ColorMatrix().apply { setSaturation(0.35f) }
        val tint = ColorMatrix(
            floatArrayOf(
                0.82f, 0f, 0f, 0f, -14f,
                0f, 0.90f, 0f, 0f, -10f,
                0f, 0f, 1.04f, 0f, -2f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        cm.postConcat(tint)
        return Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) }
    }

    // ---------------------------------------------------------------- silhueta humana

    // Lado esquerdo da silhueta (x, y) em unidades da altura da figura; o direito é espelhado.
    private val LEGS_LEFT = floatArrayOf(
        -0.035f, 0.165f, -0.06f, 0.2f, -0.14f, 0.215f, -0.185f, 0.255f, -0.2f, 0.34f,
        -0.21f, 0.45f, -0.215f, 0.555f, -0.19f, 0.57f, -0.175f, 0.46f, -0.16f, 0.37f,
        -0.155f, 0.46f, -0.15f, 0.58f, -0.14f, 0.78f, -0.125f, 1.0f, -0.035f, 1.0f,
        -0.02f, 0.7f, 0f, 0.62f,
    )

    private val ROBE_LEFT = floatArrayOf(
        -0.035f, 0.165f, -0.06f, 0.2f, -0.14f, 0.215f, -0.185f, 0.255f, -0.2f, 0.34f,
        -0.215f, 0.45f, -0.225f, 0.56f, -0.2f, 0.575f, -0.18f, 0.47f, -0.165f, 0.38f,
        -0.17f, 0.5f, -0.19f, 0.7f, -0.23f, 0.9f, -0.25f, 1.0f, -0.19f, 0.965f,
        -0.13f, 1.0f, -0.065f, 0.96f, 0f, 1.0f,
    )

    private fun personPath(cx: Float, top: Float, size: Float, robe: Boolean): Path {
        val pts = if (robe) ROBE_LEFT else LEGS_LEFT
        val n = pts.size / 2
        val sx = size * 0.82f // silhueta um pouco mais estreita que os pontos
        val body = Path()
        body.moveTo(cx + pts[0] * sx, top + pts[1] * size)
        for (i in 1 until n) body.lineTo(cx + pts[2 * i] * sx, top + pts[2 * i + 1] * size)
        for (i in n - 1 downTo 0) body.lineTo(cx - pts[2 * i] * sx, top + pts[2 * i + 1] * size)
        body.close()
        val head = Path().apply {
            addOval(
                RectF(cx - 0.058f * size, top + 0.005f * size, cx + 0.058f * size, top + 0.18f * size),
                Path.Direction.CW,
            )
        }
        body.op(head, Path.Op.UNION)
        return body
    }

    private fun oval(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float, paint: Paint) {
        c.drawOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), paint)
    }

    // ---------------------------------------------------------------- espírito (dama de branco)

    private fun drawGhost(c: Canvas, w: Int, h: Int, rnd: Random) {
        val size = h * rnd.f(0.5f, 0.8f)
        val cx = w * rnd.side()
        val bottom = h * rnd.f(0.92f, 1.06f)
        val top = bottom - size
        val path = personPath(cx, top, size, robe = true)

        c.save()
        c.rotate(rnd.f(-4f, 4f), cx, bottom)

        // brilho difuso em volta
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.argb(70, 210, 225, 255), Color.argb(35, 190, 205, 235), Color.argb(0, 190, 205, 235)),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
            )
            maskFilter = blur(size * 0.06f)
        }
        c.drawPath(path, glow)

        // corpo translúcido que some em direção ao chão
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.argb(150, 232, 240, 255), Color.argb(85, 205, 218, 238), Color.argb(0, 205, 218, 238)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
            maskFilter = blur(size * 0.012f)
        }
        c.drawPath(path, body)

        // cabelo comprido escuro caindo pelos ombros
        val hair = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 18, 18, 24)
            maskFilter = blur(size * 0.014f)
        }
        oval(c, cx, top + 0.16f * size, 0.068f * size, 0.13f * size, hair)

        // rosto pálido e apagado
        val face = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 220, 226, 234)
            maskFilter = blur(size * 0.012f)
        }
        oval(c, cx, top + 0.1f * size, 0.04f * size, 0.06f * size, face)

        // mechas de cabelo por cima do rosto
        hair.color = Color.argb(140, 14, 14, 20)
        hair.maskFilter = blur(size * 0.006f)
        oval(c, cx - 0.03f * size, top + 0.12f * size, 0.014f * size, 0.08f * size, hair)
        oval(c, cx + 0.03f * size, top + 0.12f * size, 0.014f * size, 0.08f * size, hair)

        // olhos fundos
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 6, 6, 10)
            maskFilter = blur(size * 0.006f)
        }
        oval(c, cx - 0.015f * size, top + 0.09f * size, 0.009f * size, 0.008f * size, dark)
        oval(c, cx + 0.015f * size, top + 0.09f * size, 0.009f * size, 0.008f * size, dark)

        c.restore()
    }

    // ---------------------------------------------------------------- vulto / pessoa de sombra

    private fun drawShadowFigure(c: Canvas, w: Int, h: Int, rnd: Random) {
        val size = h * rnd.f(0.45f, 0.85f)
        val cx = w * rnd.side()
        val bottom = h * rnd.f(0.9f, 1.08f)
        val top = bottom - size
        val path = personPath(cx, top, size, robe = rnd.nextFloat() < 0.3f)

        c.save()
        c.rotate(rnd.f(-2.5f, 2.5f), cx, bottom)

        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 0, 0, 0)
            maskFilter = blur(size * 0.05f)
        }
        c.drawPath(path, halo)

        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(Color.argb(225, 4, 4, 7), Color.argb(185, 4, 4, 7), Color.argb(0, 4, 4, 7)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
            )
            maskFilter = blur(size * 0.014f)
        }
        c.drawPath(path, shadow)

        if (rnd.nextFloat() < 0.6f) {
            val eyeY = top + 0.09f * size
            val dx = 0.022f * size
            val r = 0.007f * size
            val red = rnd.nextBoolean()
            glowDot(c, cx - dx, eyeY, r, red)
            glowDot(c, cx + dx, eyeY, r, red)
        }
        c.restore()
    }

    // ---------------------------------------------------------------- rosto saindo da escuridão

    private fun drawFace(c: Canvas, w: Int, h: Int, rnd: Random) {
        val f = min(w, h) * rnd.f(0.35f, 0.55f)
        val cx = w * rnd.side()
        val cy = h * rnd.f(0.25f, 0.5f)

        // escurece em volta para o rosto "emergir"
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, f * 1.1f,
                intArrayOf(Color.argb(170, 0, 0, 0), Color.argb(0, 0, 0, 0)),
                null, Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(cx, cy, f * 1.1f, dark)

        val skin = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy - f * 0.08f, f * 0.55f,
                intArrayOf(Color.argb(125, 225, 230, 236), Color.argb(70, 200, 208, 218), Color.argb(0, 200, 208, 218)),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
            )
            maskFilter = blur(f * 0.04f)
        }
        oval(c, cx, cy, f * 0.34f, f * 0.5f, skin)

        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 0, 0, 0)
            maskFilter = blur(f * 0.03f)
        }
        oval(c, cx - f * 0.13f, cy - f * 0.08f, f * 0.075f, f * 0.1f, hole)
        oval(c, cx + f * 0.13f, cy - f * 0.08f, f * 0.075f, f * 0.1f, hole)
        // boca escancarada
        oval(c, cx, cy + f * 0.25f, f * 0.06f, f * 0.15f, hole)
        // sombra do nariz
        hole.color = Color.argb(120, 0, 0, 0)
        oval(c, cx, cy + f * 0.06f, f * 0.03f, f * 0.04f, hole)

        if (rnd.nextFloat() < 0.4f) {
            // pupilas brilhando no fundo dos olhos
            glowDot(c, cx - f * 0.13f, cy - f * 0.07f, f * 0.012f, red = false)
            glowDot(c, cx + f * 0.13f, cy - f * 0.07f, f * 0.012f, red = false)
        }
    }

    // ---------------------------------------------------------------- olhos

    private fun drawEyes(c: Canvas, w: Int, h: Int, rnd: Random, pairs: Int) {
        val base = min(w, h)
        repeat(pairs) {
            val e = base * rnd.f(0.008f, 0.02f)
            val cx = w * rnd.f(0.1f, 0.9f)
            val cy = h * rnd.f(0.15f, 0.7f)
            val red = rnd.nextFloat() < 0.6f

            val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx, cy, e * 10f,
                    intArrayOf(Color.argb(170, 0, 0, 0), Color.argb(0, 0, 0, 0)),
                    null, Shader.TileMode.CLAMP,
                )
            }
            c.drawCircle(cx, cy, e * 10f, halo)
            glowDot(c, cx - e * 1.8f, cy, e, red)
            glowDot(c, cx + e * 1.8f, cy, e, red)
        }
    }

    private fun glowDot(c: Canvas, x: Float, y: Float, r: Float, red: Boolean) {
        val col = if (red) Color.rgb(255, 40, 30) else Color.rgb(225, 240, 255)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                x, y, r * 4f,
                intArrayOf(Color.argb(200, Color.red(col), Color.green(col), Color.blue(col)), Color.argb(0, Color.red(col), Color.green(col), Color.blue(col))),
                null, Shader.TileMode.CLAMP,
            )
        }
        c.drawCircle(x, y, r * 4f, glow)
        val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(245, 255, 245, 235) }
        oval(c, x, y, r, r * 0.6f, core)
    }

    // ---------------------------------------------------------------- acabamento

    private fun drawVignette(c: Canvas, w: Int, h: Int) {
        val radius = hypot(w.toFloat(), h.toFloat()) / 2f
        val p = Paint().apply {
            shader = RadialGradient(
                w / 2f, h / 2f, radius,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(200, 0, 0, 0)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
            )
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    private fun drawGrain(c: Canvas, w: Int, h: Int, rnd: Random) {
        val tile = 256
        val px = IntArray(tile * tile) {
            val v = rnd.nextInt(256)
            Color.argb(26, v, v, v)
        }
        val noise = Bitmap.createBitmap(px, tile, tile, Bitmap.Config.ARGB_8888)
        val p = Paint().apply { shader = BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        noise.recycle()
    }
}
