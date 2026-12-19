package com.example.bluemez

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.bluemez.protocol.BlueMezProtocol
import com.example.bluemez.protocol.MeshPacket
import com.example.bluemez.protocol.PacketCodec
import com.example.bluemez.protocol.PacketType
import com.example.bluemez.protocol.PayloadCodecs
import com.example.bluemez.transfer.FileValidation
import com.example.bluemez.transfer.ImageOptimizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImageOptimizerTest {

    @Test
    fun computeInSampleSize_scalesPowerOfTwoSafely() {
        assertEquals(1, ImageOptimizer.computeInSampleSize(1200, 800, 1600))
        assertEquals(1, ImageOptimizer.computeInSampleSize(2000, 1500, 1600))
        assertEquals(2, ImageOptimizer.computeInSampleSize(3200, 2400, 1600))
        assertEquals(4, ImageOptimizer.computeInSampleSize(6400, 4800, 1600))
    }

    @Test
    fun optimizeFile_downscalesAndGeneratesThumbnailForOversizedImage() {
        val tempRoot = Files.createTempDirectory("bmz_img_test").toFile()
        try {
            val source = File(tempRoot, "large_photo.png")
            val outDir = File(tempRoot, "out")
            val thumbsDir = File(tempRoot, "thumbs")

            // Create an oversized 2400x1800 PNG (much larger than MAX_EDGE_PX = 1600)
            val bitmap = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint()
            for (i in 0 until 20) {
                paint.color = Color.rgb((i * 17) % 255, (i * 43) % 255, (i * 89) % 255)
                canvas.drawRect(i * 120f, 0f, (i + 1) * 120f, 1800f, paint)
            }
            FileOutputStream(source).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()

            val result = ImageOptimizer.optimizeFile(
                sourceFile = source,
                rawFileName = "large_photo.png",
                rawMimeType = "image/png",
                outputDir = outDir,
                thumbsDir = thumbsDir,
                transferId = "tx-123"
            )

            assertNotNull(result)
            result!!
            assertTrue(result.wasCompressed)
            assertTrue(result.optimizedFile.exists())
            assertTrue(result.optimizedSizeBytes > 0L)
            assertNotNull(result.thumbnailFile)
            assertTrue(result.thumbnailFile!!.exists())
            assertTrue(result.thumbnailFile!!.length() > 0L)
            assertTrue(
                "Optimized file should be smaller than uncompressed oversized PNG",
                result.optimizedSizeBytes < result.originalSizeBytes
            )
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun optimizeFile_returnsNullForMissingOrEmptyFile() {
        val tempRoot = Files.createTempDirectory("bmz_img_empty").toFile()
        try {
            val missing = File(tempRoot, "does_not_exist.jpg")
            assertNull(
                ImageOptimizer.optimizeFile(
                    sourceFile = missing,
                    rawFileName = "does_not_exist.jpg",
                    rawMimeType = "image/jpeg",
                    outputDir = File(tempRoot, "out"),
                    thumbsDir = File(tempRoot, "thumbs"),
                    transferId = "tx-miss"
                )
            )
            val empty = File(tempRoot, "empty.jpg").apply { createNewFile() }
            assertNull(
                ImageOptimizer.optimizeFile(
                    sourceFile = empty,
                    rawFileName = "empty.jpg",
                    rawMimeType = "image/jpeg",
                    outputDir = File(tempRoot, "out"),
                    thumbsDir = File(tempRoot, "thumbs"),
                    transferId = "tx-empty"
                )
            )
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun optimizeFile_preservesSmallImageWithoutReencoding() {
        val tempRoot = Files.createTempDirectory("bmz_img_small").toFile()
        try {
            val small = File(tempRoot, "icon.jpg")
            val bmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
            FileOutputStream(small).use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            bmp.recycle()

            val result = ImageOptimizer.optimizeFile(
                sourceFile = small,
                rawFileName = "icon.jpg",
                rawMimeType = "image/jpeg",
                outputDir = File(tempRoot, "out"),
                thumbsDir = File(tempRoot, "thumbs"),
                transferId = "tx-small"
            )
            assertNotNull(result)
            result!!
            assertEquals(false, result.wasCompressed)
            assertEquals(result.originalSizeBytes, result.optimizedSizeBytes)
            assertNotNull(result.thumbnailFile)
            assertTrue(result.thumbnailFile!!.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun defaultChunkSize_encodesWellWithinProtocolLimit() {
        val raw = ByteArray(FileValidation.DEFAULT_CHUNK_SIZE_BYTES) { (it % 127).toByte() }
        val payload = PayloadCodecs.encodeFileChunk(
            PayloadCodecs.FileChunkPayload(
                transferId = "transfer-chunk-bound",
                chunkIndex = 0,
                totalChunks = 1,
                iv = ByteArray(12) { 1 },
                encryptedChunk = raw
            )
        )
        val packet = MeshPacket(
            type = PacketType.FILE_CHUNK,
            packetId = "tchk-transfer-chunk-bound-0",
            senderId = "peerA",
            recipientId = "peerB",
            payload = payload
        )
        val encoded = PacketCodec.encode(packet)
        assertTrue(encoded.size < BlueMezProtocol.MAX_BODY_BYTES)
        val decoded = PacketCodec.decodeFrameBytes(encoded)
        assertEquals(packet.packetId, decoded.packetId)
    }
}
