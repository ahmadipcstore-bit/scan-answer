package ir.scananswer.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.nio.LongBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Local Persian OCR with Bina 0.4 Microscopy
 * (huggingface.co/Reza2kn/Bina-0.4-Microscopy, CC BY-NC 4.0).
 *
 * Kotlin port of the model's own microscopy.py pipeline: two DB-style line
 * detectors (det_main / det_print) run on the page, each detected line is
 * cropped to 64px height and read by the CTC reader (reader.int8.onnx, the
 * quantised reader Farsi_OCR ships: 8.9 MB instead of 32.6 MB, ~1.5x faster), lines are
 * put in right-to-left reading order, low-confidence and duplicate reads are
 * dropped, and the detector branch with more confident text wins.
 * Everything runs on-device with ONNX Runtime; no network needed.
 */
class BinaOcr(context: Context) {

    private val appContext = context.applicationContext
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val reader: OrtSession
    private val detectors: List<Detector>
    private val alphabet: List<String>

    private data class Detector(val session: OrtSession, val threshold: Float, val heightFactor: Float)
    private data class Line(val box: FloatArray, val text: String, val confidence: Float)

    init {
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(max(1, min(8, Runtime.getRuntime().availableProcessors() / 2)))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        reader = env.createSession(modelFile(appContext, "reader.int8.onnx").readBytes(), options)
        detectors = listOf(
            Detector(env.createSession(modelFile(appContext, "det_main.onnx").readBytes(), options), 0.3f, 1.6f),
            Detector(env.createSession(modelFile(appContext, "det_print.onnx").readBytes(), options), 0.2f, 1.9f)
        )
        val vocab = JSONObject(modelFile(appContext, "vocab.json").readText())
        val chars = vocab.getJSONArray("chars")
        alphabet = List(chars.length()) { chars.getString(it) }
    }

    companion object {
        // Models are NOT bundled in the APK (keeps updates small); they are
        // downloaded once from the pinned Hugging Face revision, hash-checked
        // and cached in internal storage, like Farsi_OCR does.
        private const val LINE_HEIGHT = 64
        private const val CONFIDENT_SCORE = 60.0
        private const val REVISION = "78886cef0ba985b47f9807a0a059f60be94087bc"
        private val MODEL_HASHES = mapOf(
            "det_main.onnx" to "19834986995b2445d4242b4ddf691568fd9c62f23ad639310f460f8f839122b4",
            "det_print.onnx" to "fe5aa44fa6092c79ee165a1f3fc741bb27e2c5f2d935cf099f0591a86a5b7ee8",
            "reader.int8.onnx" to "6f63a4f371541961c46afe32a7887ff73d173458187eca2971bfd80a06c308e2",
            "vocab.json" to "d4330d46b65dca6f328fa6191bf02240c819ad83d9216bd9c78c13de895048dc"
        )

        // Bundled copies live in assets/models. Network mirrors are only a
        // fallback for builds where assets were stripped out.
        private val MIRROR_BASES = listOf(
            "https://huggingface.co/Reza2kn/Bina-0.4-Microscopy/resolve/$REVISION",
            "https://hf-mirror.com/Reza2kn/Bina-0.4-Microscopy/resolve/$REVISION"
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
            MODEL_HASHES.keys.all { modelFile(context, it).exists() }

        /**
         * Makes sure all OCR models exist in internal storage. Models shipped
         * inside the APK (assets/models) are copied and hash-checked first, so
         * OCR works fully offline; only if an asset is missing we try the
         * network mirrors and report 0..100 progress.
         */
        suspend fun ensureModels(context: Context, onProgress: (Int) -> Unit = {}) =
            withContext(Dispatchers.IO) {
                val dir = File(context.filesDir, "models")
                dir.mkdirs()
                val totalBytes = 15_000_000L
                var doneBytes = 0L

                // 1) Bundled assets: offline, no DNS/Hugging Face needed.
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

                // 2) Network fallback (multiple hosts + friendly error).
                for ((name, expectedHash) in missing) {
                    val target = File(dir, name)
                    val temp = File(dir, "$name.part")
                    var lastError: String? = null
                    var installed = false
                    for (base in MIRROR_BASES) {
                        try {
                            temp.delete()
                            val connection = URL("$base/$name").openConnection() as HttpURLConnection
                            connection.instanceFollowRedirects = true
                            connection.connectTimeout = 20_000
                            connection.readTimeout = 60_000
                            connection.setRequestProperty("User-Agent", "ScanAnswer/0.7")
                            connection.inputStream.use { input ->
                                temp.outputStream().use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        output.write(buffer, 0, read)
                                        doneBytes += read
                                        onProgress(
                                            (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 99)
                                        )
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

    data class OcrResult(val text: String, val rotationDegrees: Float)

    /**
     * Reads all text lines in the scanned document image.
     *
     * Orientation is decided by OCR confidence, not by EXIF alone: on Ali's
     * test photos the correct rotation scored 135-189 while wrong rotations
     * scored 0-31, so a confident first read is accepted and otherwise the
     * other rotations are tried and the best-scoring one wins. The winning
     * rotation is returned so the preview can show the page upright too.
     * Contrast is stretched first (autocontrast), which improved the score
     * on every test photo.
     */
    suspend fun read(uri: Uri): OcrResult = withContext(Dispatchers.Default) {
        val decoded = decodeOrientedBitmap(appContext, uri, maxDimension = 2200)
            ?: throw IllegalStateException("تصویر سند خوانده نشد.")
        val bitmap = autocontrastBitmap(decoded)
        val first = readScored(bitmap)
        if (first.second >= CONFIDENT_SCORE) {
            OcrResult(first.first, 0f)
        } else {
            var best = first
            var bestDegrees = 0f
            for (degrees in floatArrayOf(90f, 180f, 270f)) {
                val candidate = readScored(rotateBitmap(bitmap, degrees))
                if (candidate.second > best.second) {
                    best = candidate
                    bestDegrees = degrees
                }
            }
            OcrResult(best.first, bestDegrees)
        }
    }

    /** Returns the page text and its confident-text score. */
    fun readScored(bitmap: Bitmap): Pair<String, Double> {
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
            gray[i] = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt()
        }

        var bestLines: List<Line> = emptyList()
        var bestScore = -1.0
        for (detector in detectors) {
            val boxes = orderBoxes(detectLines(pixels, width, height, detector))
            if (boxes.isEmpty()) continue
            val reads = readLines(gray, width, height, boxes)
            var lines = boxes.zip(reads)
                .filter { it.second.first.isNotBlank() && it.second.second >= 0.5f }
                .map { Line(it.first, it.second.first, it.second.second) }
            lines = clean(lines)
            val score = lines.filter { it.confidence >= 0.8f }
                .sumOf { it.text.length * it.confidence.toDouble() }
            if (score > bestScore) {
                bestScore = score
                bestLines = lines
            }
        }
        return filterQuestionLines(bestLines).joinToString("\n") { it.text } to
            bestScore.coerceAtLeast(0.0)
    }

    /**
     * Union of all detected text lines as image fractions
     * [left, top, right, bottom], for auto-placing the crop frame.
     * Null when no text is found.
     */
    fun textBounds(bitmap: Bitmap): FloatArray? {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = 0f
        var bottom = 0f
        var found = false
        for (detector in detectors) {
            for (box in detectLines(pixels, width, height, detector)) {
                found = true
                left = min(left, box[0])
                top = min(top, box[1])
                right = max(right, box[2])
                bottom = max(bottom, box[3])
            }
        }
        if (!found) return null
        val marginX = 0.04f * width
        val marginY = 0.04f * height
        return floatArrayOf(
            max(0f, left - marginX) / width,
            max(0f, top - marginY) / height,
            min(width.toFloat(), right + marginX) / width,
            min(height.toFloat(), bottom + marginY) / height
        )
    }

    // ---- line detection -----------------------------------------------------

    private fun detectLines(
        pixels: IntArray,
        width: Int,
        height: Int,
        detector: Detector
    ): List<FloatArray> {
        val scale = min(1f, 1024f / max(width, height))
        val resizedW = max(32, (width * scale / 32f).roundToInt() * 32)
        val resizedH = max(32, (height * scale / 32f).roundToInt() * 32)
        val input = FloatArray(3 * resizedW * resizedH)
        for (y in 0 until resizedH) {
            for (x in 0 until resizedW) {
                val rgb = areaAverageRgb(pixels, width, height, x, y, resizedW, resizedH)
                val index = y * resizedW + x
                input[index] = rgb[0] / 127.5f - 1f
                input[resizedW * resizedH + index] = rgb[1] / 127.5f - 1f
                input[2 * resizedW * resizedH + index] = rgb[2] / 127.5f - 1f
            }
        }
        val tensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(input),
            longArrayOf(1L, 3L, resizedH.toLong(), resizedW.toLong())
        )
        val prob: Array<FloatArray>
        try {
            detector.session.run(mapOf("x" to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                prob = (result[0].value as Array<Array<Array<FloatArray>>>)[0][0]
            }
        } finally {
            tensor.close()
        }
        return boxesFromProb(prob, width, height, detector)
    }

    private fun areaAverageRgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        resizedW: Int,
        resizedH: Int
    ): FloatArray {
        val x0 = x * width / resizedW
        val x1 = max(x0 + 1, (x + 1) * width / resizedW)
        val y0 = y * height / resizedH
        val y1 = max(y0 + 1, (y + 1) * height / resizedH)
        var r = 0L
        var g = 0L
        var b = 0L
        var count = 0
        for (sy in y0 until min(y1, height)) {
            for (sx in x0 until min(x1, width)) {
                val color = pixels[sy * width + sx]
                r += (color shr 16) and 0xFF
                g += (color shr 8) and 0xFF
                b += color and 0xFF
                count++
            }
        }
        return floatArrayOf(r.toFloat() / count, g.toFloat() / count, b.toFloat() / count)
    }

    private fun boxesFromProb(
        prob: Array<FloatArray>,
        width: Int,
        height: Int,
        detector: Detector
    ): List<FloatArray> {
        val mapH = prob.size
        val mapW = prob[0].size
        val labels = IntArray(mapW * mapH)
        val stack = IntArray(mapW * mapH)
        val fx = width.toFloat() / mapW
        val fy = height.toFloat() / mapH
        val boxes = mutableListOf<FloatArray>()
        var next = 0
        for (start in 0 until mapW * mapH) {
            if (labels[start] != 0 || prob[start / mapW][start % mapW] <= detector.threshold) continue
            next++
            var top = 0
            var area = 0
            var x0 = mapW
            var y0 = mapH
            var x1 = -1
            var y1 = -1
            stack[top++] = start
            labels[start] = next
            while (top > 0) {
                val current = stack[--top]
                val cx = current % mapW
                val cy = current / mapW
                area++
                if (cx < x0) x0 = cx
                if (cx > x1) x1 = cx
                if (cy < y0) y0 = cy
                if (cy > y1) y1 = cy
                for (dy in -1..1) {
                    val yy = cy + dy
                    if (yy < 0 || yy >= mapH) continue
                    for (dx in -1..1) {
                        val xx = cx + dx
                        if (xx < 0 || xx >= mapW) continue
                        val q = yy * mapW + xx
                        if (labels[q] == 0 && prob[yy][xx] > detector.threshold) {
                            labels[q] = next
                            stack[top++] = q
                        }
                    }
                }
            }
            if (area < 4) continue
            // Axis-aligned approximation of the original min-area rectangle
            // (document scans are near-horizontal).
            val kernelW = (x1 - x0 + 1).toFloat()
            val kernelH = (y1 - y0 + 1).toFloat()
            val centerX = (x0 + x1 + 1) / 2f
            val centerY = (y0 + y1 + 1) / 2f
            val lineH = kernelH * detector.heightFactor
            val lineW = kernelW + 0.6f * lineH
            val box = floatArrayOf(
                max(0f, (centerX - lineW / 2f) * fx),
                max(0f, (centerY - lineH / 2f) * fy),
                min(width.toFloat(), (centerX + lineW / 2f) * fx),
                min(height.toFloat(), (centerY + lineH / 2f) * fy)
            )
            if (box[2] - box[0] >= 2f && box[3] - box[1] >= 2f) boxes.add(box)
        }
        return boxes
    }

    /** Right-to-left reading order: columns at wide gaps, then rows. */
    private fun orderBoxes(boxes: List<FloatArray>): List<FloatArray> {
        if (boxes.size <= 1) return boxes
        fun cut(bs: List<FloatArray>): List<FloatArray> {
            if (bs.size <= 1) return bs
            val heights = bs.map { it[3] - it[1] }.sorted()
            val medianH = heights[heights.size / 2]
            val intervals = bs.map { it[0] to it[2] }.sortedBy { it.first }
            val merged = mutableListOf(floatArrayOf(intervals[0].first, intervals[0].second))
            for ((a, b) in intervals.drop(1)) {
                val last = merged.last()
                if (a <= last[1] + 0.4f * medianH) {
                    last[1] = max(last[1], b)
                } else {
                    merged.add(floatArrayOf(a, b))
                }
            }
            if (merged.size > 1) {
                val out = mutableListOf<FloatArray>()
                for (column in merged.sortedByDescending { it[0] }) {
                    out += cut(bs.filter { it[0] >= column[0] - 1 && it[2] <= column[1] + 1 })
                }
                return out
            }
            val rows = mutableListOf<MutableList<FloatArray>>()
            val centers = mutableListOf<Float>()
            for (box in bs.sortedBy { (it[1] + it[3]) / 2f }) {
                val centerY = (box[1] + box[3]) / 2f
                if (rows.isNotEmpty() && centerY - centers.last() < 0.55f * medianH) {
                    rows.last().add(box)
                    centers[centers.lastIndex] =
                        rows.last().map { (it[1] + it[3]) / 2f }.average().toFloat()
                } else {
                    rows.add(mutableListOf(box))
                    centers.add(centerY)
                }
            }
            return rows.flatMap { row -> row.sortedByDescending { it[2] } }
        }
        return cut(boxes)
    }

    // ---- line reading -------------------------------------------------------

    private fun readLines(
        gray: IntArray,
        width: Int,
        height: Int,
        boxes: List<FloatArray>
    ): List<Pair<String, Float>> {
        val crops = boxes.map { cropLine64(gray, width, height, it) }
        val results = MutableList(crops.size) { "" to 0f }
        val order = crops.indices.sortedBy { crops[it].second }
        var start = 0
        while (start < order.size) {
            val ids = order.subList(start, min(order.size, start + 32))
            val maxWidth = ids.maxOf { crops[it].second }
            val paddedWidth = ceil(maxWidth / 8f).toInt() * 8
            val input = FloatArray(ids.size * LINE_HEIGHT * paddedWidth)
            for ((row, id) in ids.withIndex()) {
                val (data, cropWidth) = crops[id]
                for (y in 0 until LINE_HEIGHT) {
                    System.arraycopy(
                        data, y * cropWidth,
                        input, (row * LINE_HEIGHT + y) * paddedWidth,
                        cropWidth
                    )
                }
            }
            val imageTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(ids.size.toLong(), 1L, LINE_HEIGHT.toLong(), paddedWidth.toLong())
            )
            val widthTensor = OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(LongArray(ids.size) { crops[ids[it]].second.toLong() }),
                longArrayOf(ids.size.toLong())
            )
            try {
                reader.run(mapOf("x" to imageTensor, "widths" to widthTensor)).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    val logprobs = result[0].value as Array<Array<FloatArray>>
                    val lengths = result[1].value as LongArray
                    for ((row, id) in ids.withIndex()) {
                        results[id] = decodeLine(logprobs[row], lengths[row].toInt())
                    }
                }
            } finally {
                imageTensor.close()
                widthTensor.close()
            }
            start += ids.size
        }
        return results
    }

    private fun decodeLine(logprobs: Array<FloatArray>, length: Int): Pair<String, Float> {
        val visual = StringBuilder()
        var confidenceSum = 0f
        var confidenceCount = 0
        var previous = 0
        val steps = min(length, logprobs.size)
        for (t in 0 until steps) {
            val row = logprobs[t]
            var best = 0
            var bestValue = row[0]
            for (c in 1 until row.size) {
                if (row[c] > bestValue) {
                    bestValue = row[c]
                    best = c
                }
            }
            if (best != 0 && best != previous && best - 1 < alphabet.size) {
                visual.append(alphabet[best - 1])
                confidenceSum += exp(bestValue)
                confidenceCount++
            }
            previous = best
        }
        val text = flipRtl(visual.toString()).trim()
        val confidence = if (confidenceCount > 0) confidenceSum / confidenceCount else 0f
        return text to confidence
    }

    /** Line crop padded by 0.2 / 0.3 line heights, scaled to 64px height, ink = 1. */
    private fun cropLine64(
        gray: IntArray,
        width: Int,
        height: Int,
        box: FloatArray
    ): Pair<FloatArray, Int> {
        val lineHeight = box[3] - box[1]
        val ix0 = floor(box[0] - 0.3f * lineHeight).toInt()
        val ix1 = ceil(box[2] + 0.3f * lineHeight).toInt()
        val iy0 = floor(box[1] - 0.2f * lineHeight).toInt()
        val iy1 = ceil(box[3] + 0.2f * lineHeight).toInt()
        val cropW = max(1, ix1 - ix0)
        val cropH = max(1, iy1 - iy0)
        val dark = isDarkLine(gray, width, height, box)
        val canvas = IntArray(cropW * cropH) { if (dark) 0 else 255 }
        val sx0 = max(0, ix0)
        val sy0 = max(0, iy0)
        val sx1 = min(width, ix1)
        val sy1 = min(height, iy1)
        for (y in sy0 until sy1) {
            for (x in sx0 until sx1) {
                canvas[(y - iy0) * cropW + (x - ix0)] = gray[y * width + x]
            }
        }
        val newWidth = max(1, (cropW.toFloat() * LINE_HEIGHT / cropH).roundToInt())
        val out = FloatArray(newWidth * LINE_HEIGHT)
        for (y in 0 until LINE_HEIGHT) {
            val srcY0 = y * cropH / LINE_HEIGHT
            val srcY1 = max(srcY0 + 1, (y + 1) * cropH / LINE_HEIGHT)
            for (x in 0 until newWidth) {
                val srcX0 = x * cropW / newWidth
                val srcX1 = max(srcX0 + 1, (x + 1) * cropW / newWidth)
                var sum = 0
                var count = 0
                for (sy in srcY0 until min(srcY1, cropH)) {
                    for (sx in srcX0 until min(srcX1, cropW)) {
                        sum += canvas[sy * cropW + sx]
                        count++
                    }
                }
                val value = (sum.toFloat() / count) / 255f
                out[y * newWidth + x] = if (dark) value else 1f - value
            }
        }
        return out to newWidth
    }

    private fun isDarkLine(
        gray: IntArray,
        width: Int,
        height: Int,
        box: FloatArray
    ): Boolean {
        val x0 = max(0, box[0].toInt())
        val y0 = max(0, box[1].toInt())
        val x1 = min(width, box[2].toInt() + 1)
        val y1 = min(height, box[3].toInt() + 1)
        if (x1 <= x0 || y1 <= y0) return false
        val histogram = IntArray(256)
        var count = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                histogram[gray[y * width + x].coerceIn(0, 255)]++
                count++
            }
        }
        fun percentile(q: Double): Float {
            val target = (q * (count - 1)).toInt()
            var cumulative = 0
            for (value in 0..255) {
                cumulative += histogram[value]
                if (cumulative > target) return value.toFloat()
            }
            return 255f
        }
        val lo = percentile(0.02)
        val med = percentile(0.5)
        val hi = percentile(0.98)
        return hi - med > 2 * (med - lo) + 8
    }

    /**
     * Keeps only the question and its options: drops the exam UI around them
     * (next/finish buttons, question counters, number circles and other
     * digit/symbol noise), as marked by Ali on his test photo.
     */
    private fun filterQuestionLines(lines: List<Line>): List<Line> {
        val uiPhrases = listOf(
            "سوال بعد", "سؤال بعد", "اتمام آزمون", "خروج از سامانه",
            "تعداد کل سوالات", "تعداد سوالات پاسخ داده شده", "دقیقه", "ساعت"
        )
        return lines.filter { line ->
            val text = line.text.trim()
            if (uiPhrases.any { text.contains(it) }) return@filter false
            val letters = text.count { it.isLetter() }
            // Number circles and symbol noise have almost no letters.
            letters >= 3
        }
    }

    // ---- clean-up -----------------------------------------------------------

    private fun clean(lines: List<Line>): List<Line> {
        if (lines.isEmpty()) return lines
        val weighted = lines
            .map { (it.box[3] - it.box[1]) to max(1, it.text.replace(" ", "").length) }
            .sortedBy { it.first }
        val totalWeight = weighted.sumOf { it.second }
        var cumulative = 0
        var medianHeight = weighted.last().first
        for ((height, weight) in weighted) {
            cumulative += weight
            if (cumulative >= totalWeight / 2) {
                medianHeight = height
                break
            }
        }
        val kept = lines.filter { it.box[3] - it.box[1] >= 0.4f * medianHeight }
        val drop = mutableSetOf<Int>()
        for (i in kept.indices) {
            for (j in kept.indices) {
                if (i == j || j in drop) continue
                val a = kept[i]
                val b = kept[j]
                if (a.text.length > b.text.length) continue
                if (a.text.length == b.text.length && i > j) continue
                if (overlapRatio(a.box, b.box) > 0.5f &&
                    similar(a.text.replace(" ", ""), b.text.replace(" ", ""))
                ) {
                    drop.add(i)
                    break
                }
            }
        }
        return kept.filterIndexed { index, _ -> index !in drop }
    }

    private fun overlapRatio(a: FloatArray, b: FloatArray): Float {
        val iw = min(a[2], b[2]) - max(a[0], b[0])
        val ih = min(a[3], b[3]) - max(a[1], b[1])
        if (iw <= 0 || ih <= 0) return 0f
        val smaller = min((a[2] - a[0]) * (a[3] - a[1]), (b[2] - b[0]) * (b[3] - b[1]))
        return iw * ih / max(1e-6f, smaller)
    }

    private fun similar(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (b.contains(a) || a.contains(b)) return true
        val distance = levenshtein(a, b)
        val ratio = 1f - distance.toFloat() / max(a.length, b.length)
        return ratio >= 0.8f
    }

    private fun levenshtein(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = min(
                    min(current[j - 1] + 1, previous[j] + 1),
                    previous[j - 1] + cost
                )
            }
            previous = current
        }
        return previous[b.length]
    }

    // ---- bidi flip (bina_rtl.py) --------------------------------------------

    private fun flipRtl(text: String): String {
        if (text.none { isRtl(it) }) return text
        val clusters = mutableListOf<String>()
        for (ch in text) {
            val type = Character.getType(ch)
            if (clusters.isNotEmpty() &&
                (type == Character.NON_SPACING_MARK.toInt() ||
                    type == Character.ENCLOSING_MARK.toInt())
            ) {
                clusters[clusters.lastIndex] += ch
            } else {
                clusters.add(ch.toString())
            }
        }
        val kinds = clusters.map { cluster ->
            val ch = cluster[0]
            when {
                isRtl(ch) -> 'R'
                isLtr(ch) -> 'L'
                else -> 'N'
            }
        }
        // RTL base line: LTR runs stay whole, other clusters alone; reverse units.
        val units = mutableListOf<String>()
        var i = 0
        while (i < clusters.size) {
            if (kinds[i] == 'L') {
                var j = i
                var last = i
                while (j < clusters.size && kinds[j] != 'R') {
                    if (kinds[j] == 'L') last = j
                    j++
                }
                units.add(clusters.subList(i, last + 1).joinToString(""))
                i = last + 1
            } else {
                units.add(mirror(clusters[i]))
                i++
            }
        }
        return units.reversed().joinToString("")
    }

    private fun isRtl(ch: Char): Boolean {
        val direction = Character.getDirectionality(ch)
        return direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
            direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    private fun isLtr(ch: Char): Boolean {
        val direction = Character.getDirectionality(ch)
        return direction == Character.DIRECTIONALITY_LEFT_TO_RIGHT ||
            direction == Character.DIRECTIONALITY_EUROPEAN_NUMBER ||
            direction == Character.DIRECTIONALITY_ARABIC_NUMBER
    }

    private fun mirror(cluster: String): String {
        val mirrored = when (cluster[0]) {
            '(' -> ')'
            ')' -> '('
            '[' -> ']'
            ']' -> '['
            '{' -> '}'
            '}' -> '{'
            '<' -> '>'
            '>' -> '<'
            '«' -> '»'
            '»' -> '«'
            '‹' -> '›'
            '›' -> '‹'
            else -> cluster[0]
        }
        return mirrored + cluster.substring(1)
    }

}
