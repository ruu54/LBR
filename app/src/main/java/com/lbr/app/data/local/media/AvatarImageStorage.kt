package com.lbr.app.data.local.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
        val resolver = context.contentResolver
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        AppDebugLogStore.i("Avatar", "Saving avatar from scheme=${uri.scheme} mime=$mime")

        runCatching {
            val decoded = decodeSelectedBitmap(uri)
            var oriented: Bitmap? = null
            var square: Bitmap? = null
            var softwareSquare: Bitmap? = null

            try {
                oriented = decoded.bitmap
                val cropped = centerCropAndScale(decoded.bitmap, TARGET_SIZE_PX)
                square = cropped

                val toCompress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && cropped.config == Bitmap.Config.HARDWARE) {
                    cropped.copy(Bitmap.Config.ARGB_8888, false).also { softwareSquare = it }
                } else {
                    cropped
                }

                val dir = File(context.filesDir, AVATAR_DIR).apply { mkdirs() }
                val tmpOut = File(dir, "$AVATAR_FILENAME.tmp")
                val outFile = File(dir, AVATAR_FILENAME)

                val ok = FileOutputStream(tmpOut).use { fos ->
                    toCompress.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
                }
                if (!ok || !tmpOut.exists() || tmpOut.length() == 0L) {
                    tmpOut.delete()
                    error("Failed to compress selected image as JPEG")
                }
                if (outFile.exists()) outFile.delete()
                if (!tmpOut.renameTo(outFile)) {
                    tmpOut.copyTo(outFile, overwrite = true)
                    tmpOut.delete()
                }
                AppDebugLogStore.i("Avatar", "Saved avatar (${outFile.length()} bytes)")
                outFile.absolutePath
            } finally {
                val recycled = HashSet<Bitmap>()
                fun safeRecycle(b: Bitmap?) {
                    if (b != null && !b.isRecycled && recycled.add(b)) {
                        b.recycle()
                    }
                }
                safeRecycle(softwareSquare)
                safeRecycle(square)
                safeRecycle(oriented)
                safeRecycle(decoded.rawToRecycle)
            }
        }.onFailure { err ->
            AppDebugLogStore.e("Avatar", "Failed to save avatar from uri scheme=${uri.scheme} mime=$mime", err)
        }
    }

    private data class DecodedResult(
        val bitmap: Bitmap,
        val rawToRecycle: Bitmap? = null
    )

    private fun decodeSelectedBitmap(uri: Uri): DecodedResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val imageDecoderResult = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                    val w = info.size.width
                    val h = info.size.height
                    val longest = max(w, h)
                    val maxTarget = TARGET_SIZE_PX * 2
                    if (longest > maxTarget && w > 0 && h > 0) {
                        val scale = maxTarget.toFloat() / longest.toFloat()
                        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
                        val targetH = (h * scale).roundToInt().coerceAtLeast(1)
                        decoder.setTargetSize(targetW, targetH)
                    }
                }
                DecodedResult(bitmap = bmp)
            }
            imageDecoderResult.getOrNull()?.let { return it }
            imageDecoderResult.exceptionOrNull()?.let { err ->
                AppDebugLogStore.w("Avatar", "ImageDecoder failed, falling back to temp file + BitmapFactory", err)
            }
        }

        val tmpFile = File(context.cacheDir, "avatar_pick_${System.currentTimeMillis()}.tmp")
        try {
            val copiedBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("Unable to open selected image stream")

            if (copiedBytes <= 0L || !tmpFile.exists() || tmpFile.length() == 0L) {
                error("Selected image file is empty")
            }

            val orientation = runCatching {
                ExifInterface(tmpFile.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmpFile.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                error("Unable to read image dimensions (${bounds.outWidth}x${bounds.outHeight})")
            }

            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, TARGET_SIZE_PX * 2)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(tmpFile.absolutePath, decodeOpts)
                ?: error("Unable to decode selected image")
            val rotated = applyExifOrientation(decoded, orientation)
            return DecodedResult(
                bitmap = rotated,
                rawToRecycle = if (rotated !== decoded) decoded else null
            )
        } finally {
            runCatching { tmpFile.delete() }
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
