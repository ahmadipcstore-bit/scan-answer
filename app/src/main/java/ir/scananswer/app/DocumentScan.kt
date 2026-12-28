package ir.scananswer.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Dependency-free document detector and perspective cropper.
 *
 * Detection pipeline:
 *  1. Three candidate masks are built on a downscaled copy of the photo:
 *     bright region (Otsu), dark region (Otsu), and "different from the
 *     background border colour" (works well even with coloured desks and
 *     uneven lighting).
 *  2. For every large page-like connected component, a four-corner
 *     quadrilateral is extracted from its convex hull.
 *  3. Each side is refined by fitting a total-least-squares line to the real
 *     boundary pixels near that side, and corners become the intersections of
 *     those lines (sub-pixel accuracy instead of picking extreme hull pixels).
 *  4. Candidates are scored with Sobel edge support along the quad edges plus
 *     area/rectangularity priors, and the best one wins.
 *
 * The result is a normalized quad ordered clockwise:
 * [topLeftX, topLeftY, topRightX, topRightY,
 *  bottomRightX, bottomRightY, bottomLeftX, bottomLeftY].
 */
object DocumentScan {

    private const val SAMPLE_MAX = 480

    private data class FloatPoint(val x: Float, val y: Float)
    private data class FitLine(val px: Float, val py: Float, val dx: Float, val dy: Float)

    /** Returns a normalized document quad, or null when no page is found. */
    fun detect(bitmap: Bitmap): FloatArray? {
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 32 || srcH < 32) return null

        val scale = min(1f, SAMPLE_MAX.toFloat() / max(srcW, srcH))
        val w = max(32, (srcW * scale).roundToInt())
        val h = max(32, (srcH * scale).roundToInt())
        val small = Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== bitmap) small.recycle()

        val n = w * h
        val red = IntArray(n)
        val green = IntArray(n)
        val blue = IntArray(n)
        val gray = IntArray(n)
        val hist = IntArray(256)
        for (i in 0 until n) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            red[i] = r
            green[i] = g
            blue[i] = b
            val y = (0.299f * r + 0.587f * g + 0.114f * b).roundToInt().coerceIn(0, 255)
            gray[i] = y
            hist[y]++
        }
        val otsu = otsuThreshold(hist, n)
        val blurred = boxBlur3(gray, w, h)
        val gradient = sobelMagnitude(blurred, w, h)

        val masks = ArrayList<BooleanArray>(3)
        masks.add(BooleanArray(n) { gray[it] > otsu })
        masks.add(BooleanArray(n) { gray[it] <= otsu })
        backgroundMask(red, green, blue, w, h)?.let { masks.add(it) }

        val diag = hypot(w.toFloat(), h.toFloat())
        var bestQuadPx: FloatArray? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for (mask in masks) {
            val candidate = bestQuadInMask(mask, gray, gradient, w, h, diag) ?: continue
            if (candidate.second > bestScore) {
                bestScore = candidate.second
                bestQuadPx = candidate.first
            }
        }
        val q = bestQuadPx ?: return null

        // Normalize, slightly expand around the quad centroid so the exact
        // paper edge is never clipped, and clamp to the image.
        var cx = 0f
        var cy = 0f
        for (i in 0 until 4) {
            cx += q[i * 2]
            cy += q[i * 2 + 1]
        }
        cx /= 4f
        cy /= 4f
        val expand = 1.004f
        return FloatArray(8) { idx ->
            val value = if (idx % 2 == 0) {
                val center = cx
                val v = center + (q[idx] - center) * expand
                v / w
            } else {
                val center = cy
                val v = center + (q[idx] - center) * expand
                v / h
            }
            value.coerceIn(0f, 1f)
        }
    }

    private fun otsuThreshold(hist: IntArray, total: Int): Int {
        var sumAll = 0.0
        for (t in 0..255) sumAll += t.toDouble() * hist[t]
        var sumB = 0.0
        var wB = 0
        var best = 0.0
        var threshold = 128
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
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
        return threshold
    }

    private fun boxBlur3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0
                for (dy in -1..1) {
                    val yy = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val xx = (x + dx).coerceIn(0, w - 1)
                        sum += src[yy * w + xx]
                    }
                }
                out[y * w + x] = sum / 9
            }
        }
        return out
    }

    private fun sobelMagnitude(gray: IntArray, w: Int, h: Int): FloatArray {
        val grad = FloatArray(gray.size)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                val tl = gray[i - w - 1]
                val tc = gray[i - w]
                val tr = gray[i - w + 1]
                val ml = gray[i - 1]
                val mr = gray[i + 1]
                val bl = gray[i + w - 1]
                val bc = gray[i + w]
                val br = gray[i + w + 1]
                val gx = (tr + 2 * mr + br) - (tl + 2 * ml + bl)
                val gy = (bl + 2 * bc + br) - (tl + 2 * tc + tr)
                grad[i] = hypot(gx.toFloat(), gy.toFloat()) * 0.25f
            }
        }
        return grad
    }

    /** Mask of pixels whose colour differs from the typical border colour. */
    private fun backgroundMask(
        red: IntArray,
        green: IntArray,
        blue: IntArray,
        w: Int,
        h: Int
    ): BooleanArray? {
        val n = w * h
        val band = max(2, min(w, h) / 40)
        val histR = IntArray(256)
        val histG = IntArray(256)
        val histB = IntArray(256)
        var sampleCount = 0
        for (y in 0 until h) {
            for (d in 0 until band) {
                val x1 = d.coerceAtMost(w - 1)
                val x2 = (w - 1 - d).coerceAtLeast(0)
                val i1 = y * w + x1
                val i2 = y * w + x2
                histR[red[i1]]++; histG[green[i1]]++; histB[blue[i1]]++
                histR[red[i2]]++; histG[green[i2]]++; histB[blue[i2]]++
                sampleCount += 2
            }
        }
        for (x in 0 until w) {
            for (d in 0 until band) {
                val y1 = d.coerceAtMost(h - 1)
                val y2 = (h - 1 - d).coerceAtLeast(0)
                val i1 = y1 * w + x
                val i2 = y2 * w + x
                histR[red[i1]]++; histG[green[i1]]++; histB[blue[i1]]++
                histR[red[i2]]++; histG[green[i2]]++; histB[blue[i2]]++
                sampleCount += 2
            }
        }
        if (sampleCount == 0) return null
        fun median(hist: IntArray): Int {
            var acc = 0
            val target = sampleCount / 2
            for (v in 0..255) {
                acc += hist[v]
                if (acc >= target) return v
            }
            return 128
        }
        val mr = median(histR).toFloat()
        val mg = median(histG).toFloat()
        val mb = median(histB).toFloat()

        // Measure how much the border itself varies (patterned table, etc.).
        var sumDist = 0.0
        var sumSq = 0.0
        var cnt = 0
        fun addDist(i: Int) {
            val dr = red[i] - mr
            val dg = green[i] - mg
            val db = blue[i] - mb
            val d = sqrt(dr * dr + dg * dg + db * db).toDouble()
            sumDist += d
            sumSq += d * d
            cnt++
        }
        for (y in 0 until h) {
            for (d in 0 until band) {
                addDist(y * w + d.coerceAtMost(w - 1))
                addDist(y * w + (w - 1 - d).coerceAtLeast(0))
            }
        }
        for (x in 0 until w) {
            for (d in 0 until band) {
                addDist(d.coerceAtMost(h - 1) * w + x)
                addDist((h - 1 - d).coerceAtLeast(0) * w + x)
            }
        }
        if (cnt == 0) return null
        val meanDist = sumDist / cnt
        val variance = (sumSq / cnt - meanDist * meanDist).coerceAtLeast(0.0)
        val stdDist = sqrt(variance)
        var threshold = (meanDist + 2.0 * stdDist + 16.0).toFloat()
        threshold = threshold.coerceIn(26f, 115f)

        val mask = BooleanArray(n)
        val t2 = threshold * threshold
        for (i in 0 until n) {
            val dr = red[i] - mr
            val dg = green[i] - mg
            val db = blue[i] - mb
            mask[i] = dr * dr + dg * dg + db * db > t2
        }
        return mask
    }

    private fun bestQuadInMask(
        mask: BooleanArray,
        gray: IntArray,
        gradient: FloatArray,
        w: Int,
        h: Int,
        diag: Float
    ): Pair<FloatArray, Float>? {
        val n = w * h
        val visited = BooleanArray(n)
        val stack = IntArray(n)
        val members = IntArray(n)
        val imageArea = n.toFloat()
        var bestQuad: FloatArray? = null
        var bestScore = Float.NEGATIVE_INFINITY

        for (start in 0 until n) {
            if (!mask[start] || visited[start]) continue
            var top = 0
            var count = 0
            stack[top++] = start
            visited[start] = true
            var minX = w
            var maxX = -1
            var minY = h
            var maxY = -1

            while (top > 0) {
                val p = stack[--top]
                members[count++] = p
                val x = p % w
                val y = p / w
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0) {
                    val q = p - 1
                    if (mask[q] && !visited[q]) {
                        visited[q] = true
                        stack[top++] = q
                    }
                }
                if (x < w - 1) {
                    val q = p + 1
                    if (mask[q] && !visited[q]) {
                        visited[q] = true
                        stack[top++] = q
                    }
                }
                if (y > 0) {
                    val q = p - w
                    if (mask[q] && !visited[q]) {
                        visited[q] = true
                        stack[top++] = q
                    }
                }
                if (y < h - 1) {
                    val q = p + w
                    if (mask[q] && !visited[q]) {
                        visited[q] = true
                        stack[top++] = q
                    }
                }
            }

            val area = count.toFloat()
            if (area < imageArea * 0.07f) continue
            val bboxW = (maxX - minX + 1).toFloat()
            val bboxH = (maxY - minY + 1).toFloat()
            if (bboxW < w * 0.14f || bboxH < h * 0.14f) continue
            val fill = area / (bboxW * bboxH)
            if (fill < 0.28f) continue

            val boundary = ArrayList<Pair<Int, Int>>()
            for (k in 0 until count) {
                val p = members[k]
                val x = p % w
                val y = p / w
                if (x == 0 || x == w - 1 || y == 0 || y == h - 1 ||
                    !mask[p - 1] || !mask[p + 1] || !mask[p - w] || !mask[p + w]
                ) {
                    boundary.add(Pair(x, y))
                }
            }
            if (boundary.size < 8) continue
            val hull = convexHull(boundary)
            if (hull.size < 4) continue
            val corners = quadFromHull(hull) ?: continue
            var quad = orderClockwiseFromTopLeft(corners)
            if (!isConvexAndSane(quad, w, h)) continue

            quad = refineQuad(quad, boundary, w, h, diag) ?: quad
            if (!isConvexAndSane(quad, w, h)) continue
            val ratio = polygonArea(quad) / imageArea
            if (ratio < 0.07f || ratio > 1.06f) continue

            val score = scoreQuad(quad, gradient, w, h, ratio, fill)
            if (score > bestScore) {
                bestScore = score
                bestQuad = quad
            }
        }
        return bestQuad?.let { it to bestScore }
    }

    private fun convexHull(pts: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val sorted = pts.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (sorted.size <= 2) return sorted
        fun cross(o: Pair<Int, Int>, a: Pair<Int, Int>, b: Pair<Int, Int>): Int =
            (a.first - o.first) * (b.second - o.second) -
                (a.second - o.second) * (b.first - o.first)

        val lower = ArrayList<Pair<Int, Int>>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<Pair<Int, Int>>()
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    /** Four extreme points of the hull: farthest pair as a diagonal, then the
     *  farthest hull point on each side of that diagonal. */
    private fun quadFromHull(hull: List<Pair<Int, Int>>): List<FloatPoint>? {
        if (hull.size < 4) return null
        var aIdx = 0
        var bIdx = 1
        var best = -1L
        for (i in hull.indices) {
            for (j in i + 1 until hull.size) {
                val dx = (hull[i].first - hull[j].first).toLong()
                val dy = (hull[i].second - hull[j].second).toLong()
                val d = dx * dx + dy * dy
                if (d > best) {
                    best = d
                    aIdx = i
                    bIdx = j
                }
            }
        }
        val a = hull[aIdx]
        val b = hull[bIdx]
        var c: FloatPoint? = null
        var d: FloatPoint? = null
        var bestPos = 0f
        var bestNeg = 0f
        val lineLen = hypot((b.first - a.first).toFloat(), (b.second - a.second).toFloat())
        if (lineLen < 1f) return null
        for (p in hull) {
            val cross = ((b.first - a.first) * (p.second - a.second) -
                (b.second - a.second) * (p.first - a.first)).toFloat()
            val dist = abs(cross) / lineLen
            if (cross > 0f && dist > bestPos) {
                bestPos = dist
                c = FloatPoint(p.first.toFloat(), p.second.toFloat())
            } else if (cross < 0f && dist > bestNeg) {
                bestNeg = dist
                d = FloatPoint(p.first.toFloat(), p.second.toFloat())
            }
        }
        if (c == null || d == null) return null
        if (bestPos < 2f || bestNeg < 2f) return null
        return listOf(
            FloatPoint(a.first.toFloat(), a.second.toFloat()),
            FloatPoint(b.first.toFloat(), b.second.toFloat()),
            c,
            d
        )
    }

    /** Rising atan2 order with y pointing down is clockwise on screen. */
    private fun orderClockwiseFromTopLeft(points: List<FloatPoint>): FloatArray {
        val cx = points.sumOf { it.x.toDouble() }.toFloat() / points.size
        val cy = points.sumOf { it.y.toDouble() }.toFloat() / points.size
        val sorted = points.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        var start = 0
        var best = Float.MAX_VALUE
        for (i in sorted.indices) {
            val s = sorted[i].x + sorted[i].y
            if (s < best) {
                best = s
                start = i
            }
        }
        val ordered = List(sorted.size) { sorted[(start + it) % sorted.size] }
        return floatArrayOf(
            ordered[0].x, ordered[0].y,
            ordered[1].x, ordered[1].y,
            ordered[2].x, ordered[2].y,
            ordered[3].x, ordered[3].y
        )
    }

    /**
     * Refines the four sides by fitting lines to nearby boundary pixels and
     * intersecting adjacent lines.
     */
    private fun refineQuad(
        initial: FloatArray,
        boundary: List<Pair<Int, Int>>,
        w: Int,
        h: Int,
        diag: Float
    ): FloatArray? {
        var current = initial.copyOf()
        for (iteration in 0..1) {
            val band = max(2.5f, diag * if (iteration == 0) 0.022f else 0.012f)
            val lines = arrayOfNulls<FitLine>(4)
            for (side in 0..3) {
                val j = (side + 1) % 4
                val x1 = current[side * 2]
                val y1 = current[side * 2 + 1]
                val x2 = current[j * 2]
                val y2 = current[j * 2 + 1]
                val vx = x2 - x1
                val vy = y2 - y1
                val len = hypot(vx, vy)
                if (len < 2f) continue
                val ux = vx / len
                val uy = vy / len
                val nx = -uy
                val ny = ux
                val xs = ArrayList<Float>()
                val ys = ArrayList<Float>()
                for ((pxi, pyi) in boundary) {
                    val px = pxi.toFloat()
                    val py = pyi.toFloat()
                    val dx = px - x1
                    val dy = py - y1
                    val perp = abs(dx * nx + dy * ny)
                    if (perp > band) continue
                    val t = (dx * ux + dy * uy) / len
                    if (t < -0.04f || t > 1.04f) continue
                    xs.add(px)
                    ys.add(py)
                }
                if (xs.size >= 6) {
                    fitLine(xs, ys)?.let { lines[side] = it }
                }
            }
            val next = FloatArray(8)
            for (i in 0..3) {
                val prev = (i + 3) % 4
                val l1 = lines[prev]
                val l2 = lines[i]
                val inter = if (l1 != null && l2 != null) intersectLines(l1, l2) else null
                if (inter != null) {
                    next[i * 2] = inter.first
                    next[i * 2 + 1] = inter.second
                } else {
                    next[i * 2] = current[i * 2]
                    next[i * 2 + 1] = current[i * 2 + 1]
                }
            }
            val maxMove = max(w, h) * 0.10f
            var ok = isConvexAndSane(next, w, h)
            if (ok) {
                for (i in 0 until 4) {
                    val x = next[i * 2]
                    val y = next[i * 2 + 1]
                    if (x < -w * 0.04f || x > w * 1.04f || y < -h * 0.04f || y > h * 1.04f) {
                        ok = false
                        break
                    }
                    if (hypot(x - initial[i * 2], y - initial[i * 2 + 1]) > maxMove) {
                        ok = false
                        break
                    }
                }
            }
            if (!ok) break
            current = next
        }
        return current
    }

    private fun fitLine(xs: ArrayList<Float>, ys: ArrayList<Float>): FitLine? {
        var line = pcaLine(xs, ys) ?: return null
        // Second pass: drop outlier boundary pixels (text, shadows) around the
        // fitted line and refit.
        val residuals = FloatArray(xs.size) { i ->
            abs((xs[i] - line!!.px) * (-line.dy) + (ys[i] - line.py) * line.dx)
        }
        val sorted = residuals.sortedArray()
        val median = sorted[sorted.size / 2]
        val limit = max(1.3f, median * 2.4f)
        val inX = ArrayList<Float>()
        val inY = ArrayList<Float>()
        for (i in xs.indices) {
            if (residuals[i] <= limit) {
                inX.add(xs[i])
                inY.add(ys[i])
            }
        }
        if (inX.size >= 6) {
            pcaLine(inX, inY)?.let { line = it }
        }
        return line
    }

    private fun pcaLine(xs: ArrayList<Float>, ys: ArrayList<Float>): FitLine? {
        val n = xs.size
        if (n < 2) return null
        var mx = 0f
        var my = 0f
        for (i in 0 until n) {
            mx += xs[i]
            my += ys[i]
        }
        mx /= n
        my /= n
        var sxx = 0f
        var syy = 0f
        var sxy = 0f
        for (i in 0 until n) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        val theta = 0.5f * atan2(2f * sxy, sxx - syy)
        val dx = cos(theta)
        val dy = sin(theta)
        if (!dx.isFinite() || !dy.isFinite()) return null
        return FitLine(mx, my, dx, dy)
    }

    private fun intersectLines(a: FitLine, b: FitLine): Pair<Float, Float>? {
        val det = a.dx * b.dy - a.dy * b.dx
        if (abs(det) < 1e-4f) return null
        val dx = b.px - a.px
        val dy = b.py - a.py
        val t = (dx * b.dy - dy * b.dx) / det
        val x = a.px + a.dx * t
        val y = a.py + a.dy * t
        if (!x.isFinite() || !y.isFinite()) return null
        return x to y
    }

    private fun scoreQuad(
        q: FloatArray,
        gradient: FloatArray,
        w: Int,
        h: Int,
        areaRatio: Float,
        fill: Float
    ): Float {
        var edgeTotal = 0f
        for (side in 0..3) {
            val j = (side + 1) % 4
            val x1 = q[side * 2]
            val y1 = q[side * 2 + 1]
            val x2 = q[j * 2]
            val y2 = q[j * 2 + 1]
            val samples = 24
            var sideSum = 0f
            for (s in 1 until samples) {
                val t = s.toFloat() / samples
                val x = x1 + (x2 - x1) * t
                val y = y1 + (y2 - y1) * t
                sideSum += maxGradientNear(gradient, w, h, x, y)
            }
            edgeTotal += sideSum / (samples - 1)
        }
        val edge = edgeTotal / 4f
        var score = min(edge, 500f) * 0.30f + areaRatio * 140f + fill * 90f
        var borderCorners = 0
        val marginX = w * 0.012f
        val marginY = h * 0.012f
        for (i in 0..3) {
            val x = q[i * 2]
            val y = q[i * 2 + 1]
            if (x <= marginX || x >= w - 1 - marginX || y <= marginY || y >= h - 1 - marginY) {
                borderCorners++
            }
        }
        score -= borderCorners * 50f
        return score
    }

    private fun maxGradientNear(
        gradient: FloatArray,
        w: Int,
        h: Int,
        x: Float,
        y: Float
    ): Float {
        val cx = x.roundToInt().coerceIn(0, w - 1)
        val cy = y.roundToInt().coerceIn(0, h - 1)
        var maxValue = 0f
        for (dy in -1..1) {
            val yy = (cy + dy).coerceIn(0, h - 1)
            for (dx in -1..1) {
                val xx = (cx + dx).coerceIn(0, w - 1)
                val v = gradient[yy * w + xx]
                if (v > maxValue) maxValue = v
            }
        }
        return maxValue
    }

    private fun polygonArea(q: FloatArray): Float {
        var sum = 0f
        val n = q.size / 2
        for (i in 0 until n) {
            val x1 = q[i * 2]
            val y1 = q[i * 2 + 1]
            val x2 = q[((i + 1) % n) * 2]
            val y2 = q[((i + 1) % n) * 2 + 1]
            sum += x1 * y2 - x2 * y1
        }
        return abs(sum) * 0.5f
    }

    private fun sideLengths(q: FloatArray): FloatArray = FloatArray(4) { i ->
        val j = (i + 1) % 4
        hypot(q[j * 2] - q[i * 2], q[j * 2 + 1] - q[i * 2 + 1])
    }

    private fun isConvexAndSane(q: FloatArray, w: Int, h: Int): Boolean {
        val minSide = min(w, h) * 0.06f
        val sides = sideLengths(q)
        if (sides.any { it < minSide }) return false
        var sign = 0
        for (i in 0 until 4) {
            val x1 = q[i * 2]
            val y1 = q[i * 2 + 1]
            val x2 = q[((i + 1) % 4) * 2]
            val y2 = q[((i + 1) % 4) * 2 + 1]
            val x3 = q[((i + 2) % 4) * 2]
            val y3 = q[((i + 2) % 4) * 2 + 1]
            val cross = (x2 - x1) * (y3 - y2) - (y2 - y1) * (x3 - x2)
            if (abs(cross) < 1e-3f) return false
            val s = if (cross > 0) 1 else -1
            if (sign == 0) sign = s else if (sign != s) return false
        }
        return true
    }

    /**
     * Warps the selected quad to an upright rectangle (perspective correction)
     * so the page fills the output image.
     */
    fun warp(bitmap: Bitmap, quadNorm: FloatArray): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val src = floatArrayOf(
            quadNorm[0] * w, quadNorm[1] * h,
            quadNorm[2] * w, quadNorm[3] * h,
            quadNorm[4] * w, quadNorm[5] * h,
            quadNorm[6] * w, quadNorm[7] * h
        )
        val top = hypot(src[2] - src[0], src[3] - src[1])
        val bottom = hypot(src[4] - src[6], src[5] - src[7])
        val left = hypot(src[6] - src[0], src[7] - src[1])
        val right = hypot(src[4] - src[2], src[5] - src[3])
        var outW = max(top, bottom).roundToInt().coerceAtLeast(64)
        var outH = max(left, right).roundToInt().coerceAtLeast(64)
        val limit = 2800f
        val s = min(1f, limit / max(outW, outH))
        if (s < 1f) {
            outW = (outW * s).roundToInt().coerceAtLeast(64)
            outH = (outH * s).roundToInt().coerceAtLeast(64)
        }
        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )
        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(src, 0, dst, 0, 4)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        if (ok) {
            canvas.drawBitmap(bitmap, matrix, paint)
        } else {
            // Degenerate quad: fall back to its bounding box.
            val xs = floatArrayOf(src[0], src[2], src[4], src[6])
            val ys = floatArrayOf(src[1], src[3], src[5], src[7])
            val bx = xs.min().toInt().coerceIn(0, w - 1)
            val by = ys.min().toInt().coerceIn(0, h - 1)
            val bw = (xs.max().toInt() - bx).coerceIn(1, w - bx)
            val bh = (ys.max().toInt() - by).coerceIn(1, h - by)
            canvas.drawBitmap(
                bitmap,
                android.graphics.Rect(bx, by, bx + bw, by + bh),
                android.graphics.Rect(0, 0, outW, outH),
                paint
            )
        }
        return out
    }
}
