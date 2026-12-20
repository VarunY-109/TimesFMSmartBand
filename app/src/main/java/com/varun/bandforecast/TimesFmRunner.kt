package com.varun.bandforecast

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Runs the bundled TimesFM 2.5 LiteRT model (assets, int8 dynamic-quantized,
 * context 512 → horizon 128 point forecast) fully on-device.
 *
 * Base weights: google/timesfm-2.5-200m-pytorch (Apache-2.0).
 * LiteRT export: jaichang/timesfm-2p5-200m-litert (ctx512_h128_drq_w8a32).
 * SHA-256 (verified at build time): 0a9120c22a731722b7cef4d209e2d80186120b529d295b856ebd16ce1ba9eeaa
 */
object TimesFmRunner {

    const val MODEL_ASSET = "timesfm-2p5-200m-litert_ctx512_h128_drq_w8a32.tflite"
    const val MODEL_SHA256_PREFIX = "0a9120c2"
    const val CONTEXT = 512
    const val HORIZON = 128
    const val BUCKET_MINUTES = 15

    data class Result(
        val values: FloatArray,
        val elapsedMs: Long,
        val inputBuckets: Int
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Result) return false
            return elapsedMs == other.elapsedMs &&
                inputBuckets == other.inputBuckets &&
                values.contentEquals(other.values)
        }

        override fun hashCode(): Int {
            var r = values.contentHashCode()
            r = 31 * r + elapsedMs.hashCode()
            r = 31 * r + inputBuckets
            return r
        }
    }

    fun modelSizeBytes(context: Context): Long =
        try {
            context.assets.open(MODEL_ASSET).use { it.available().toLong() }
        } catch (e: Exception) {
            -1L
        }

    private fun ensureModelFile(context: Context): File {
        val dir = File(context.filesDir, "timesfm-model")
        dir.mkdirs()
        val out = File(dir, "timesfm_ctx512.tflite")
        if (out.exists() && out.length() > 100_000_000L) return out
        context.assets.open(MODEL_ASSET).use { input ->
            out.outputStream().use { output ->
                input.copyTo(output, bufferSize = 1024 * 1024)
            }
        }
        check(out.length() > 100_000_000L) { "Model copy failed (size=${out.length()})" }
        return out
    }

    /**
     * Blocking inference — call from a background dispatcher.
     * [input] must be exactly [CONTEXT] values (steps per 15-min bucket).
     */
    fun runForecast(context: Context, input: FloatArray): Result {
        require(input.size == CONTEXT) { "Input must have $CONTEXT values, got ${input.size}" }
        val modelFile = ensureModelFile(context)
        val threads = max(1, minOf(4, Runtime.getRuntime().availableProcessors()))
        val options = Interpreter.Options().apply { setNumThreads(threads) }
        val t0 = System.nanoTime()
        val interpreter = Interpreter(modelFile, options)
        try {
            val inBuf = ByteBuffer.allocateDirect(CONTEXT * 4).apply {
                order(ByteOrder.nativeOrder())
                asFloatBuffer().put(input)
            }
            val outBuf = ByteBuffer.allocateDirect(HORIZON * 4).apply {
                order(ByteOrder.nativeOrder())
            }
            interpreter.run(inBuf, outBuf)
            val out = FloatArray(HORIZON)
            outBuf.rewind()
            outBuf.asFloatBuffer().get(out)
            val elapsed = (System.nanoTime() - t0) / 1_000_000
            return Result(out, elapsed, CONTEXT)
        } finally {
            interpreter.close()
        }
    }
}
