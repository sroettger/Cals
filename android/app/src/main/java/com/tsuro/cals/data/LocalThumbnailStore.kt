package com.tsuro.cals.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Base64

data class ProcessedCapture(
    /** Downscaled JPEG (~1280px max edge, q80) encoded as base64 for transient Gemini Edge Function call. */
    val uploadJpegBase64: String,
    /** Downscaled WebP (~384px max edge) kept in memory until user confirms & saves the meal locally. */
    val localThumbWebpBytes: ByteArray,
)

/**
 * Device-only thumbnail storage (`filesDir/thumbs/<mealId>.webp`) and image preparation pipeline.
 *
 * Architecture rule: meal, label, fridge, and menu photos are NEVER uploaded to Supabase Storage
 * or database tables, and image bytes are NEVER logged.
 */
class LocalThumbnailStore(private val appContext: Context) {
    private val thumbsDir: File
        get() = File(appContext.filesDir, "thumbs").also { if (!it.exists()) it.mkdirs() }

    fun fileForMeal(mealId: String): File? {
        val safeId = mealId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        if (safeId.isEmpty()) return null
        val f = File(thumbsDir, "$safeId.webp")
        return f.takeIf { it.exists() }
    }

    suspend fun saveThumbnail(mealId: String, webpBytes: ByteArray) = withContext(Dispatchers.IO) {
        val safeId = mealId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        if (safeId.isEmpty() || webpBytes.isEmpty()) return@withContext
        val dest = File(thumbsDir, "$safeId.webp")
        FileOutputStream(dest).use { it.write(webpBytes) }
    }

    suspend fun deleteThumbnail(mealId: String) = withContext(Dispatchers.IO) {
        val safeId = mealId.replace(Regex("[^a-zA-Z0-9_-]"), "")
        if (safeId.isNotEmpty()) {
            runCatching { File(thumbsDir, "$safeId.webp").delete() }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        runCatching { thumbsDir.deleteRecursively() }
    }

    suspend fun processFromUri(uri: Uri): Result<ProcessedCapture> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Could not read image")
            processRawBytes(rawBytes)
        }
    }

    suspend fun processFromFile(file: File): Result<ProcessedCapture> = withContext(Dispatchers.IO) {
        runCatching {
            processRawBytes(file.readBytes())
        }
    }

    fun processRawBytes(rawBytes: ByteArray): ProcessedCapture {
        val rotation = readExifRotation(rawBytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image format" }

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2560) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            rawBytes,
            0,
            rawBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: error("Could not decode image")

        val upright = if (rotation != 0) {
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val uploadBitmap = scaleDown(upright, maxEdge = 1280)
        val jpegOut = ByteArrayOutputStream()
        uploadBitmap.compress(Bitmap.CompressFormat.JPEG, 80, jpegOut)
        // Keep each photo under ~850 KB raw so up to 5 detailed photos upload quickly and well within Edge limits
        if (jpegOut.size() > 850_000) {
            jpegOut.reset()
            uploadBitmap.compress(Bitmap.CompressFormat.JPEG, 68, jpegOut)
        }
        val jpegBase64 = Base64.getEncoder().encodeToString(jpegOut.toByteArray())

        val thumbBitmap = scaleDown(upright, maxEdge = 384)
        val webpOut = ByteArrayOutputStream()
        thumbBitmap.compress(webpCompressFormat(), 78, webpOut)

        if (uploadBitmap !== upright) uploadBitmap.recycle()
        if (thumbBitmap !== upright) thumbBitmap.recycle()
        upright.recycle()

        return ProcessedCapture(
            uploadJpegBase64 = jpegBase64,
            localThumbWebpBytes = webpOut.toByteArray(),
        )
    }

    /**
     * Produces a single local WebP thumbnail from 1..N captured thumbnails (1 photo as-is; 2-4+ photos
     * stitched into a crisp 384x384 center-cropped grid collage on device).
     */
    fun mergeThumbnailsWebp(thumbs: List<ByteArray>): ByteArray? {
        if (thumbs.isEmpty()) return null
        if (thumbs.size == 1) return thumbs.first()

        val decoded = thumbs.take(4).mapNotNull { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
        if (decoded.size <= 1) {
            decoded.forEach { it.recycle() }
            return thumbs.first()
        }

        val size = 384
        val gap = 4
        val half = (size - gap) / 2
        val collage = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(collage)
        canvas.drawColor(0xFF0D1115.toInt())

        val tiles: List<android.graphics.Rect> = when (decoded.size) {
            2 -> listOf(
                android.graphics.Rect(0, 0, half, size),
                android.graphics.Rect(half + gap, 0, size, size),
            )
            3 -> listOf(
                android.graphics.Rect(0, 0, half, size),
                android.graphics.Rect(half + gap, 0, size, half),
                android.graphics.Rect(half + gap, half + gap, size, size),
            )
            else -> listOf(
                android.graphics.Rect(0, 0, half, half),
                android.graphics.Rect(half + gap, 0, size, half),
                android.graphics.Rect(0, half + gap, half, size),
                android.graphics.Rect(half + gap, half + gap, size, size),
            )
        }

        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        decoded.zip(tiles).forEach { (bmp, dst) ->
            drawCenterCrop(canvas, bmp, dst, paint)
        }
        decoded.forEach { it.recycle() }

        val out = ByteArrayOutputStream()
        collage.compress(webpCompressFormat(), 80, out)
        collage.recycle()
        return out.toByteArray()
    }

    private fun drawCenterCrop(
        canvas: android.graphics.Canvas,
        bmp: Bitmap,
        dst: android.graphics.Rect,
        paint: android.graphics.Paint,
    ) {
        val dstW = dst.width().toFloat().coerceAtLeast(1f)
        val dstH = dst.height().toFloat().coerceAtLeast(1f)
        val scale = maxOf(dstW / bmp.width.toFloat(), dstH / bmp.height.toFloat())
        val cropW = (dstW / scale).toInt().coerceIn(1, bmp.width)
        val cropH = (dstH / scale).toInt().coerceIn(1, bmp.height)
        val left = ((bmp.width - cropW) / 2).coerceAtLeast(0)
        val top = ((bmp.height - cropH) / 2).coerceAtLeast(0)
        val src = android.graphics.Rect(left, top, left + cropW, top + cropH)
        canvas.drawBitmap(bmp, src, dst, paint)
    }

    @Suppress("DEPRECATION")
    private fun webpCompressFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

    private fun readExifRotation(bytes: ByteArray): Int = runCatching {
        val exif = ExifInterface(ByteArrayInputStream(bytes))
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    private fun scaleDown(src: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxEdge) return src
        val scale = maxEdge.toFloat() / longest.toFloat()
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}
