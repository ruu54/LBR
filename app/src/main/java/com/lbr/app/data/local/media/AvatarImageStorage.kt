package com.lbr.app.data.local.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * Copies user-selected companion profile pictures into app-internal storage,
 * applies EXIF rotation, center-crops to 512x512, and saves as JPEG so the image
 * remains valid long after the temporary Photo Picker URI grant expires.
 */
@Singleton
class AvatarImageStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {

    suspend fun saveFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val orientation = resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            // First pass: decode bounds only
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: error("Unable to read selected image")

            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, TARGET_SIZE_PX * 2)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: error("Unable to decode selected image")

            val rotated = applyExifOrientation(decoded, orientation)
            val square = centerCropAndScale(rotated, TARGET_SIZE_PX)

            val dir = File(context.filesDir, AVATAR_DIR).apply { mkdirs() }
            val outFile = File(dir, AVATAR_FILENAME)
            FileOutputStream(outFile).use { fos ->
                square.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
            }

            if (square !== rotated) rotated.recycle()
            if (rotated !== decoded) decoded.recycle()
            square.recycle()

            outFile.absolutePath
        }
    }

    fun delete(path: String?) {
        deleteAvatar(path)
    }

    companion object {
        private const val AVATAR_DIR = "avatars"
        private const val AVATAR_FILENAME = "companion_avatar.jpg"
        private const val TARGET_SIZE_PX = 512
        private const val JPEG_QUALITY = 88

        fun loadAvatarBitmap(path: String?): Bitmap? {
            if (path.isNullOrBlank()) return null
            val file = File(path)
            if (!file.exists() || !file.isFile) return null
            return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
        }

        fun deleteAvatar(path: String?) {
            if (path.isNullOrBlank()) return
            runCatching { File(path).delete() }
        }

        private fun calculateInSampleSize(width: Int, height: Int, reqSize: Int): Int {
            var inSampleSize = 1
            if (width <= 0 || height <= 0) return inSampleSize
            while (width / inSampleSize > reqSize && height / inSampleSize > reqSize) {
                inSampleSize *= 2
            }
            return inSampleSize
        }

        private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
                else -> return bitmap
            }
            return runCatching {
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            }.getOrDefault(bitmap)
        }

        private fun centerCropAndScale(source: Bitmap, targetPx: Int): Bitmap {
            val side = min(source.width, source.height).coerceAtLeast(1)
            val x = (source.width - side) / 2
            val y = (source.height - side) / 2
            val cropped = Bitmap.createBitmap(source, x, y, side, side)
            val scaled = Bitmap.createScaledBitmap(cropped, targetPx, targetPx, true)
            if (scaled !== cropped && cropped !== source) {
                cropped.recycle()
            }
            return scaled
        }
    }
}
