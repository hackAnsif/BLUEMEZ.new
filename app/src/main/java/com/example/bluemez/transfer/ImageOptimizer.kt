package com.example.bluemez.transfer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Memory-safe image optimizer tailored for offline Bluetooth RFCOMM transfers.
 *
 * - Reads dimensions first (`inJustDecodeBounds`) and applies power-of-2 `inSampleSize`
 *   so oversized camera images never cause OOM spikes.
 * - Preserves EXIF orientation so portrait/rotated images stay upright.
 * - Resizes oversized images so the longest edge is at most [MAX_EDGE_PX].
 * - Compresses with WebP lossy (API 30+) or JPEG (fallback) preserving visual clarity,
 *   and never replaces a small original file with a larger re-encoded file.
 * - Generates a lightweight preview thumbnail (`<= 320px`) for instant chat bubble display.
 */
object ImageOptimizer {

    const val MAX_EDGE_PX = 1600
    const val THUMB_MAX_EDGE_PX = 320
    const val WEBP_QUALITY = 80
    const val JPEG_QUALITY = 82
    const val THUMB_JPEG_QUALITY = 72
    const val SKIP_REENCODE_BELOW_BYTES = 180L * 1024L

    data class OptimizedImageResult(
        val optimizedFile: File,
        val thumbnailFile: File?,
        val mimeType: String,
        val fileName: String,
        val originalSizeBytes: Long,
        val optimizedSizeBytes: Long,
        val wasCompressed: Boolean
    )

    fun optimizeForTransfer(
        context: Context,
        uri: Uri,
        rawFileName: String,
        rawMimeType: String,
        outputDir: File,
        thumbsDir: File,
        transferId: String
    ): OptimizedImageResult? {
        outputDir.mkdirs()
        thumbsDir.mkdirs()

        // Stage original bytes quickly into a temp file so EXIF & two-pass decode work reliably
        val rawTemp = File(outputDir, "raw_${transferId}.tmp")
        var originalBytes = 0L
        try {
            val buf = ByteArray(32 * 1024)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(rawTemp).use { out ->
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        originalBytes += r
                        out.write(buf, 0, r)
                    }
                    out.flush()
                }
            } ?: return null

            if (originalBytes <= 0L) {
                rawTemp.delete()
                return null
            }

            return optimizeFile(
                sourceFile = rawTemp,
                rawFileName = rawFileName,
                rawMimeType = rawMimeType,
                outputDir = outputDir,
                thumbsDir = thumbsDir,
                transferId = transferId,
                deleteSourceAfter = true
            )
        } catch (_: Exception) {
            rawTemp.delete()
            return null
        }
    }

    /**
     * Optimizes an image file on disk. Exposed directly for unit/Robolectric testing.
     */
    fun optimizeFile(
        sourceFile: File,
        rawFileName: String,
        rawMimeType: String,
        outputDir: File,
        thumbsDir: File,
        transferId: String,
        deleteSourceAfter: Boolean = false
    ): OptimizedImageResult? {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        outputDir.mkdirs()
        thumbsDir.mkdirs()

        val originalSize = sourceFile.length()
        val safeBase = FileValidation.sanitizeFilename(rawFileName).substringBeforeLast('.')
            .ifBlank { "bluemez_image" }

        // Pass 1: Read bounds only
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, boundsOpts)
        val srcW = boundsOpts.outWidth
        val srcH = boundsOpts.outHeight
        if (srcW <= 0 || srcH <= 0) {
            if (deleteSourceAfter) sourceFile.delete()
            return null
        }

        val rotationDegrees = readExifRotationDegrees(sourceFile)
        val longestEdge = max(srcW, srcH)
        val sampleSize = computeInSampleSize(srcW, srcH, MAX_EDGE_PX)

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampledBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts)
            ?: run {
                if (deleteSourceAfter) sourceFile.delete()
                return null
            }

        var workingBitmap = sampledBitmap
        try {
            // Apply EXIF rotation if needed
            if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(
                    workingBitmap, 0, 0, workingBitmap.width, workingBitmap.height, matrix, true
                )
                if (rotated !== workingBitmap) {
                    workingBitmap.recycle()
                    workingBitmap = rotated
                }
            }

            // Generate lightweight preview thumbnail immediately from decoded bitmap
            val thumbFile = createThumbnail(workingBitmap, thumbsDir, transferId)

            // Skip re-encoding if image is already within bounds and very small
            val alreadyOptimal = longestEdge <= MAX_EDGE_PX &&
                originalSize <= SKIP_REENCODE_BELOW_BYTES &&
                rotationDegrees == 0
            if (alreadyOptimal) {
                val targetName = FileValidation.sanitizeFilename(rawFileName)
                val targetFile = File(outputDir, "out_${transferId}_$targetName")
                if (deleteSourceAfter) {
                    if (!sourceFile.renameTo(targetFile)) {
                        sourceFile.copyTo(targetFile, overwrite = true)
                        sourceFile.delete()
                    }
                } else {
                    sourceFile.copyTo(targetFile, overwrite = true)
                }
                return OptimizedImageResult(
                    optimizedFile = targetFile,
                    thumbnailFile = thumbFile,
                    mimeType = rawMimeType,
                    fileName = targetName,
                    originalSizeBytes = originalSize,
                    optimizedSizeBytes = targetFile.length(),
                    wasCompressed = false
                )
            }

            // Scale down proportionally if still larger than MAX_EDGE_PX
            val currentMax = max(workingBitmap.width, workingBitmap.height)
            if (currentMax > MAX_EDGE_PX) {
                val scale = MAX_EDGE_PX.toFloat() / currentMax.toFloat()
                val newW = (workingBitmap.width * scale).roundToInt().coerceAtLeast(1)
                val newH = (workingBitmap.height * scale).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(workingBitmap, newW, newH, true)
                if (scaled !== workingBitmap) {
                    workingBitmap.recycle()
                    workingBitmap = scaled
                }
            }

            val useWebp = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            val ext = if (useWebp) "webp" else "jpg"
            val targetMime = if (useWebp) "image/webp" else "image/jpeg"
            val targetName = FileValidation.sanitizeFilename("$safeBase.$ext")
            val compressedFile = File(outputDir, "out_${transferId}_$targetName")

            val format = if (useWebp) {
                @Suppress("NewApi")
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.JPEG
            }
            val quality = if (useWebp) WEBP_QUALITY else JPEG_QUALITY

            FileOutputStream(compressedFile).use { out ->
                val ok = workingBitmap.compress(format, quality, out)
                out.flush()
                if (!ok) throw IllegalStateException("Bitmap compression returned false")
            }

            val compressedSize = compressedFile.length()
            // Keep original if compression did not shrink and orientation didn't require rotation
            if (rotationDegrees == 0 && longestEdge <= MAX_EDGE_PX && compressedSize >= originalSize) {
                compressedFile.delete()
                val origName = FileValidation.sanitizeFilename(rawFileName)
                val targetFile = File(outputDir, "out_${transferId}_$origName")
                if (deleteSourceAfter) {
                    if (!sourceFile.renameTo(targetFile)) {
                        sourceFile.copyTo(targetFile, overwrite = true)
                        sourceFile.delete()
                    }
                } else {
                    sourceFile.copyTo(targetFile, overwrite = true)
                }
                return OptimizedImageResult(
                    optimizedFile = targetFile,
                    thumbnailFile = thumbFile,
                    mimeType = rawMimeType,
                    fileName = origName,
                    originalSizeBytes = originalSize,
                    optimizedSizeBytes = targetFile.length(),
                    wasCompressed = false
                )
            }

            if (deleteSourceAfter) sourceFile.delete()
            return OptimizedImageResult(
                optimizedFile = compressedFile,
                thumbnailFile = thumbFile,
                mimeType = targetMime,
                fileName = targetName,
                originalSizeBytes = originalSize,
                optimizedSizeBytes = compressedSize,
                wasCompressed = true
            )
        } catch (_: Exception) {
            if (deleteSourceAfter) sourceFile.delete()
            return null
        } finally {
            if (!workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun createThumbnail(source: Bitmap, thumbsDir: File, transferId: String): File? {
        return runCatching {
            val maxDim = max(source.width, source.height)
            val thumbBitmap = if (maxDim > THUMB_MAX_EDGE_PX) {
                val scale = THUMB_MAX_EDGE_PX.toFloat() / maxDim.toFloat()
                val tw = (source.width * scale).roundToInt().coerceAtLeast(1)
                val th = (source.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(source, tw, th, true)
            } else {
                source
            }
            val thumbFile = File(thumbsDir, "$transferId.jpg")
            try {
                FileOutputStream(thumbFile).use { out ->
                    thumbBitmap.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, out)
                    out.flush()
                }
            } finally {
                if (thumbBitmap !== source && !thumbBitmap.isRecycled) {
                    thumbBitmap.recycle()
                }
            }
            thumbFile
        }.getOrNull()
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var inSampleSize = 1
        val longest = max(width, height)
        if (longest > maxEdge) {
            while ((longest / (inSampleSize * 2)) >= maxEdge) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun readExifRotationDegrees(file: File): Int {
        return runCatching {
            val exif = ExifInterface(file.absolutePath)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
    }
}
