package com.example.agri_guideai.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_UPLOAD_BYTES: Long = 6 * 1024 * 1024 // mirror backend limit

/**
 * Convert URI to Base64 (NO COMPRESSION) - ORIGINAL METHOD
 * (Still kept for compatibility, but not recommended for AI upload)
 */
fun uriToBase64(context: Context, uri: Uri): String {
    val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
    val bitmap = BitmapFactory.decodeStream(inputStream)
    val outputStream = ByteArrayOutputStream()

    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, outputStream)
    val imageBytes = outputStream.toByteArray()

    return Base64.encodeToString(imageBytes, Base64.NO_WRAP)
}

/**
 * Step 6 - NEW:
 * Compress + Resize ByteArray to 224x224 and return Base64.
 */
fun compressAndResizeToBase64(bytes: ByteArray, targetSize: Int = 224): String {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        ?: return ""

    val scaled = bmp.scale(targetSize, targetSize, true)

    val bos = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 70, bos)
    val compressed = bos.toByteArray()

    return Base64.encodeToString(compressed, Base64.NO_WRAP)
}

/**
 * Step 6 - NEW:
 * Compress + Resize image from URI directly to Base64
 */
fun compressUriToBase64(context: Context, uri: Uri, targetSize: Int = 224): String {
    val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
    val bmp = BitmapFactory.decodeStream(inputStream)
        ?: return ""

    val scaled = bmp.scale(targetSize, targetSize, true)

    val bos = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 70, bos)
    return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
}

/**
 * Step 6 - offline storage support:
 * Saves compressed 224x224 JPEG to cache and returns file path
 */
fun saveUriToCacheFile(context: Context, uri: Uri, fileNamePrefix: String = "scan_"): String {
    val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
    val bmp = BitmapFactory.decodeStream(inputStream)
        ?: return ""

    val scaled = bmp.scale(224, 224, true)

    val file = File(context.cacheDir, "${fileNamePrefix}${System.currentTimeMillis()}.jpg")
    FileOutputStream(file).use { fos ->
        scaled.compress(Bitmap.CompressFormat.JPEG, 75, fos)
        fos.flush()
    }
    return file.absolutePath
}

/**
 * NEW:
 * Convert a file (from cache path) into Base64.
 * Use when uploading cached scans.
 */
fun filePathToBase64(path: String): String {
    val file = File(path)
    if (!file.exists()) return ""

    val bytes = file.readBytes()
    return Base64.encodeToString(bytes, Base64.NO_WRAP)
}

/**
 * Compress + resize to a temporary JPEG file for multipart upload.
 * Ensures the file stays reasonably small for network transfer.
 */
fun prepareImageFile(
    context: Context,
    uri: Uri,
    maxSizePx: Int = 224,
    quality: Int = 82
): File {
    val resolver = context.contentResolver
    val imageBytes = resolver.openInputStream(uri)?.use(InputStream::readBytes)
        ?: throw IllegalArgumentException("Unable to read image from URI.")

    val rotation = runCatching { ExifInterface(ByteArrayInputStream(imageBytes)).rotationDegrees }
        .getOrDefault(0)

    val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
    val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, options)
        ?: throw IllegalArgumentException("Unable to decode image.")

    val rotated = if (rotation != 0) decoded.rotate(rotation) else decoded

    val (targetW, targetH) = calculateTargetSize(rotated.width, rotated.height, maxSizePx)
    val scaled = rotated.scale(targetW, targetH, true)

    val file = File(context.cacheDir, "upload_${System.currentTimeMillis()}.jpg")

    var currentQuality = quality
    var compressed: ByteArray
    do {
        val bos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, currentQuality, bos)
        compressed = bos.toByteArray()
        currentQuality = (currentQuality - 8).coerceAtLeast(40)
    } while (compressed.size.toLong() > MAX_UPLOAD_BYTES && currentQuality > 40)

    BufferedOutputStream(FileOutputStream(file)).use { bos ->
        bos.write(compressed)
        bos.flush()
    }

    if (file.length() > MAX_UPLOAD_BYTES) {
        throw IllegalStateException("Image file is too large after compression (${file.length()} bytes).")
    }
    return file
}

private fun Bitmap.rotate(degrees: Int): Bitmap {
    if (degrees == 0) return this
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

private fun calculateTargetSize(width: Int, height: Int, maxSizePx: Int): Pair<Int, Int> {
    val longest = max(width, height).toFloat().coerceAtLeast(1f)
    val scale = (longest / maxSizePx).coerceAtLeast(1f)
    val targetW = (width / scale).roundToInt().coerceAtLeast(1)
    val targetH = (height / scale).roundToInt().coerceAtLeast(1)
    return targetW to targetH
}
