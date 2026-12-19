package com.example.bluemez.transfer

import java.util.Locale

object FileValidation {
    const val DEFAULT_CHUNK_SIZE_BYTES = 64 * 1024 // 64 KB bounded streaming chunks (wire-compatible with 24 KB peers)

    private val allowedImageMimes = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    private val allowedVideoMimes = setOf("video/mp4", "video/webm", "video/3gpp", "video/quicktime")
    private val allowedDocumentMimes = setOf(
        "application/pdf",
        "text/plain",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/zip"
    )

    enum class MediaCategory {
        IMAGE, VIDEO, DOCUMENT
    }

    fun categorizeMime(mimeType: String?): MediaCategory? {
        val normalized = mimeType?.lowercase(Locale.ROOT)?.trim() ?: return null
        return when {
            normalized in allowedImageMimes -> MediaCategory.IMAGE
            normalized in allowedVideoMimes -> MediaCategory.VIDEO
            normalized in allowedDocumentMimes -> MediaCategory.DOCUMENT
            else -> null
        }
    }

    fun isSupportedMime(mimeType: String?): Boolean = categorizeMime(mimeType) != null

    fun sanitizeFilename(rawName: String?): String {
        val base = rawName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace("\u0000", "")
            ?.replace("..", "_")
            ?.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            ?.trim()
            ?.trim('.')
            ?.take(100)
        return if (base.isNullOrBlank() || base.all { it == '_' || it == '.' }) "bluemez_file.bin" else base
    }

    fun isSizeWithinLimit(
        sizeBytes: Long,
        category: MediaCategory,
        maxImageMb: Int,
        maxVideoMb: Int,
        maxDocumentMb: Int
    ): Boolean {
        if (sizeBytes <= 0L) return false
        val maxMb = when (category) {
            MediaCategory.IMAGE -> maxImageMb
            MediaCategory.VIDEO -> maxVideoMb
            MediaCategory.DOCUMENT -> maxDocumentMb
        }
        return sizeBytes <= maxMb.toLong() * 1024L * 1024L
    }
}
