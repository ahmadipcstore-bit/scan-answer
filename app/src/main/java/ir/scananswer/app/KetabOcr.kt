package ir.scananswer.app

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Local Persian OCR with Ketab OCR 1.8.1
 * (github.com/iw4p/ketab-ocr, Apache-2.0, models: huggingface.co/iw4p/ketab-ocr):
 * the 5.6M-parameter v10 CTC line reader (models/v10.onnx) and the PP-OCRv5
 * DBNet line finder (book/lines.onnx). Everything runs on-device with ONNX
 * Runtime; no network is needed after the bundled models are copied once.
 */
class KetabOcr(context: Context) {

    private val appContext = context.applicationContext
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val reader: OrtSession
    private val finder: OrtSession
    private val engine: KetabEngine

    init {
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(max(1, min(8, Runtime.getRuntime().availableProcessors() / 2)))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        reader = env.createSession(modelFile(appContext, READER_MODEL).readBytes(), options)
        finder = env.createSession(modelFile(appContext, FINDER_MODEL).readBytes(), options)
        val meta = reader.metadata.customMetadata
        val alphabetJson = meta["alphabet"] ?: throw IllegalStateException("مدل خواندن متن معتبر نیست")
        val array = JSONArray(alphabetJson)
        val alphabet = List(array.length()) { array.getString(it) }
        val lineHeight = meta["line_height"]?.toIntOrNull() ?: 48
        engine = KetabEngine(env, reader, finder, alphabet, lineHeight)
    }

    data class OcrResult(val text: String, val rotationDegrees: Float)

    /**
     * Reads the text in the cropped question image. Orientation is decided by
     * the reader's letter confidence: a confident first read is accepted,
     * otherwise 90/180/270 degree rotations are tried and the best-scoring one
     * wins (its rotation is returned so the preview shows the page upright).
     */
    suspend fun read(uri: Uri): OcrResult = withContext(Dispatchers.Default) {
        val decoded = decodeOrientedBitmap(appContext, uri, maxDimension = 2200)
            ?: throw IllegalStateException("تصویر سند خوانده نشد.")
        val first = readBitmap(decoded)
        if (first.score >= CONFIDENT_SCORE && first.confidence >= CONFIDENT_CONFIDENCE) {
            OcrResult(first.text, 0f)
        } else {
            var best = first
            var bestDegrees = 0f
            for (degrees in floatArrayOf(90f, 180f, 270f)) {
                val rotated = rotateBitmap(decoded, degrees)
                val candidate = try {
                    readBitmap(rotated)
                } finally {
                    if (rotated !== decoded) rotated.recycle()
                }
                if (candidate.score > best.score) {
                    best = candidate
                    bestDegrees = degrees
                }
            }
            OcrResult(best.text, bestDegrees)
        }
    }

    private fun readBitmap(bitmap: Bitmap): KetabEngine.PageReading {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val color = pixels[i]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            gray[i] = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)
        }
        return engine.readPage(gray, width, height)
    }

    /**
     * Union of the detected text-line boxes as image fractions
     * [left, top, right, bottom], for auto-placing the crop frame.
     */
    fun textBounds(bitmap: Bitmap): FloatArray? {
        val longSide = max(bitmap.width, bitmap.height)
        val work = if (longSide > 1400) {
            val ratio = 1400f / longSide
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
                (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        try {
            val width = work.width
            val height = work.height
            val pixels = IntArray(width * height)
            work.getPixels(pixels, 0, width, 0, 0, width, height)
            val gray = IntArray(pixels.size)
            for (i in pixels.indices) {
                val color = pixels[i]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                gray[i] = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)
            }
            val boxes = engine.detectTextLines(gray, width, height)
            if (boxes.isEmpty()) return null
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = 0f
            var bottom = 0f
            for (box in boxes) {
                left = min(left, box[0])
                top = min(top, box[1])
                right = max(right, box[2])
                bottom = max(bottom, box[3])
            }
            val marginX = 0.04f * width
            val marginY = 0.04f * height
            return floatArrayOf(
                max(0f, left - marginX) / width,
                max(0f, top - marginY) / height,
                min(width.toFloat(), right + marginX) / width,
                min(height.toFloat(), bottom + marginY) / height
            )
        } finally {
            if (work !== bitmap) work.recycle()
        }
    }

    companion object {
        private const val READER_MODEL = "v10.onnx"
        private const val FINDER_MODEL = "lines.onnx"
        private const val REVISION = "v1.8.1"
        private const val CONFIDENT_SCORE = 8.0
        private const val CONFIDENT_CONFIDENCE = 0.8f
        private val MODEL_HASHES = mapOf(
            "v10.onnx" to "98208e30cc78d10baa4db833f6152904b70ff36d9690fb96dc310ae23e15d144",
            "lines.onnx" to "6e58ad7b36ebe196f8dfabc26bb5a47e2dde247d8aba0c084149a00ef67af85e"
        )
        private val REMOTE_PATHS = mapOf(
            "v10.onnx" to "models/v10.onnx",
            "lines.onnx" to "book/lines.onnx"
        )
        private val MIRROR_BASES = listOf(
            "https://huggingface.co/iw4p/ketab-ocr/resolve/$REVISION",
            "https://hf-mirror.com/iw4p/ketab-ocr/resolve/$REVISION"
        )
        private val LEGACY_FILES = listOf(
            "det_main.onnx", "det_print.onnx", "reader.int8.onnx", "vocab.json"
        )

        fun modelFile(context: Context, name: String): File =
            File(File(context.filesDir, "models"), name)

        private fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun modelsReady(context: Context): Boolean =
            MODEL_HASHES.all { (name, expectedHash) ->
                val f = modelFile(context, name)
                f.exists() && f.length() > 0 && sha256(f) == expectedHash
            }

        /**
         * Copies the bundled Ketab OCR models from assets/models to internal
         * storage and verifies their SHA-256; only if an asset is missing the
         * pinned Hugging Face revision is tried as a network fallback.
         */
        suspend fun ensureModels(context: Context, onProgress: (Int) -> Unit = {}) =
            withContext(Dispatchers.IO) {
                val dir = File(context.filesDir, "models")
                dir.mkdirs()
                for (legacy in LEGACY_FILES) File(dir, legacy).delete()
                val totalBytes = 28_200_000L
                var doneBytes = 0L

                for ((name, expectedHash) in MODEL_HASHES) {
                    val target = File(dir, name)
                    if (target.exists() && target.length() > 0 && sha256(target) == expectedHash) {
                        doneBytes += target.length()
                        onProgress((doneBytes * 100 / totalBytes).toInt().coerceIn(0, 99))
                        continue
                    }
                    val temp = File(dir, "$name.part")
                    val copied = try {
                        context.assets.open("models/$name").use { input ->
                            temp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                        }
                        sha256(temp) == expectedHash && run {
                            if (!temp.renameTo(target)) {
                                target.delete()
                                temp.renameTo(target)
                            } else true
                        }
                    } catch (e: Exception) {
                        false
                    }
                    if (!copied) temp.delete()
                    if (copied) {
                        doneBytes += target.length()
                        onProgress((doneBytes * 100 / totalBytes).toInt().coerceIn(0, 99))
                    }
                }

                val missing = MODEL_HASHES.entries.filter { entry ->
                    val file = File(dir, entry.key)
                    !(file.exists() && file.length() > 0 && sha256(file) == entry.value)
                }
                if (missing.isEmpty()) {
                    onProgress(100)
                    return@withContext
                }

                for ((name, expectedHash) in missing) {
                    val target = File(dir, name)
                    val temp = File(dir, "$name.part")
                    var lastError: String? = null
                    var installed = false
                    for (base in MIRROR_BASES) {
                        try {
                            temp.delete()
                            val remotePath = REMOTE_PATHS[name] ?: name
                            val connection = URL("$base/$remotePath").openConnection() as HttpURLConnection
                            connection.instanceFollowRedirects = true
                            connection.connectTimeout = 20_000
                            connection.readTimeout = 120_000
                            connection.setRequestProperty("User-Agent", "ScanAnswer/0.23")
                            connection.inputStream.use { input ->
                                temp.outputStream().use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        output.write(buffer, 0, read)
                                        doneBytes += read
                                        onProgress((doneBytes * 100 / totalBytes).toInt().coerceIn(0, 99))
                                    }
                                }
                            }
                            if (sha256(temp) != expectedHash) {
                                throw IllegalStateException("فایل خواندن متن خراب است")
                            }
                            target.delete()
                            if (temp.renameTo(target)) {
                                installed = true
                                break
                            }
                            lastError = "ذخیره فایل خواندن متن ممکن نشد"
                        } catch (e: Exception) {
                            lastError = e.message ?: e.javaClass.simpleName
                        } finally {
                            temp.delete()
                        }
                    }
                    if (!installed) {
                        throw IllegalStateException(
                            "ابزار خواندن متن نصب نشد (اتصال به سرور دانلود برقرار نشد: ${lastError ?: "خطای شبکه"})"
                        )
                    }
                }
                onProgress(100)
            }
    }
}
