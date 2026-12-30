package ir.scananswer.app

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device inference engine ported from ketab-ocr 1.8.1 (Apache-2.0,
 * https://github.com/iw4p/ketab-ocr): a 5.6M parameter CNN+transformer CTC
 * line reader (models/v10.onnx) and the PP-OCRv5 DBNet line finder
 * (book/lines.onnx), plus the morphology/threshold line segmentation and
 * contrast normalisation from ocr.py. Pure Kotlin apart from ONNX Runtime, so
 * the same code is exercised by the desktop test harness.
 */
class KetabEngine(
    private val env: OrtEnvironment,
    private val reader: OrtSession,
    private val finder: OrtSession?,
    private val alphabet: List<String>,
    private val lineHeight: Int
) {
    data class PageReading(
        val text: String,
        val confidence: Float,
        val score: Double,
        val lineCount: Int
    )

    data class GrayCrop(val data: IntArray, val width: Int, val height: Int)

    private class InkLine(val data: FloatArray, val width: Int)

    private data class LineReading(val text: String, val visual: String, val confidence: Float)

    fun readPage(gray: IntArray, width: Int, height: Int): PageReading {
        val crops = lineCrops(gray, width, height, split = true, useFinder = finder != null)
        val inputs = crops.map { scaleToHeight(it, lineHeight) }
        val lines = recognizeLines(inputs)
        val parts = lines.filter { it.text.isNotEmpty() }
        val text = if (parts.isEmpty()) "" else parts.joinToString("\n") { it.text }
        val confidence = if (parts.isEmpty()) 0f else parts.sumOf { it.confidence.toDouble() }.toFloat() / parts.size
        val score = parts.sumOf { it.text.length * it.confidence.toDouble() }
        return PageReading(text, confidence, score, parts.size)
    }

    /** Axis-aligned line boxes (x0, y0, x1, y1) in source pixels. */
    fun detectTextLines(gray: IntArray, width: Int, height: Int): List<FloatArray> {
        val g = normalizeContrast(gray, width, height, gentle = false)
        return detectLines(g, width, height)
    }

    // ---------------------------------------------------------------- reader

    private fun recognizeLines(inputs: List<InkLine>): List<LineReading> {
        val results = MutableList(inputs.size) { LineReading("", "", 0f) }
        if (inputs.isEmpty()) return results
        val order = inputs.indices.sortedBy { inputs[it].width }
        var start = 0
        while (start < order.size) {
            var end = start + 1
            while (end < order.size && (end - start + 1) * inputs[order[end]].width <= BATCH_PIXELS) end++
            val ids = order.subList(start, end)
            val maxWidth = ids.maxOf { inputs[it].width }
            val paddedWidth = roundUp(maxWidth + PAD_RIGHT, 4)
            val batch = ids.size
            val input = FloatArray(batch * lineHeight * paddedWidth)
            for ((row, id) in ids.withIndex()) {
                val line = inputs[id]
                val rowOffset = row * lineHeight * paddedWidth
                for (y in 0 until lineHeight) {
                    System.arraycopy(
                        line.data, y * line.width,
                        input, rowOffset + y * paddedWidth,
                        line.width
                    )
                }
            }
            val imageTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(batch.toLong(), 1L, lineHeight.toLong(), paddedWidth.toLong())
            )
            val widthTensor = OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(LongArray(batch) { inputs[ids[it]].width.toLong() }),
                longArrayOf(batch.toLong())
            )
            try {
                reader.run(mapOf("image" to imageTensor, "widths" to widthTensor)).use { result ->
                    @Suppress("UNCHECKED_CAST")
                    val logprobs = result[0].value as Array<Array<FloatArray>>
                    val lengths = result[1].value as LongArray
                    for ((row, id) in ids.withIndex()) {
                        results[id] = decodeLine(logprobs[row], lengths[row].toInt().coerceAtMost(logprobs[row].size))
                    }
                }
            } finally {
                imageTensor.close()
                widthTensor.close()
            }
            start = end
        }
        return results
    }

    private fun decodeLine(logprobs: Array<FloatArray>, length: Int): LineReading {
        val visual = StringBuilder()
        val confidences = ArrayList<Float>()
        var previous = 0
        for (t in 0 until length) {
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
                confidences.add(exp(bestValue))
            } else if (best != 0 && confidences.isNotEmpty()) {
                val i = confidences.size - 1
                val p = exp(bestValue)
                if (p > confidences[i]) confidences[i] = p
            }
            previous = best
        }
        val visualText = visual.toString().trim()
        val text = KetabBidi.logicalFromVisual(visualText).trim()
        val confidence = if (confidences.isEmpty()) 0f else confidences.sum() / confidences.size
        return LineReading(text, visualText, confidence)
    }

    private fun roundUp(n: Int, multiple: Int): Int = ((n + multiple - 1) / multiple) * multiple

    // ----------------------------------------------------------- line crops

    private fun lineCrops(
        gray: IntArray,
        width: Int,
        height: Int,
        split: Boolean,
        useFinder: Boolean
    ): List<GrayCrop> {
        val g = normalizeContrast(gray, width, height, gentle = false)
        val read = normalizeContrast(gray, width, height, gentle = true)
        if (min(width, height) < 4 || (g.max() - g.min()) < 25) {
            return listOf(GrayCrop(read, width, height))
        }
        val blurred = medianBlur3(g, width, height)
        val otsu = otsuThreshold(blurred)
        val lo = blurred.min().toFloat()
        val hi = percentile(blurred, 0.99).toFloat()
        val strict = min(otsu, lo + INK_LEVEL * (hi - lo))
        val loose = min(otsu, lo + 0.8f * (hi - lo))
        val inkCore = BooleanArray(width * height) { blurred[it] <= strict }
        val atStrict = BooleanArray(width * height) { g[it] <= strict }
        val atLoose = BooleanArray(width * height) { g[it] <= loose }
        val ink: BooleanArray
        val soft: BooleanArray
        if (THIN) {
            ink = joined(atStrict, inkCore, width, height)
            soft = joined(atLoose, ink, width, height)
        } else {
            ink = inkCore
            soft = BooleanArray(width * height) { blurred[it] <= loose }
        }
        clearDenseEdgeStrips(ink, soft, width, height)
        var bands = textBands(ink, width, height)
        if (useFinder && split && finder != null) {
            val boxes = detectLines(g, width, height)
            val rows = finderRows(boxes, ink, width, height)
            if (rows.size > bands.size && inkIn(boxes, ink, width, height) >= FINDER_INK) {
                bands = rows
            }
        }
        if (bands.isEmpty()) return listOf(GrayCrop(read, width, height))
        if (!split || bands.size == 1) {
            bands = listOf(bands.maxBy { it.second - it.first })
        }
        dropUiBoxes(ink, soft, width, height, bands)
        val crops = ArrayList<GrayCrop>()
        for (i in bands.indices) {
            val top = bands[i].first
            val bottom = bands[i].second
            var cols0 = -1
            var cols1 = -1
            for (x in 0 until width) {
                var found = false
                for (y in top until bottom) {
                    if (soft[y * width + x]) {
                        found = true
                        break
                    }
                }
                if (found) {
                    if (cols0 < 0) cols0 = x
                    cols1 = x
                }
            }
            if (cols0 < 0) continue
            val th = bottom - top
            val up = if (i > 0) (bands[i - 1].second + top) / 2 else 0
            val down = if (i + 1 < bands.size) (bottom + bands[i + 1].first) / 2 else height
            val grow = max(1, (GROW * th).roundToInt())
            val left0 = cols0
            val right0 = cols1 + 1
            val need = max(1f, 0.003f * (right0 - left0))
            var t = top
            var b = bottom
            while (t > max(up, top - grow) && rowSum(soft, width, t - 1, left0, right0) >= need) t--
            while (b < min(down, bottom + grow) && rowSum(soft, width, b, left0, right0) >= need) b++
            var left = left0
            while (left > max(0, cols0 - grow) && colAny(soft, width, t, b, left - 1)) left--
            var right = right0
            while (right < min(width, cols1 + 1 + grow) && colAny(soft, width, t, b, right)) right++
            val bh = b - t
            val pv = max(2, (0.2 * bh).roundToInt())
            val ph = max(2, (0.4 * bh).roundToInt())
            val y0 = max(up, t - pv).coerceIn(0, height)
            val y1 = min(down, b + pv).coerceIn(y0, height)
            val x0 = max(0, left - ph).coerceIn(0, width)
            val x1 = (right + ph).coerceIn(x0, width)
            if (y1 <= y0 || x1 <= x0) continue
            crops.add(crop(read, width, x0, y0, x1, y1))
        }
        return crops.ifEmpty { listOf(GrayCrop(read, width, height)) }
    }

    /**
     * Removes empty tick boxes at the end of an option line (isolated square
     * outline set apart from the text) so they are not cropped into the line
     * image, where the reader can mistake them for letters or digits.
     */
    private fun dropUiBoxes(ink: BooleanArray, soft: BooleanArray, w: Int, h: Int, bands: List<Pair<Int, Int>>) {
        if (bands.isEmpty()) return
        val visited = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val comps = ArrayList<IntArray>() // x0, y0, x1, y1 inclusive
        for (start in 0 until w * h) {
            if (!ink[start] || visited[start]) continue
            var top = 0
            stack[top++] = start
            visited[start] = true
            var x0 = w
            var y0 = h
            var x1 = -1
            var y1 = -1
            while (top > 0) {
                val p = stack[--top]
                val x = p % w
                val y = p / w
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
                for (dy in -1..1) {
                    val yy = y + dy
                    if (yy < 0 || yy >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val xx = x + dx
                        if (xx < 0 || xx >= w) continue
                        val q = yy * w + xx
                        if (ink[q] && !visited[q]) {
                            visited[q] = true
                            stack[top++] = q
                        }
                    }
                }
            }
            comps.add(intArrayOf(x0, y0, x1, y1))
        }
        for ((top, bottom) in bands) {
            val th = (bottom - top).toFloat()
            if (th < 8f) continue
            val boxes = comps.filter {
                val cy = (it[1] + it[3]) / 2
                cy in top until bottom
            }
            if (boxes.size < 2) continue
            for (c in boxes) {
                val cw = (c[2] - c[0] + 1).toFloat()
                val ch = (c[3] - c[1] + 1).toFloat()
                if (cw < 0.35f * th || cw > 1.6f * th || ch < 0.35f * th || ch > 1.6f * th) continue
                val aspect = cw / ch
                if (aspect < 0.65f || aspect > 1.55f) continue
                var otherMin = w
                var otherMax = -1
                for (x in 0 until w) {
                    if (x in c[0]..c[2]) continue
                    var any = false
                    for (y in top until bottom) {
                        if (ink[y * w + x]) {
                            any = true
                            break
                        }
                    }
                    if (any) {
                        if (x < otherMin) otherMin = x
                        if (x > otherMax) otherMax = x
                    }
                }
                val gap = when {
                    otherMax < c[0] -> c[0] - otherMax - 1
                    otherMin > c[2] -> otherMin - c[2] - 1
                    else -> continue
                }
                if (gap >= 0.4f * th) {
                    for (y in c[1]..c[3]) {
                        val off = y * w
                        for (x in c[0]..c[2]) {
                            ink[off + x] = false
                            soft[off + x] = false
                        }
                    }
                }
            }
        }
    }

    /**
     * Drops dark borders that a phone photo or an imprecise crop can leave at
     * the edge (bezel/screen frame): a full-height band of dark columns at the
     * left or right would otherwise make every row look like it holds ink and
     * prevent text from being split into lines.
     */
    private fun clearDenseEdgeStrips(ink: BooleanArray, soft: BooleanArray, w: Int, h: Int) {
        fun clearColumn(x: Int) {
            for (y in 0 until h) {
                ink[y * w + x] = false
                soft[y * w + x] = false
            }
        }
        fun clearRow(y: Int) {
            val off = y * w
            for (x in 0 until w) {
                ink[off + x] = false
                soft[off + x] = false
            }
        }
        var x = w - 1
        while (x >= 0) {
            var count = 0
            for (y in 0 until h) if (ink[y * w + x]) count++
            if (count > 0.2 * h) {
                clearColumn(x)
                x--
            } else break
        }
        x = 0
        while (x < w) {
            var count = 0
            for (y in 0 until h) if (ink[y * w + x]) count++
            if (count > 0.2 * h) {
                clearColumn(x)
                x++
            } else break
        }
        var y = h - 1
        while (y >= 0) {
            var count = 0
            val off = y * w
            for (cx in 0 until w) if (ink[off + cx]) count++
            if (count > 0.2 * w) {
                clearRow(y)
                y--
            } else break
        }
        y = 0
        while (y < h) {
            var count = 0
            val off = y * w
            for (cx in 0 until w) if (ink[off + cx]) count++
            if (count > 0.2 * w) {
                clearRow(y)
                y++
            } else break
        }
    }

    private fun crop(src: IntArray, srcW: Int, x0: Int, y0: Int, x1: Int, y1: Int): GrayCrop {
        val w = x1 - x0
        val h = y1 - y0
        val out = IntArray(w * h)
        for (y in 0 until h) {
            System.arraycopy(src, (y0 + y) * srcW + x0, out, y * w, w)
        }
        return GrayCrop(out, w, h)
    }

    private fun rowSum(mask: BooleanArray, width: Int, y: Int, left: Int, right: Int): Float {
        var count = 0
        val off = y * width
        for (x in left until right) if (mask[off + x]) count++
        return count.toFloat()
    }

    private fun colAny(mask: BooleanArray, width: Int, top: Int, bottom: Int, x: Int): Boolean {
        for (y in top until bottom) if (mask[y * width + x]) return true
        return false
    }

    private fun scaleToHeight(crop: GrayCrop, targetHeight: Int): InkLine {
        val sw = crop.width
        val sh = crop.height
        val newWidth = max(8, min(MAX_WIDTH, (sw.toFloat() * targetHeight / sh).roundToInt()))
        val data = FloatArray(newWidth * targetHeight)
        for (dy in 0 until targetHeight) {
            val sy0 = dy.toDouble() * sh / targetHeight
            val sy1 = (dy + 1).toDouble() * sh / targetHeight
            val iy0 = floor(sy0).toInt().coerceIn(0, sh - 1)
            val iy1 = ceil(sy1).toInt().coerceIn(iy0 + 1, sh)
            for (dx in 0 until newWidth) {
                val sx0 = dx.toDouble() * sw / newWidth
                val sx1 = (dx + 1).toDouble() * sw / newWidth
                val ix0 = floor(sx0).toInt().coerceIn(0, sw - 1)
                val ix1 = ceil(sx1).toInt().coerceIn(ix0 + 1, sw)
                var sum = 0.0
                var weight = 0.0
                for (sy in iy0 until iy1) {
                    val wy = min(sy1, (sy + 1).toDouble()) - max(sy0, sy.toDouble())
                    if (wy <= 0) continue
                    val rowOff = sy * sw
                    for (sx in ix0 until ix1) {
                        val wx = min(sx1, (sx + 1).toDouble()) - max(sx0, sx.toDouble())
                        if (wx <= 0) continue
                        val wgt = wx * wy
                        sum += crop.data[rowOff + sx] * wgt
                        weight += wgt
                    }
                }
                val grayValue = if (weight > 0) sum / weight else 0.0
                data[dy * newWidth + dx] = (1.0 - grayValue / 255.0).toFloat().coerceIn(0f, 1f)
            }
        }
        return InkLine(data, newWidth)
    }

    // ------------------------------------------------- contrast & morphology

    private fun normalizeContrast(gray: IntArray, width: Int, height: Int, gentle: Boolean): IntArray {
        if (min(width, height) < 4) return gray.copyOf()
        var g = gray.copyOf()
        if (isDark(g)) {
            for (i in g.indices) g[i] = 255 - g[i]
        }
        if (min(width, height) >= 8) {
            val paper = paperMap(g, width, height)
            val pHist = histogram(paper)
            val pLo = percentileFromHist(pHist, paper.size, 0.05)
            val pHi = percentileFromHist(pHist, paper.size, 0.95)
            if (!gentle || pHi - pLo > UNEVEN) {
                val flat = IntArray(g.size)
                for (i in g.indices) {
                    val p = max(paper[i], 1).toFloat()
                    flat[i] = (g[i].toFloat() / p * 255f).roundToInt().coerceIn(0, 255)
                }
                g = flat
            }
        }
        val hist = histogram(g)
        val lo = percentileFromHist(hist, g.size, 0.01)
        val hi = percentileFromHist(hist, g.size, 0.99)
        if (!gentle || hi - lo < FAINT) {
            if (hi - lo >= 25) {
                val out = IntArray(g.size)
                val scale = 255.0 / (hi - lo)
                for (i in g.indices) {
                    out[i] = ((g[i] - lo) * scale).toInt().coerceIn(0, 255)
                }
                g = out
            }
        }
        return g
    }

    private fun isDark(gray: IntArray): Boolean {
        val hist = histogram(gray)
        val lo = percentileFromHist(hist, gray.size, 0.01)
        val hi = percentileFromHist(hist, gray.size, 0.99)
        if (hi - lo < 25) return false
        val mid = (lo + hi) / 2.0
        var above = 0
        for (v in gray) if (v > mid) above++
        return above.toDouble() / gray.size < 0.5
    }

    private fun histogram(src: IntArray): IntArray {
        val hist = IntArray(256)
        for (v in src) hist[v.coerceIn(0, 255)]++
        return hist
    }

    private fun percentile(src: IntArray, fraction: Double): Int =
        percentileFromHist(histogram(src), src.size, fraction).roundToInt().coerceIn(0, 255)

    private fun percentileFromHist(hist: IntArray, total: Int, fraction: Double): Double {
        if (total <= 0) return 0.0
        val pos = fraction * (total - 1)
        val loIdx = floor(pos).toInt().coerceIn(0, total - 1)
        val hiIdx = ceil(pos).toInt().coerceIn(0, total - 1)
        fun kth(k: Int): Int {
            var acc = 0
            for (v in 0..255) {
                acc += hist[v]
                if (acc > k) return v
            }
            return 255
        }
        val a = kth(loIdx).toDouble()
        val b = kth(hiIdx).toDouble()
        return a + (b - a) * (pos - floor(pos))
    }

    /**
     * Paper brightness without the text: close with a large ellipse then box
     * blur. Computed on a small copy (the map is very low frequency) and
     * upsampled, which keeps the morphology cheap on phone-sized photos.
     */
    private fun paperMap(gray: IntArray, width: Int, height: Int): IntArray {
        val minSide = min(width, height)
        val scale = min(1.0, 128.0 / minSide)
        val dw = max(3, (width * scale).roundToInt())
        val dh = max(3, (height * scale).roundToInt())
        val small = if (dw == width && dh == height) {
            gray.copyOf()
        } else {
            downsampleArea(gray, width, height, dw, dh)
        }
        val k = max(3, (min(dw, dh) / 3) or 1)
        val radius = k / 2
        val dilated = ellipseMorph(small, dw, dh, radius, dilate = true)
        val closed = ellipseMorph(dilated, dw, dh, radius, dilate = false)
        val blurred = boxBlur(closed, dw, dh, k)
        if (dw == width && dh == height) return blurred
        return upsampleBilinear(blurred, dw, dh, width, height)
    }

    private fun downsampleArea(src: IntArray, w: Int, h: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        for (dy in 0 until dh) {
            val sy0 = dy * h / dh
            val sy1 = max(sy0 + 1, (dy + 1) * h / dh)
            for (dx in 0 until dw) {
                val sx0 = dx * w / dw
                val sx1 = max(sx0 + 1, (dx + 1) * w / dw)
                var sum = 0L
                var count = 0
                for (sy in sy0 until min(sy1, h)) {
                    val off = sy * w
                    for (sx in sx0 until min(sx1, w)) {
                        sum += src[off + sx]
                        count++
                    }
                }
                out[dy * dw + dx] = if (count > 0) (sum / count).toInt() else 0
            }
        }
        return out
    }

    private fun upsampleBilinear(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        val x0 = IntArray(dw)
        val x1 = IntArray(dw)
        val fx = FloatArray(dw)
        for (x in 0 until dw) {
            val sx = ((x + 0.5) * sw / dw - 0.5).coerceIn(0.0, (sw - 1).toDouble())
            val ix = floor(sx).toInt()
            x0[x] = ix
            x1[x] = min(sw - 1, ix + 1)
            fx[x] = (sx - ix).toFloat()
        }
        for (y in 0 until dh) {
            val sy = ((y + 0.5) * sh / dh - 0.5).coerceIn(0.0, (sh - 1).toDouble())
            val iy = floor(sy).toInt()
            val iy1 = min(sh - 1, iy + 1)
            val fy = (sy - iy).toFloat()
            val row0 = iy * sw
            val row1 = iy1 * sw
            val outRow = y * dw
            for (x in 0 until dw) {
                val a = src[row0 + x0[x]] * (1 - fx[x]) + src[row0 + x1[x]] * fx[x]
                val b = src[row1 + x0[x]] * (1 - fx[x]) + src[row1 + x1[x]] * fx[x]
                out[outRow + x] = (a * (1 - fy) + b * fy).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    private fun boxBlur(src: IntArray, w: Int, h: Int, k: Int): IntArray {
        val radius = k / 2
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        val prefix = LongArray(max(w, h) + 1)
        for (y in 0 until h) {
            val row = y * w
            prefix[0] = 0
            for (x in 0 until w) prefix[x + 1] = prefix[x] + src[row + x]
            for (x in 0 until w) {
                val left = x - radius
                val right = x + radius
                val start = max(0, left)
                val end = min(w - 1, right)
                var sum = prefix[end + 1] - prefix[start]
                if (left < 0) sum += (0 - left).toLong() * src[row]
                if (right >= w) sum += (right - (w - 1)).toLong() * src[row + w - 1]
                tmp[row + x] = (sum / k).toInt()
            }
        }
        for (x in 0 until w) {
            prefix[0] = 0
            for (y in 0 until h) prefix[y + 1] = prefix[y] + tmp[y * w + x]
            for (y in 0 until h) {
                val top = y - radius
                val bottom = y + radius
                val start = max(0, top)
                val end = min(h - 1, bottom)
                var sum = prefix[end + 1] - prefix[start]
                if (top < 0) sum += (0 - top).toLong() * tmp[x]
                if (bottom >= h) sum += (bottom - (h - 1)).toLong() * tmp[(h - 1) * w + x]
                out[y * w + x] = (sum / k).toInt()
            }
        }
        return out
    }

    private fun ellipseMorph(src: IntArray, w: Int, h: Int, radius: Int, dilate: Boolean): IntArray {
        val init = if (dilate) 0 else 255
        val out = IntArray(w * h) { init }
        val rowResult = IntArray(w)
        val dq = IntArray(w)
        val r2 = radius * radius
        for (dy in -radius..radius) {
            val dx = floor(sqrt((r2 - dy * dy).toDouble())).toInt()
            val yStart = max(0, -dy)
            val yEnd = min(h - 1, h - 1 - dy)
            for (y in yStart..yEnd) {
                val row = (y + dy) * w
                // Sliding max or min over [x-dx, x+dx], clipped to the row.
                var head = 0
                var tail = 0
                var next = 0
                for (x in 0 until w) {
                    val right = min(w - 1, x + dx)
                    while (next <= right) {
                        val nv = src[row + next]
                        while (tail > head) {
                            val bv = src[row + dq[tail - 1]]
                            if (dilate) {
                                if (bv <= nv) tail-- else break
                            } else {
                                if (bv >= nv) tail-- else break
                            }
                        }
                        dq[tail++] = next
                        next++
                    }
                    val left = x - dx
                    while (head < tail && dq[head] < left) head++
                    rowResult[x] = src[row + dq[head]]
                }
                val outRow = y * w
                if (dilate) {
                    for (x in 0 until w) if (rowResult[x] > out[outRow + x]) out[outRow + x] = rowResult[x]
                } else {
                    for (x in 0 until w) if (rowResult[x] < out[outRow + x]) out[outRow + x] = rowResult[x]
                }
            }
        }
        return out
    }

    private fun medianBlur3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        val v = IntArray(9)
        for (y in 0 until h) {
            val ym = max(0, y - 1)
            val yp = min(h - 1, y + 1)
            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                var k = 0
                v[k++] = src[ym * w + xm]
                v[k++] = src[ym * w + x]
                v[k++] = src[ym * w + xp]
                v[k++] = src[y * w + xm]
                v[k++] = src[y * w + x]
                v[k++] = src[y * w + xp]
                v[k++] = src[yp * w + xm]
                v[k++] = src[yp * w + x]
                v[k++] = src[yp * w + xp]
                for (i in 1 until 9) {
                    val key = v[i]
                    var j = i - 1
                    while (j >= 0 && v[j] > key) {
                        v[j + 1] = v[j]
                        j--
                    }
                    v[j + 1] = key
                }
                out[y * w + x] = v[4]
            }
        }
        return out
    }

    private fun otsuThreshold(src: IntArray): Float {
        val hist = histogram(src)
        var sumAll = 0.0
        for (t in 0..255) sumAll += t.toDouble() * hist[t]
        var sumB = 0.0
        var wB = 0
        var best = 0.0
        var threshold = 128
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = src.size - wB
            if (wF == 0) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB
            val mF = (sumAll - sumB) / wF
            val between = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (between > best) {
                best = between
                threshold = t
            }
        }
        return threshold.toFloat()
    }

    private fun joined(mask: BooleanArray, seeds: BooleanArray, w: Int, h: Int): BooleanArray {
        val n = w * h
        val out = seeds.copyOf()
        val visited = BooleanArray(n)
        val stack = IntArray(n)
        var seedCount = 0
        for (i in 0 until n) if (seeds[i]) seedCount++
        for (i in 0 until n) {
            if (!seeds[i] || !mask[i] || visited[i]) continue
            var top = 0
            stack[top++] = i
            visited[i] = true
            while (top > 0) {
                val p = stack[--top]
                out[p] = true
                val x = p % w
                val y = p / w
                for (dy in -1..1) {
                    val yy = y + dy
                    if (yy < 0 || yy >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val xx = x + dx
                        if (xx < 0 || xx >= w) continue
                        val q = yy * w + xx
                        if (mask[q] && !visited[q]) {
                            visited[q] = true
                            stack[top++] = q
                        }
                    }
                }
            }
        }
        var outCount = 0
        for (i in 0 until n) if (out[i]) outCount++
        if (outCount > 0.3 * n && outCount > 3 * max(1, seedCount)) return seeds
        return out
    }

    private fun textBands(ink: BooleanArray, w: Int, h: Int): List<Pair<Int, Int>> {
        val rows = BooleanArray(h)
        val rowThreshold = max(1f, 0.003f * w)
        for (y in 0 until h) {
            var count = 0
            val off = y * w
            for (x in 0 until w) if (ink[off + x]) count++
            rows[y] = count > rowThreshold
        }
        val runs = ArrayList<Pair<Int, Int>>()
        var y = 0
        while (y < h) {
            if (!rows[y]) {
                y++
                continue
            }
            val start = y
            while (y < h && rows[y]) y++
            runs.add(start to y)
        }
        if (runs.isEmpty()) return emptyList()
        var tallest = runs.maxOf { it.second - it.first }
        val merged = ArrayList<IntArray>()
        merged.add(intArrayOf(runs[0].first, runs[0].second))
        for (i in 1 until runs.size) {
            val a = runs[i].first
            val b = runs[i].second
            if (a - merged.last()[1] <= max(1f, GAP * tallest)) {
                merged.last()[1] = b
            } else {
                merged.add(intArrayOf(a, b))
            }
        }
        val joinedRuns = merged.map { it[0] to it[1] }
        tallest = joinedRuns.maxOf { it.second - it.first }
        val bands = ArrayList<IntArray>()
        for ((a, b) in joinedRuns) {
            if (b - a >= 0.4f * tallest) bands.add(intArrayOf(a, b))
        }
        val small = joinedRuns.filter { it.second - it.first < 0.4f * tallest }
            .sortedBy { it.first - it.second }
        for ((a, b) in small) {
            var near: IntArray? = null
            var bestDist = Int.MAX_VALUE
            for (band in bands) {
                val dist = max(a - band[1], band[0] - b)
                if (dist < bestDist) {
                    bestDist = dist
                    near = band
                }
            }
            if (near != null && max(a - near[1], near[0] - b) <= 0.5f * (near[1] - near[0])) {
                near[0] = min(near[0], a)
                near[1] = max(near[1], b)
            } else if (b - a >= 0.25f * tallest) {
                bands.add(intArrayOf(a, b))
            }
        }
        bands.sortBy { it[0] }
        val full = bands.filter {
            !((it[0] == 0 || it[1] == h) && it[1] - it[0] < 0.75f * tallest)
        }
        val chosen = if (full.isNotEmpty()) full else bands
        return chosen.map { it[0] to it[1] }
    }

    private fun inkIn(boxes: List<FloatArray>, ink: BooleanArray, w: Int, h: Int): Float {
        var total = 0
        for (i in ink.indices) if (ink[i]) total++
        if (total == 0) return 0f
        val inside = BooleanArray(ink.size)
        for (box in boxes) {
            val x0 = max(0, floor(box[0].toDouble()).toInt()).coerceAtMost(w)
            val x1 = min(box[2].toDouble().let { ceil(it).toInt() }, w)
            val y0 = max(0, floor(box[1].toDouble()).toInt()).coerceAtMost(h)
            val y1 = min(box[3].toDouble().let { ceil(it).toInt() }, h)
            for (y in y0 until y1) {
                val off = y * w
                for (x in x0 until x1) inside[off + x] = true
            }
        }
        var hit = 0
        for (i in ink.indices) if (ink[i] && inside[i]) hit++
        return hit.toFloat() / total
    }

    private fun finderRows(boxes: List<FloatArray>, ink: BooleanArray, w: Int, h: Int): List<Pair<Int, Int>> {
        val rows = ArrayList<DoubleArray>()
        for (b in boxes.sortedBy { it[1] - it[3] }) {
            var merged = false
            for (r in rows) {
                val overlap = min(r[1], b[3].toDouble()) - max(r[0], b[1].toDouble())
                if (overlap >= 0.5 * min(r[1] - r[0], (b[3] - b[1]).toDouble())) {
                    r[0] = min(r[0], b[1].toDouble())
                    r[1] = max(r[1], b[3].toDouble())
                    merged = true
                    break
                }
            }
            if (!merged) rows.add(doubleArrayOf(b[1].toDouble(), b[3].toDouble()))
        }
        if (rows.isEmpty()) return emptyList()
        val tallest = rows.maxOf { it[1] - it[0] }
        var kept = rows.filter { it[1] - it[0] >= 0.4 * tallest }
        kept = kept.sortedBy { it[0] }
        val filtered = kept.filter { !((it[0] <= 1 || it[1] >= h - 1) && it[1] - it[0] < 0.75 * tallest) }
        if (filtered.isNotEmpty()) kept = filtered
        if (kept.isEmpty()) return emptyList()
        val cuts = ArrayList<Int>()
        cuts.add(0)
        for (i in 0 until kept.size - 1) {
            cuts.add(((kept[i][1] + kept[i + 1][0]) / 2.0).roundToInt())
        }
        cuts.add(h)
        val out = ArrayList<Pair<Int, Int>>()
        for (i in kept.indices) {
            val r = kept[i]
            val margin = 0.15 * (r[1] - r[0])
            var top = max(cuts[i], (r[0] - margin).toInt())
            var bottom = min(cuts[i + 1], ceil(r[1] + margin).toInt())
            top = top.coerceIn(0, h)
            bottom = bottom.coerceIn(top, h)
            var first = -1
            var last = -1
            for (y in top until bottom) {
                var any = false
                val off = y * w
                for (x in 0 until w) if (ink[off + x]) {
                    any = true
                    break
                }
                if (any) {
                    if (first < 0) first = y
                    last = y
                }
            }
            if (first >= 0) out.add(first to last + 1)
        }
        return out
    }

    // ------------------------------------------------------------- line finder

    private fun detectLines(gray: IntArray, width: Int, height: Int): List<FloatArray> {
        if (finder == null) return emptyList()
        if (height < SMALL) {
            val padded = IntArray((width + 2 * MARGIN) * (height + 2 * MARGIN))
            val pw = width + 2 * MARGIN
            val ph = height + 2 * MARGIN
            for (y in 0 until ph) {
                val sy = (y - MARGIN).coerceIn(0, height - 1)
                for (x in 0 until pw) {
                    val sx = (x - MARGIN).coerceIn(0, width - 1)
                    padded[y * pw + x] = gray[sy * width + sx]
                }
            }
            val scale = min(MAX_ZOOM, SMALL / ph.toDouble())
            val bw = (pw * scale).roundToInt().coerceAtLeast(1)
            val bh = (ph * scale).roundToInt().coerceAtLeast(1)
            val big = resizeBilinear(padded, pw, ph, bw, bh)
            val boxes = ArrayList<FloatArray>()
            for (b in detectLinesRaw(big, bw, bh)) {
                val x0 = max(0.0, b[0] / scale - MARGIN)
                val y0 = max(0.0, b[1] / scale - MARGIN)
                val x1 = min(width.toDouble(), b[2] / scale - MARGIN)
                val y1 = min(height.toDouble(), b[3] / scale - MARGIN)
                if (x1 - x0 >= 2 && y1 - y0 >= 2) {
                    boxes.add(floatArrayOf(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat()))
                }
            }
            return boxes
        }
        return detectLinesRaw(gray, width, height)
    }

    private fun resizeBilinear(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        if (sw == dw && sh == dh) return src.copyOf()
        val out = IntArray(dw * dh)
        for (y in 0 until dh) {
            val sy = ((y + 0.5) * sh / dh - 0.5).coerceIn(0.0, (sh - 1).toDouble())
            val iy = floor(sy).toInt()
            val iy1 = min(sh - 1, iy + 1)
            val fy = (sy - iy).toFloat()
            for (x in 0 until dw) {
                val sx = ((x + 0.5) * sw / dw - 0.5).coerceIn(0.0, (sw - 1).toDouble())
                val ix = floor(sx).toInt()
                val ix1 = min(sw - 1, ix + 1)
                val fx = (sx - ix).toFloat()
                val a = src[iy * sw + ix] * (1 - fx) + src[iy * sw + ix1] * fx
                val b = src[iy1 * sw + ix] * (1 - fx) + src[iy1 * sw + ix1] * fx
                out[y * dw + x] = (a * (1 - fy) + b * fy).roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    private fun detectLinesRaw(gray: IntArray, width: Int, height: Int): List<FloatArray> {
        val session = finder ?: return emptyList()
        val ratio = if (max(width, height) > DET_LONG_SIDE) DET_LONG_SIDE.toDouble() / max(width, height) else 1.0
        val rawH = (height * ratio).toInt()
        val rawW = (width * ratio).toInt()
        val rh = max(32, ((rawH / 32.0).roundToInt()) * 32)
        val rw = max(32, ((rawW / 32.0).roundToInt()) * 32)
        val resized = if (rw == width && rh == height) gray else resizeBilinear(gray, width, height, rw, rh)
        val plane = rw * rh
        val input = FloatArray(3 * plane)
        for (y in 0 until rh) {
            val row = y * rw
            for (x in 0 until rw) {
                val v = resized[row + x] / 255f
                input[row + x] = (v - DET_MEAN[0]) / DET_STD[0]
                input[plane + row + x] = (v - DET_MEAN[1]) / DET_STD[1]
                input[2 * plane + row + x] = (v - DET_MEAN[2]) / DET_STD[2]
            }
        }
        val inputName = session.inputNames.firstOrNull() ?: "x"
        val tensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(input),
            longArrayOf(1L, 3L, rh.toLong(), rw.toLong())
        )
        val prob: Array<FloatArray>
        try {
            session.run(mapOf(inputName to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                prob = (result[0].value as Array<Array<Array<FloatArray>>>)[0][0]
            }
        } finally {
            tensor.close()
        }
        return boxesFromProb(prob, width, height)
    }

    private fun boxesFromProb(prob: Array<FloatArray>, width: Int, height: Int): List<FloatArray> {
        val pH = prob.size
        if (pH == 0) return emptyList()
        val pW = prob[0].size
        val n = pH * pW
        val visited = BooleanArray(n)
        val stack = IntArray(n)
        val sx = width.toDouble() / pW
        val sy = height.toDouble() / pH
        val boxes = ArrayList<FloatArray>()
        for (start in 0 until n) {
            if (visited[start]) continue
            val sxp = start % pW
            val syp = start / pW
            if (prob[syp][sxp] <= DET_THRESHOLD) continue
            var top = 0
            stack[top++] = start
            visited[start] = true
            var area = 0
            var minX = pW
            var maxX = -1
            var minY = pH
            var maxY = -1
            var sumProb = 0.0
            while (top > 0) {
                val p = stack[--top]
                val x = p % pW
                val y = p / pW
                area++
                sumProb += prob[y][x]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    val yy = y + dy
                    if (yy < 0 || yy >= pH) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val xx = x + dx
                        if (xx < 0 || xx >= pW) continue
                        val q = yy * pW + xx
                        if (!visited[q] && prob[yy][xx] > DET_THRESHOLD) {
                            visited[q] = true
                            stack[top++] = q
                        }
                    }
                }
            }
            val bw = (maxX - minX + 1).toDouble()
            val bh = (maxY - minY + 1).toDouble()
            if (min(bw, bh) < DET_MIN_SIZE) continue
            if (sumProb / area < DET_BOX_THRESHOLD) continue
            val perimeter = 2.0 * (bw + bh)
            if (perimeter <= 0.0) continue
            val distance = area * DET_UNCLIP_RATIO / perimeter
            val x0 = (minX - distance) * sx
            val y0 = (minY - distance) * sy
            val x1 = (maxX + 1 + distance) * sx
            val y1 = (maxY + 1 + distance) * sy
            if (min(bw + 2 * distance, bh + 2 * distance) < DET_MIN_SIZE + 2) continue
            val bx0 = x0.roundToInt().coerceIn(0, width)
            val by0 = y0.roundToInt().coerceIn(0, height)
            val bx1 = x1.roundToInt().coerceIn(0, width)
            val by1 = y1.roundToInt().coerceIn(0, height)
            if (bx1 - bx0 >= 2 && by1 - by0 >= 2) {
                boxes.add(floatArrayOf(bx0.toFloat(), by0.toFloat(), bx1.toFloat(), by1.toFloat()))
            }
            if (boxes.size >= DET_MAX_CANDIDATES) break
        }
        return boxes
    }

    companion object {
        private const val MAX_WIDTH = 1600
        private const val BATCH_PIXELS = 64 * 1024
        private const val PAD_RIGHT = 16
        private const val FLATTEN = true
        private const val UNEVEN = 40.0
        private const val INK_LEVEL = 0.5f
        private const val GROW = 0.3f
        private const val GAP = 0.15f
        private const val FAINT = 100.0
        private const val THIN = true
        private const val FINDER_INK = 0.6f

        private const val SMALL = 160
        private const val MAX_ZOOM = 4.0
        private const val MARGIN = 8
        private const val DET_LONG_SIDE = 960
        private const val DET_THRESHOLD = 0.3f
        private const val DET_BOX_THRESHOLD = 0.6
        private const val DET_UNCLIP_RATIO = 1.5
        private const val DET_MAX_CANDIDATES = 1000
        private const val DET_MIN_SIZE = 3.0
        private val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
