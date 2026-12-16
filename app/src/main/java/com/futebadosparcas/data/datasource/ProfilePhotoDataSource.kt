package com.futebadosparcas.data.datasource

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.futebadosparcas.util.AppLogger
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.storageMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlin.coroutines.CoroutineContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * DataSource melhorado para gerenciar upload e processamento de fotos.
 *
 * MELHORIAS IMPLEMENTADAS:
 * - Image Resizing otimizado (400x400 para profile)
 * - WebP quando disponível (Android 4.2+)
 * - Validação de Magic Bytes
 * - Compressão Adaptativa baseada no tamanho original
 * - Metadados de Upload (uploader_id, timestamp, original_size)
 * - Upload Progress Indicator via Flow
 * - Cache-Control nos metadados (30 dias)
 *
 * CMD-06: Padroniza o pipeline de foto de perfil.
 */
class ProfilePhotoDataSource constructor(
    private val storage: FirebaseStorage,
    private val context: Context
) {
    companion object {
        private const val TAG = "ProfilePhotoDataSource"

        // Dimensões otimizadas
        private const val PROFILE_PHOTO_SIZE = 400  // 400x400 é suficiente para profile
        private const val THUMBNAIL_SIZE = 150       // Para listagens

        // Paths padronizados
        private const val PROFILE_PHOTO_PATH = "users"
        private const val PROFILE_PHOTO_NAME = "profile.jpg"
        private const val THUMBNAIL_NAME = "thumb.jpg"
    }

    /**
     * Resultado do upload de foto com progresso.
     */
    sealed class UploadResult {
        data class Success(val url: String, val thumbnailUrl: String? = null) : UploadResult()
        data class Progress(val bytesTransferred: Long, val totalBytes: Long) : UploadResult() {
            val percent: Int get() = if (totalBytes > 0) ((bytesTransferred * 100) / totalBytes).toInt() else 0
        }
        data class Error(val message: String, val isRecoverable: Boolean = true) : UploadResult()
        data object FileTooLarge : UploadResult()
        data object InvalidImage : UploadResult()
    }

    /**
     * Processa e faz upload de uma foto de perfil com progresso.
     *
     * @param userId ID do usuário
     * @param imageUri URI da imagem selecionada
     * @return Flow<UploadResult> com progresso e resultado final
     */
    fun uploadProfilePhotoWithProgress(userId: String, imageUri: Uri): Flow<UploadResult> = callbackFlow {
        try {
            AppLogger.d(TAG) { "Starting profile photo upload for user: $userId" }

            // 1. Validar arquivo
            val validationResult = validateImageFile(imageUri)
            if (validationResult != null) {
                trySend(validationResult)
                close()
                return@callbackFlow
            }

            // 2. Decodificar e processar imagem
            val processedData = processImage(imageUri)
            if (!ProfilePhotoValidation.isUploadSizeAllowed(processedData.bytes.size)) {
                AppLogger.w(TAG) {
                    "Compressed profile photo is outside the Storage limit: ${processedData.bytes.size} bytes"
                }
                trySend(UploadResult.FileTooLarge)
                close()
                return@callbackFlow
            }
            val thumbnailData = createThumbnail(processedData.bitmap)

            AppLogger.d(TAG) { "Processing complete - Main: ${processedData.bytes.size}KB, Thumb: ${thumbnailData.size}KB" }

            // 3. Preparar metadados
            val metadata = createUploadMetadata(
                originalSize = processedData.originalSize,
                compressedSize = processedData.bytes.size,
                width = processedData.bitmap.width,
                height = processedData.bitmap.height,
                format = processedData.format
            )

            // 4. Upload da foto principal com progresso
            val storageRef = storage.reference
                .child("$PROFILE_PHOTO_PATH/$userId/$PROFILE_PHOTO_NAME")

            val uploadTask = storageRef.putBytes(processedData.bytes, metadata)

            // Listener de progresso
            uploadTask.addOnProgressListener { snapshot ->
                val progress = UploadResult.Progress(
                    bytesTransferred = snapshot.bytesTransferred,
                    totalBytes = snapshot.totalByteCount
                )
                trySend(progress)
            }.addOnSuccessListener {
                // Upload completo - usar Tasks API para obter URL
                storageRef.downloadUrl.addOnSuccessListener { uri ->
                    // Upload do thumbnail no escopo do callbackFlow (cancela junto
                    // com o Flow via awaitClose) em vez de um CoroutineScope solto.
                    launch(Dispatchers.IO) {
                        val thumbUrl = uploadThumbnail(userId, thumbnailData)
                        trySend(UploadResult.Success(uri.toString(), thumbUrl))
                        close()
                    }
                }.addOnFailureListener { e ->
                    trySend(UploadResult.Error("Erro ao obter URL: ${e.message}"))
                    close()
                }
            }.addOnFailureListener { e ->
                AppLogger.e(TAG, "Upload failed", e)
                trySend(UploadResult.Error(e.message ?: "Erro no upload"))
                close()
            }

            // FIX #584/H8: era `uploadTask.pause()` que NÃO libera recursos
            // nem detacha listeners. Quando o consumer cancela (user navega
            // out mid-upload), upload continuava em bg consumindo bandwidth
            // e listeners ficavam órfãos chamando trySend em channel fechado.
            // Correto: cancel() para abort imediato + cleanup.
            awaitClose {
                uploadTask.cancel()
            }

        } catch (e: Exception) {
            AppLogger.e(TAG, "Error in upload flow", e)
            trySend(UploadResult.Error(e.message ?: "Erro desconhecido"))
            close()
        }
    }

    /**
     * Processa e faz upload de uma foto de perfil (versão simplificada sem progresso).
     */
    suspend fun uploadProfilePhoto(userId: String, imageUri: Uri): UploadResult {
        return withContext(Dispatchers.IO) {
            try {
                AppLogger.d(TAG) { "Starting profile photo upload for user: $userId" }

                // 1. Validar arquivo
                val validationResult = validateImageFile(imageUri)
                if (validationResult != null) {
                    return@withContext validationResult
                }

                // 2. Decodificar e processar imagem
                val processedData = processImage(imageUri)
                if (!ProfilePhotoValidation.isUploadSizeAllowed(processedData.bytes.size)) {
                    AppLogger.w(TAG) {
                        "Compressed profile photo is outside the Storage limit: ${processedData.bytes.size} bytes"
                    }
                    return@withContext UploadResult.FileTooLarge
                }

                AppLogger.d(TAG) { "Processing complete - Size: ${processedData.bytes.size}KB, " +
                        "Format: ${processedData.format}, ${processedData.bitmap.width}x${processedData.bitmap.height}" }

                // 3. Preparar metadados
                val metadata = createUploadMetadata(
                    originalSize = processedData.originalSize,
                    compressedSize = processedData.bytes.size,
                    width = processedData.bitmap.width,
                    height = processedData.bitmap.height,
                    format = processedData.format
                )

                // 4. Upload
                val storageRef = storage.reference
                    .child("$PROFILE_PHOTO_PATH/$userId/$PROFILE_PHOTO_NAME")

                AppLogger.d(TAG) { "Uploading to: $PROFILE_PHOTO_PATH/$userId/$PROFILE_PHOTO_NAME" }

                val uploadTask = storageRef.putBytes(processedData.bytes, metadata).await()
                val downloadUrl = uploadTask.storage.downloadUrl.await().toString()

                // 5. Upload do thumbnail em paralelo
                val thumbnailData = createThumbnail(processedData.bitmap)
                uploadThumbnail(userId, thumbnailData)

                AppLogger.d(TAG) { "Upload successful: $downloadUrl" }

                UploadResult.Success(downloadUrl)

            } catch (e: Exception) {
                AppLogger.e(TAG, "Error uploading profile photo", e)
                val isRecoverable = when {
                    e.message?.contains("network", ignoreCase = true) == true -> true
                    e.message?.contains("timeout", ignoreCase = true) == true -> true
                    e.message?.contains("storage", ignoreCase = true) == true -> false
                    else -> true
                }
                UploadResult.Error(
                    message = e.message ?: "Erro ao fazer upload da foto",
                    isRecoverable = isRecoverable
                )
            }
        }
    }

    /**
     * Valida o arquivo de imagem:
     * - Tamanho máximo
     * - Magic bytes (conteúdo real, não só extensão)
     */
    private fun validateImageFile(uri: Uri): UploadResult? {
        val fileSize = PhotoUploadUtils.getFileSize(context, uri, TAG)
        if (!ProfilePhotoValidation.isSourceSizeAllowed(fileSize)) {
            AppLogger.w(TAG) {
                "Source profile photo is too large: ${fileSize / 1024 / 1024} MiB (max: 10 MiB)"
            }
            return UploadResult.FileTooLarge
        }

        if (!PhotoUploadUtils.hasValidImageMagicBytes(context, uri, TAG)) {
            AppLogger.w(TAG) { "Invalid image file (magic bytes mismatch)" }
            return UploadResult.InvalidImage
        }

        return null
    }

    /**
     * Processa a imagem: redimensiona, comprime e otimiza.
     */
    private fun processImage(uri: Uri): PhotoUploadUtils.ProcessedImageData {
        val (originalSize, originalBitmap) = PhotoUploadUtils.decodeImage(context, uri)
        AppLogger.d(TAG) { "Original: ${originalBitmap.width}x${originalBitmap.height}, ${originalSize / 1024}KB" }

        val resizedBitmap = resizeToSquare(originalBitmap, PROFILE_PHOTO_SIZE)
        val compressFormat = Bitmap.CompressFormat.JPEG
        val quality = PhotoUploadUtils.getAdaptiveQuality(originalSize)
        val compressedBytes = PhotoUploadUtils.compressImage(resizedBitmap, compressFormat, quality)

        AppLogger.d(TAG) {
            "Compressed: ${resizedBitmap.width}x${resizedBitmap.height}, ${compressedBytes.size / 1024}KB ($quality% quality)"
        }

        if (originalBitmap != resizedBitmap) {
            originalBitmap.recycle()
        }

        return PhotoUploadUtils.ProcessedImageData(
            bitmap = resizedBitmap,
            bytes = compressedBytes,
            format = compressFormat.name,
            originalSize = originalSize
        )
    }

    /**
     * Redimensiona a imagem para um quadrado do tamanho especificado.
     * Faz crop central se a imagem não for quadrada.
     */
    private fun resizeToSquare(bitmap: Bitmap, targetSize: Int): Bitmap {
        if (bitmap.width == bitmap.height && bitmap.width == targetSize) {
            return bitmap
        }

        val size = minOf(bitmap.width, bitmap.height)
        val x = (bitmap.width - size) / 2
        val y = (bitmap.height - size) / 2

        val croppedBitmap = if (x > 0 || y > 0) {
            Bitmap.createBitmap(bitmap, x, y, size, size)
        } else {
            bitmap
        }

        val result = if (croppedBitmap.width != targetSize) {
            Bitmap.createScaledBitmap(croppedBitmap, targetSize, targetSize, true)
        } else {
            croppedBitmap
        }

        if (croppedBitmap != bitmap && croppedBitmap != result) {
            croppedBitmap.recycle()
        }

        return result
    }

    /**
     * Cria um thumbnail da imagem.
     */
    private fun createThumbnail(bitmap: Bitmap): ByteArray =
        PhotoUploadUtils.createSquareThumbnailBytes(bitmap, THUMBNAIL_SIZE)

    /**
     * Faz upload do thumbnail.
     */
    private suspend fun uploadThumbnail(userId: String, bytes: ByteArray): String? {
        return try {
            val thumbRef = storage.reference
                .child("$PROFILE_PHOTO_PATH/$userId/$THUMBNAIL_NAME")

            val metadata = storageMetadata {
                contentType = "image/jpeg"
                setCustomMetadata("type", "thumbnail")
                setCustomMetadata("size", THUMBNAIL_SIZE.toString())
                cacheControl = PhotoUploadUtils.CACHE_CONTROL_HEADER
            }

            thumbRef.putBytes(bytes, metadata).await()
            thumbRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            AppLogger.w(TAG) { "Failed to upload thumbnail: ${e.message}" }
            null
        }
    }

    /**
     * Cria metadados para o upload com informações úteis.
     */
    private fun createUploadMetadata(
        originalSize: Int,
        compressedSize: Int,
        width: Int,
        height: Int,
        format: String
    ): StorageMetadata = PhotoUploadUtils.createUploadMetadata(
        originalSize = originalSize,
        compressedSize = compressedSize,
        width = width,
        height = height,
        format = format
    )

    /**
     * Salva uma URI temporariamente para uso posterior.
     */
    suspend fun saveTempImage(uri: Uri): String? {
        return withContext(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext null
                val tempFile = File(context.cacheDir, "temp_profile_photo_${System.currentTimeMillis()}.jpg")

                inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }

                tempFile.absolutePath
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error saving temp image", e)
                null
            }
        }
    }

    /**
     * Limpa arquivos temporários de foto de perfil.
     */
    fun clearTempImages() {
        try {
            val cacheDir = context.cacheDir
            cacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("temp_profile_photo_")) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG) { "Error clearing temp images: ${e.message}" }
        }
    }

    /**
     * Obtém a URL da foto de perfil do usuário.
     */
    suspend fun getProfilePhotoUrl(userId: String): String? {
        return try {
            val storageRef = storage.reference.child("$PROFILE_PHOTO_PATH/$userId/$PROFILE_PHOTO_NAME")
            storageRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            AppLogger.d(TAG) { "No profile photo found for user: $userId" }
            null
        }
    }

    /**
     * Obtém a URL do thumbnail do usuário.
     */
    suspend fun getThumbnailUrl(userId: String): String? {
        return try {
            val storageRef = storage.reference.child("$PROFILE_PHOTO_PATH/$userId/$THUMBNAIL_NAME")
            storageRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            // Fallback para foto principal se thumbnail não existir
            getProfilePhotoUrl(userId)
        }
    }

    /**
     * Deleta a foto de perfil do usuário.
     */
    suspend fun deleteProfilePhoto(userId: String): Boolean {
        return try {
            val photoRef = storage.reference.child("$PROFILE_PHOTO_PATH/$userId/$PROFILE_PHOTO_NAME")
            val thumbRef = storage.reference.child("$PROFILE_PHOTO_PATH/$userId/$THUMBNAIL_NAME")

            // Deletar ambos em paralelo
            coroutineScope {
                launch { photoRef.delete().await() }
                launch { thumbRef.delete().await() }
            }

            AppLogger.d(TAG) { "Profile photo deleted for user: $userId" }
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting profile photo", e)
            false
        }
    }

    /**
     * Retorna um placeholder URL para usuários sem foto.
     */
    fun getPlaceholderUrl(): String {
        return "android.resource://${context.packageName}/drawable/ic_profile_placeholder"
    }
}
