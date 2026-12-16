package com.futebadosparcas.data.datasource

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.scale
import com.futebadosparcas.util.AppLogger
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.storageMetadata
import java.io.ByteArrayOutputStream

/**
 * Pipeline compartilhado de validação, redimensionamento, compressão e metadados
 * para uploads de fotos (perfil, grupo e quadra).
 */
internal object PhotoUploadUtils {

    const val HIGH_QUALITY = 90
    const val MEDIUM_QUALITY = 85
    const val LOW_QUALITY = 75
    const val CACHE_CONTROL_HEADER = "public, max-age=2592000"

    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte())
    private val WEBP_MAGIC = byteArrayOf(0x52.toByte(), 0x49.toByte(), 0x46.toByte(), 0x46.toByte())

    data class ProcessedImageData(
        val bitmap: Bitmap,
        val bytes: ByteArray,
        val format: String,
        val originalSize: Int
    )

    fun getFileSize(context: Context, uri: Uri, tag: String): Long {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                pfd.statSize
            } ?: 0L
        } catch (e: Exception) {
            AppLogger.w(tag) { "Error getting file size: ${e.message}" }
            0L
        }
    }

    fun hasValidImageMagicBytes(context: Context, uri: Uri, tag: String): Boolean {
        val magicBytes = readMagicBytes(context, uri, tag)
        return magicBytes.startsWith(JPEG_MAGIC) ||
            magicBytes.startsWith(PNG_MAGIC) ||
            magicBytes.startsWith(WEBP_MAGIC)
    }

    private fun readMagicBytes(context: Context, uri: Uri, tag: String): ByteArray {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val header = ByteArray(12)
                stream.read(header)
                header
            } ?: byteArrayOf()
        } catch (e: Exception) {
            AppLogger.w(tag) { "Error reading magic bytes: ${e.message}" }
            byteArrayOf()
        }
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (this.size < prefix.size) return false
        for (i in prefix.indices) {
            if (this[i] != prefix[i]) return false
        }
        return true
    }

    fun decodeImage(context: Context, uri: Uri): Pair<Int, Bitmap> {
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            val size = stream.available()
            val bitmap = BitmapFactory.decodeStream(stream)
                ?: throw IllegalStateException("Não foi possível decodificar a imagem")
            size to bitmap
        } ?: throw IllegalStateException("Não foi possível abrir a imagem")
    }

    fun getAdaptiveQuality(originalSizeBytes: Int): Int {
        val sizeKB = originalSizeBytes / 1024
        return when {
            sizeKB < 500 -> HIGH_QUALITY
            sizeKB < 1500 -> MEDIUM_QUALITY
            else -> LOW_QUALITY
        }
    }

    fun compressImage(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int
    ): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(format, quality, stream)
        return stream.toByteArray()
    }

    fun createAspectThumbnailBytes(
        bitmap: Bitmap,
        maxWidth: Int,
        maxHeight: Int,
        quality: Int = MEDIUM_QUALITY
    ): ByteArray {
        val ratio = minOf(maxWidth.toFloat() / bitmap.width, maxHeight.toFloat() / bitmap.height)
        val newWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val newHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        val thumbBitmap = bitmap.scale(newWidth, newHeight, true)
        return try {
            compressImage(thumbBitmap, Bitmap.CompressFormat.JPEG, quality)
        } finally {
            if (thumbBitmap != bitmap) {
                thumbBitmap.recycle()
            }
        }
    }

    fun createSquareThumbnailBytes(
        bitmap: Bitmap,
        targetSize: Int,
        quality: Int = MEDIUM_QUALITY
    ): ByteArray {
        val thumbBitmap = Bitmap.createScaledBitmap(bitmap, targetSize, targetSize, true)
        return try {
            compressImage(thumbBitmap, Bitmap.CompressFormat.JPEG, quality)
        } finally {
            if (thumbBitmap != bitmap) {
                thumbBitmap.recycle()
            }
        }
    }

    fun resizeToMaxDimensions(bitmap: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxWidth && height <= maxHeight) {
            return bitmap
        }
        val ratio = minOf(maxWidth.toFloat() / width, maxHeight.toFloat() / height)
        val newWidth = (width * ratio).toInt().coerceAtLeast(1)
        val newHeight = (height * ratio).toInt().coerceAtLeast(1)
        return bitmap.scale(newWidth, newHeight, true)
    }

    fun createUploadMetadata(
        originalSize: Int,
        compressedSize: Int,
        width: Int,
        height: Int,
        format: String,
        uploaderFallback: String = "unknown"
    ): StorageMetadata {
        return storageMetadata {
            contentType = "image/jpeg"
            cacheControl = CACHE_CONTROL_HEADER
            setCustomMetadata("uploader_id", currentUserIdOr(uploaderFallback))
            setCustomMetadata("upload_timestamp", System.currentTimeMillis().toString())
            setCustomMetadata("original_size_kb", (originalSize / 1024).toString())
            setCustomMetadata("compressed_size_kb", (compressedSize / 1024).toString())
            setCustomMetadata("width", width.toString())
            setCustomMetadata("height", height.toString())
            setCustomMetadata("format", format)
            val compressionRatio = if (originalSize > 0) {
                ((1 - compressedSize.toFloat() / originalSize) * 100).toInt()
            } else {
                0
            }
            setCustomMetadata("compression_ratio", "$compressionRatio%")
        }
    }

    private fun currentUserIdOr(fallback: String): String {
        return try {
            FirebaseAuth.getInstance().currentUser?.uid ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }
}
