package com.example.bluemez.transfer

import java.util.Locale

object FileValidation {
    const val DEFAULT_CHUNK_SIZE_BYTES = 64 * 1024 // 64 KB bounded streaming chunks (wire-compatible with 24 KB peers)

    private val allowedImageMimes = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    private val allowedVideoMimes = setOf("video/mp4", "video/webm", "video/3gpp", "video/quicktime")
    private val allowedAudioMimes = setOf(
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/aac",
        "audio/3gpp",
        "audio/ogg",
        "audio/wav",
        "audio/x-wav",
        "audio/mpeg"
    )
    private val allowedDocumentMimes = setOf(
        "application/pdf",
        "text/plain",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/zip"
    )

    enum class MediaCategory {
        IMAGE, VIDEO, AUDIO, DOCUMENT
    }

    fun categorizeMime(mimeType: String?): MediaCategory? {
        val normalized = mimeType?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim() ?: return null
        return when {
            normalized in allowedImageMimes -> MediaCategory.IMAGE
            normalized in allowedVideoMimes -> MediaCategory.VIDEO
            normalized in allowedAudioMimes -> MediaCategory.AUDIO
            normalized in allowedDocumentMimes -> MediaCategory.DOCUMENT
            else -> null
        }
    }

    fun resolveMimeType(fileName: String?, fallbackMime: String? = null): String {
        val cleanFallback = fallbackMime?.lowercase(Locale.ROOT)?.substringBefore(';')?.trim()
        if (!cleanFallback.isNullOrBlank() && cleanFallback != "*/*" && cleanFallback != "application/octet-stream") {
            return cleanFallback
        }
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "3gp", "3gpp" -> "video/3gpp"
            "mov" -> "video/quicktime"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg" -> "audio/ogg"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            "txt", "log", "csv" -> "text/plain"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "zip" -> "application/zip"
            else -> cleanFallback ?: "*/*"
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
            MediaCategory.AUDIO -> 25
            MediaCategory.DOCUMENT -> maxDocumentMb
        }
        return sizeBytes <= maxMb.toLong() * 1024L * 1024L
    }
}
