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
        val jpegBase64 = Base64.getEncoder().encodeToString(jpegOut.toByteArray())

        val thumbBitmap = scaleDown(upright, maxEdge = 384)
        val webpOut = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        val webpFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }
        thumbBitmap.compress(webpFormat, 78, webpOut)

        if (uploadBitmap !== upright) uploadBitmap.recycle()
        if (thumbBitmap !== upright) thumbBitmap.recycle()
        upright.recycle()

        return ProcessedCapture(
            uploadJpegBase64 = jpegBase64,
            localThumbWebpBytes = webpOut.toByteArray(),
        )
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
