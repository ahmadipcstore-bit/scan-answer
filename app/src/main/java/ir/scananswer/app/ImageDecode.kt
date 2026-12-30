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

/**
 * Re-encodes the cropped question photo as a reasonably small upright JPEG
 * (base64) for direct image input to a vision-capable model.
 */
fun encodeImageBase64ForUpload(
    context: Context,
    uri: Uri,
    maxDimension: Int = 1440,
    quality: Int = 84
): String {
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
        )
    } else {
        corrected
    }
    try {
        var output = ByteArrayOutputStream()
        prepared.compress(Bitmap.CompressFormat.JPEG, quality, output)
        var bytes = output.toByteArray()
        if (bytes.size > 2_000_000) {
            output = ByteArrayOutputStream()
            prepared.compress(Bitmap.CompressFormat.JPEG, 70, output)
            bytes = output.toByteArray()
        }
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    } finally {
        if (prepared !== corrected) {
            prepared.recycle()
            corrected.recycle()
        } else {
            corrected.recycle()
        }
    }
}

/**
 * Per-channel contrast stretch with a 1% histogram cutoff (PIL autocontrast).
 * Tested on Ali's photos: it improved Bina OCR score on every sample and
 * makes the scanned page visibly clearer.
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
