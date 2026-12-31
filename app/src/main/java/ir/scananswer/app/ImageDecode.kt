package ir.scananswer.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes an image and applies its EXIF orientation.
 *
 * ML Kit Document Scanner can return a JPEG whose pixels are rotated and whose
 * EXIF orientation tag describes the correction. BitmapFactory ignores that tag,
 * which made scans appear rotated 180 degrees and broke OCR. Always decode
 * scanned pages through here.
 */
fun decodeOrientedBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, bounds)
    }
    var sampleSize = 1
    while (
        bounds.outWidth / sampleSize > maxDimension ||
        bounds.outHeight / sampleSize > maxDimension
    ) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(input, null, options)
    } ?: return null

    val orientation = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            ExifInterface(input).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return try {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } catch (e: Exception) {
        bitmap
    }
}

/** Exact decoded byte count of a base64 image payload (without padding). */
fun base64ByteSize(base64: String): Long {
    if (base64.isEmpty()) return 0L
    val padding = base64.takeLast(2).count { it == '=' }
    return (base64.length * 3L / 4L - padding).coerceAtLeast(0L)
}

fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
    if (degrees == 0f) return bitmap
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

data class ImageCompressionResult(
    val bytes: ByteArray,
    val originalBytes: Long,
    val targetBytes: Long,
    val width: Int,
    val height: Int,
    val quality: Int
) {
    val compressedBytes: Long get() = bytes.size.toLong()
    val reductionPercent: Double
        get() = if (originalBytes > 0) {
            (1.0 - compressedBytes.toDouble() / originalBytes.toDouble()) * 100.0
        } else 0.0
}

private data class EncodedJpeg(
    val bytes: ByteArray,
    val quality: Int,
    val width: Int,
    val height: Int
)

private fun countImageBytes(context: Context, uri: Uri): Long {
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
            }
            total
        } ?: 0L
    } catch (_: Exception) {
        0L
    }
}

private fun encodeJpegBytes(bitmap: Bitmap, quality: Int): ByteArray {
    val output = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
    return output.toByteArray()
}

/**
 * Finds the highest JPEG quality (and, if needed, the largest scale) whose
 * encoded size does not exceed [targetBytes]. Keeps resolution as high as
 * possible for readable question text while still respecting the hard size
 * target configured by the admin.
 */
private fun encodeBitmapUnderTarget(base: Bitmap, targetBytes: Long): EncodedJpeg {
    var scale = 1.0
    var fallback: EncodedJpeg? = null
    while (true) {
        val candidate = if (scale >= 0.999) {
            base
        } else {
            Bitmap.createScaledBitmap(
                base,
                (base.width * scale).roundToInt().coerceAtLeast(1),
                (base.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        }
        try {
            val minQuality = if (scale >= 0.999) 28 else 24
            val maxQuality = 88
            val minBytes = encodeJpegBytes(candidate, minQuality)
            if (minBytes.size <= targetBytes) {
                var best = minBytes
                var bestQuality = minQuality
                var low = minQuality + 1
                var high = maxQuality
                while (low <= high) {
                    val mid = (low + high) / 2
                    val bytes = encodeJpegBytes(candidate, mid)
                    if (bytes.size <= targetBytes) {
                        best = bytes
                        bestQuality = mid
                        low = mid + 1
                    } else {
                        high = mid - 1
                    }
                }
                return EncodedJpeg(best, bestQuality, candidate.width, candidate.height)
            }
            if (fallback == null || minBytes.size < fallback.bytes.size) {
                fallback = EncodedJpeg(minBytes, minQuality, candidate.width, candidate.height)
            }
            if (scale <= 0.45) {
                val lowest = encodeJpegBytes(candidate, 20)
                if (lowest.size < fallback.bytes.size) {
                    fallback = EncodedJpeg(lowest, 20, candidate.width, candidate.height)
                }
                return fallback
            }
            scale *= 0.85
        } finally {
            if (candidate !== base) candidate.recycle()
        }
    }
}

/**
 * Compresses the cropped question image for upload. The target is the smaller
 * of:
 *   originalBytes * (100 - compressPercent) / 100
 *   maxKb * 1024
 * The full-quality crop on disk stays untouched for local OCR.
 */
fun compressImageForUpload(
    context: Context,
    uri: Uri,
    maxKb: Int = DEFAULT_IMAGE_MAX_KB,
    compressPercent: Int = DEFAULT_IMAGE_COMPRESS_PERCENT,
    maxDimension: Int = 1440
): ImageCompressionResult {
    val originalBytes = countImageBytes(context, uri)
    val safeMaxKb = sanitizeImageMaxKb(maxKb)
    val safePercent = sanitizeImageCompressPercent(compressPercent)
    val decoded = decodeOrientedBitmap(context, uri, maxDimension)
        ?: throw IllegalStateException("خواندن تصویر سؤال ناموفق بود.")
    val corrected = autocontrastBitmap(decoded)
    if (corrected !== decoded) decoded.recycle()
    val correctedLongSide = max(corrected.width, corrected.height)
    val prepared = if (correctedLongSide > maxDimension) {
        val ratio = maxDimension.toFloat() / correctedLongSide
        Bitmap.createScaledBitmap(
            corrected,
            (corrected.width * ratio).roundToInt().coerceAtLeast(1),
            (corrected.height * ratio).roundToInt().coerceAtLeast(1),
            true
        ).also { corrected.recycle() }
    } else {
        corrected
    }
    try {
        val maxBytes = safeMaxKb.toLong() * 1024L
        val percentBytes = if (originalBytes > 0L) {
            originalBytes * (100 - safePercent) / 100L
        } else {
            maxBytes
        }
        val targetBytes = minOf(maxBytes, percentBytes).coerceAtLeast(8L * 1024L)
        val encoded = encodeBitmapUnderTarget(prepared, targetBytes)
        val effectiveOriginal = if (originalBytes > 0L) originalBytes else encoded.bytes.size.toLong()
        return ImageCompressionResult(
            bytes = encoded.bytes,
            originalBytes = effectiveOriginal,
            targetBytes = targetBytes,
            width = encoded.width,
            height = encoded.height,
            quality = encoded.quality
        )
    } finally {
        if (!prepared.isRecycled) prepared.recycle()
    }
}

/**
 * Compresses the cropped photo according to the admin upload settings and
 * returns a base64 JPEG for direct image input to a vision-capable model.
 */
fun encodeImageBase64ForUpload(
    context: Context,
    uri: Uri,
    maxKb: Int = DEFAULT_IMAGE_MAX_KB,
    compressPercent: Int = DEFAULT_IMAGE_COMPRESS_PERCENT,
    maxDimension: Int = 1440
): String {
    val result = compressImageForUpload(context, uri, maxKb, compressPercent, maxDimension)
    return Base64.encodeToString(result.bytes, Base64.NO_WRAP)
}

/**
 * Per-channel contrast stretch with a 1% histogram cutoff (PIL autocontrast):
 * makes the scanned page preview visibly clearer before OCR/sending.
 */
fun autocontrastBitmap(bitmap: Bitmap): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val histograms = Array(3) { IntArray(256) }
    for (color in pixels) {
        histograms[0][(color shr 16) and 0xFF]++
        histograms[1][(color shr 8) and 0xFF]++
        histograms[2][color and 0xFF]++
    }
    val cutoff = pixels.size / 100
    val lookups = Array(3) { IntArray(256) }
    for (channel in 0 until 3) {
        var low = 0
        var accumulated = 0
        while (low < 255 && accumulated + histograms[channel][low] <= cutoff) {
            accumulated += histograms[channel][low]
            low++
        }
        var high = 255
        accumulated = 0
        while (high > 0 && accumulated + histograms[channel][high] <= cutoff) {
            accumulated += histograms[channel][high]
            high--
        }
        if (high <= low) {
            for (value in 0..255) lookups[channel][value] = value
        } else {
            val scale = 255f / (high - low)
            for (value in 0..255) {
                lookups[channel][value] =
                    ((value - low) * scale).toInt().coerceIn(0, 255)
            }
        }
    }
    for (i in pixels.indices) {
        val color = pixels[i]
        pixels[i] = (color and 0xFF000000.toInt()) or
            (lookups[0][(color shr 16) and 0xFF] shl 16) or
            (lookups[1][(color shr 8) and 0xFF] shl 8) or
            lookups[2][color and 0xFF]
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
