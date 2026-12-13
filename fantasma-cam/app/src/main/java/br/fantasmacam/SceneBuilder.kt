package br.fantasmacam

import android.graphics.Bitmap
import br.fantasmacam.engine.Face
import br.fantasmacam.engine.Img
import br.fantasmacam.engine.Mask
import br.fantasmacam.engine.Pt
import br.fantasmacam.engine.Scene
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Analisa a foto no próprio celular (sem internet): onde estão as pessoas e os rostos.
 * Assim as aparições ficam atrás das pessoas e usam o rosto/corpo real delas.
 */
object SceneBuilder {

    private val segmenter by lazy {
        Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    private val faceDetector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setMinFaceSize(0.04f)
                .build()
        )
    }

    fun toImg(bmp: Bitmap): Img {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return Img(bmp.width, bmp.height, px)
    }

    fun toBitmap(img: Img): Bitmap = Bitmap.createBitmap(img.px, img.w, img.h, Bitmap.Config.ARGB_8888)

    /** Deve rodar fora da thread principal. */
    fun build(bmp: Bitmap): Scene {
        val img = toImg(bmp)
        val person = try { personMask(bmp) } catch (e: Exception) { null }
        val faces = try { faces(bmp) } catch (e: Exception) { emptyList() }
        return Scene(img, person, faces)
    }

    private fun scaled(bmp: Bitmap, maxSide: Int): Pair<Bitmap, Float> {
        val k = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
        if (k >= 1f) return bmp to 1f
        val w = max(1, (bmp.width * k).roundToInt()); val h = max(1, (bmp.height * k).roundToInt())
        return Bitmap.createScaledBitmap(bmp, w, h, true) to k
    }

    private fun personMask(bmp: Bitmap): Mask? {
        val (small, _) = scaled(bmp, 640)
        val result = Tasks.await(segmenter.process(InputImage.fromBitmap(small, 0)))
        val mw = result.width; val mh = result.height
        val buf = result.buffer
        buf.rewind()
        buf.order(ByteOrder.nativeOrder())
        val m = Mask(mw, mh)
        val fb = buf.asFloatBuffer()
        var any = false
        for (i in 0 until mw * mh) {
            val v = fb.get(i)
            m.a[i] = v
            if (v > 0.5f) any = true
        }
        if (small !== bmp) small.recycle()
        return if (any) m else null
    }

    private fun faces(bmp: Bitmap): List<Face> {
        val (small, k) = scaled(bmp, 1600)
        val found = Tasks.await(faceDetector.process(InputImage.fromBitmap(small, 0)))
        if (small !== bmp) small.recycle()
        val inv = 1f / k
        return found.map { f ->
            val b = f.boundingBox
            fun lm(type: Int) = f.getLandmark(type)?.position?.let { Pt(it.x * inv, it.y * inv) }
            val lo = f.leftEyeOpenProbability
            val ro = f.rightEyeOpenProbability
            Face(
                b.left * inv, b.top * inv, b.right * inv, b.bottom * inv,
                lm(FaceLandmark.LEFT_EYE), lm(FaceLandmark.RIGHT_EYE),
                f.headEulerAngleZ,
                eyesOpen = (lo == null || lo > 0.35f) && (ro == null || ro > 0.35f),
            )
        }
    }
}
