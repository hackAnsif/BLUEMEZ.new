package com.example.bluemez.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Local-only storage manager for user profile pictures, peer avatars, and custom chat wallpapers.
 * Never uploads anything to the cloud; optimizes images for low RAM and fast Coil rendering.
 */
class LocalMediaManager(private val context: Context) {
    private val avatarsDir = File(context.filesDir, "avatars").apply { mkdirs() }
    private val wallpapersDir = File(context.filesDir, "wallpapers").apply { mkdirs() }

    companion object {
        private const val SELF_AVATAR_FILENAME = "self_avatar.jpg"
        private const val AVATAR_MAX_PX = 512
        private const val AVATAR_SYNC_MAX_PX = 200
        private const val WALLPAPER_MAX_PX = 1440
    }

    suspend fun saveSelfAvatar(uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        saveOptimizedImage(uri, File(avatarsDir, SELF_AVATAR_FILENAME), AVATAR_MAX_PX, 84)
    }

    fun removeSelfAvatar() {
        runCatching { File(avatarsDir, SELF_AVATAR_FILENAME).delete() }
    }

    suspend fun savePeerAvatar(peerId: String, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        val safeId = sanitizeId(peerId)
        saveOptimizedImage(uri, File(avatarsDir, "peer_$safeId.jpg"), AVATAR_MAX_PX, 84)
    }

    fun savePeerAvatarBytes(peerId: String, bytes: ByteArray): File? {
        if (bytes.isEmpty() || bytes.size > 64 * 1024) return null
        val safeId = sanitizeId(peerId)
        val outFile = File(avatarsDir, "peer_$safeId.jpg")
        return runCatching {
            FileOutputStream(outFile).use { it.write(bytes) }
            outFile
        }.getOrNull()
    }

    fun removePeerAvatar(peerId: String) {
        runCatching { File(avatarsDir, "peer_${sanitizeId(peerId)}.jpg").delete() }
    }

    /**
     * Produces a compact JPEG (<= ~32 KB) suitable for direct Bluetooth AVATAR_UPDATE sync.
     */
    fun buildCompactSelfAvatarBytes(path: String?): ByteArray? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            val bitmap = decodeSampledFile(file, AVATAR_SYNC_MAX_PX) ?: return null
            val scaled = scaleDownIfNeeded(bitmap, AVATAR_SYNC_MAX_PX)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 72, baos)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            val bytes = baos.toByteArray()
            if (bytes.size <= 48 * 1024) bytes else null
        }.getOrNull()
    }

    suspend fun saveChatWallpaper(peerId: String, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        val safeId = sanitizeId(peerId)
        saveOptimizedImage(uri, File(wallpapersDir, "chat_$safeId.jpg"), WALLPAPER_MAX_PX, 80)
    }

    fun removeChatWallpaper(peerId: String) {
        runCatching { File(wallpapersDir, "chat_${sanitizeId(peerId)}.jpg").delete() }
    }

    fun getStorageUsedBytes(): Long {
        val a = avatarsDir.listFiles()?.sumOf { it.length() } ?: 0L
        val w = wallpapersDir.listFiles()?.sumOf { it.length() } ?: 0L
        return a + w
    }

    fun clearAll() {
        avatarsDir.listFiles()?.forEach { it.delete() }
        wallpapersDir.listFiles()?.forEach { it.delete() }
    }

    private fun saveOptimizedImage(uri: Uri, destFile: File, maxDim: Int, quality: Int): Result<File> {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return Result.failure(IllegalArgumentException("Could not decode selected image"))
            }

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) {
                sample *= 2
            }

            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return Result.failure(IllegalStateException("Unable to read image stream"))

            val rotation = readExifRotation(uri)
            val rotated = if (rotation != 0f) {
                val matrix = Matrix().apply { postRotate(rotation) }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else decoded

            val finalBitmap = scaleDownIfNeeded(rotated, maxDim)
            val tempFile = File(destFile.parentFile, "${destFile.name}.tmp")
            FileOutputStream(tempFile).use { out ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.JPEG
                } else {
                    Bitmap.CompressFormat.JPEG
                }
                finalBitmap.compress(format, quality, out)
                out.flush()
            }
            if (finalBitmap !== rotated) finalBitmap.recycle()
            rotated.recycle()

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(destFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun decodeSampledFile(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun readExifRotation(uri: Uri): Float = runCatching {
        context.contentResolver.openInputStream(uri)?.use { inp ->
            val exif = ExifInterface(inp)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
    }.getOrDefault(0f)

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9_-]"), "_").take(48).ifBlank { "default" }
}
