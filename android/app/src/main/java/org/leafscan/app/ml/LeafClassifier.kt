package org.leafscan.app.ml

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.max

data class Prediction(
    /** null when the model abstains. */
    val top: DiseaseClass?,
    val confidence: Float,
    val abstain: Boolean,
    /** All classes, highest probability first. Calibrated (temperature-scaled). */
    val probabilities: List<Pair<DiseaseClass, Float>>,
    val inferenceMs: Long,
)

/**
 * Runs the exported MobileViT model fully offline.
 *
 * The .tflite has normalisation baked in (see ml/export_tflite.py), so the only
 * preprocessing here is: resize to 256x256 (squash, no crop) and feed RGB floats in [0, 255], NHWC.
 */
class LeafClassifier(context: Context) : Closeable {

    val meta: ModelMeta = context.assets.open("model_meta.json").bufferedReader().use { ModelMeta.parse(it.readText()) }

    private val height = meta.preprocess.inputSize[0]
    private val width = meta.preprocess.inputSize[1]
    private val interpreter = Interpreter(loadModel(context), Interpreter.Options().setNumThreads(4))
    private val input: ByteBuffer = ByteBuffer.allocateDirect(4 * height * width * 3).order(ByteOrder.nativeOrder())
    private val output = Array(1) { FloatArray(meta.numClasses) }
    private val pixels = IntArray(height * width)

    @Synchronized
    fun classify(bitmap: Bitmap): Prediction {
        val start = SystemClock.elapsedRealtime()
        fillInput(resizeLikeTraining(bitmap))
        interpreter.run(input, output)
        val probs = softmax(output[0], meta.calibration.temperature)
        val elapsed = SystemClock.elapsedRealtime() - start

        val ranked = meta.classes.map { it to probs[it.id] }.sortedByDescending { it.second }
        val (best, conf) = ranked.first()
        val threshold = meta.calibration.abstainThreshold
        val abstain = threshold != null && conf < threshold
        return Prediction(if (abstain) null else best, conf, abstain, ranked, elapsed)
    }

    /**
     * Training used PIL bilinear resize with antialiasing. A single createScaledBitmap from a
     * 12 MP photo aliases badly, so halve first, then do the final bilinear resize.
     */
    private fun resizeLikeTraining(src: Bitmap): Bitmap {
        var bmp = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        while (bmp.width >= width * 2 && bmp.height >= height * 2) {
            bmp = Bitmap.createScaledBitmap(bmp, bmp.width / 2, bmp.height / 2, true)
        }
        return Bitmap.createScaledBitmap(bmp, width, height, true)
    }

    private fun fillInput(bmp: Bitmap) {
        bmp.getPixels(pixels, 0, width, 0, 0, width, height)
        input.rewind()
        for (p in pixels) {
            input.putFloat(((p shr 16) and 0xFF).toFloat())
            input.putFloat(((p shr 8) and 0xFF).toFloat())
            input.putFloat((p and 0xFF).toFloat())
        }
        input.rewind()
    }

    private fun softmax(logits: FloatArray, temperature: Float): FloatArray {
        val scaled = FloatArray(logits.size) { logits[it] / temperature }
        val m = scaled.fold(Float.NEGATIVE_INFINITY) { a, b -> max(a, b) }
        val e = FloatArray(scaled.size) { exp(scaled[it] - m) }
        val sum = e.sum()
        return FloatArray(e.size) { e[it] / sum }
    }

    private fun loadModel(context: Context): MappedByteBuffer {
        context.assets.openFd("model.tflite").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { ch ->
                return ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }
    }

    override fun close() = interpreter.close()
}
