package com.futebadosparcas.data.datasource

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import com.futebadosparcas.util.AppLogger
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.storageMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

/**
 * DataSource para gerenciar upload e processamento de fotos de quadras (fields).
 *
 * Implementa o mesmo padrão de qualidade do ProfilePhotoDataSource:
 * - Validação de tamanho máximo (3MB - quadras podem precisar de mais detalhe)
 * - Validação de magic bytes (JPEG, PNG, WebP)
 * - Compressão adaptativa baseada no tamanho original
 * - Redimensionamento para 1200x800 (landscape típico para quadras)
 * - Geração de thumbnail (400x300) para listagens
 * - Metadados de upload (uploader_id, timestamp, compression_ratio)
 * - Cache-Control headers (30 dias)
 * - Progress tracking via Flow
 *
 * Path no Storage: locations/{locationId}/fields/{fieldId}/photo.jpg
 *                 + locations/{locationId}/fields/{fieldId}/thumb.jpg
 */
class FieldPhotoDataSource constructor(
    private val storage: FirebaseStorage,
    private val context: Context
) {
    companion object {
        private const val TAG = "FieldPhotoDataSource"

        // Limites de tamanho (quadras podem precisar de mais detalhe)
        private const val MAX_FILE_SIZE_MB = 3
        private const val MAX_FILE_SIZE_BYTES = MAX_FILE_SIZE_MB * 1024 * 1024

        // Dimensões otimizadas (landscape para fotos de quadras)
        private const val FIELD_PHOTO_MAX_WIDTH = 1200
        private const val FIELD_PHOTO_MAX_HEIGHT = 800
        private const val THUMBNAIL_MAX_WIDTH = 400
        private const val THUMBNAIL_MAX_HEIGHT = 300

        // Paths padronizados
        private const val LOCATIONS_PATH = "locations"
        private const val FIELDS_FOLDER = "fields"
        private const val PHOTO_NAME = "photo.jpg"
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
     * Processa e faz upload de uma foto de quadra com progresso.
     *
     * @param locationId ID do local
     * @param fieldId ID da quadra (ou timestamp se nova quadra)
     * @param imageUri URI da imagem selecionada
     * @return Flow<UploadResult> com progresso e resultado final
     */
    fun uploadFieldPhotoWithProgress(
        locationId: String,
        fieldId: String,
        imageUri: Uri
    ): Flow<UploadResult> = callbackFlow {
        try {
            AppLogger.d(TAG) { "Starting field photo upload for location: $locationId, field: $fieldId" }

            // 1. Validar arquivo
            val validationResult = validateImageFile(imageUri)
            if (validationResult != null) {
                trySend(validationResult)
                close()
                return@callbackFlow
            }

            // 2. Decodificar e processar imagem
            val processedData = processImage(imageUri)
            val thumbnailData = createThumbnail(processedData.bitmap)

            AppLogger.d(TAG) { "Processing complete - Main: ${processedData.bytes.size / 1024}KB, Thumb: ${thumbnailData.size / 1024}KB" }

            // 3. Preparar metadados
            val metadata = createUploadMetadata(
                originalSize = processedData.originalSize,
                compressedSize = processedData.bytes.size,
                width = processedData.bitmap.width,
                height = processedData.bitmap.height,
                format = processedData.format
            )

            // 4. Upload da foto principal com progresso
            val storagePath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$PHOTO_NAME"
            val storageRef = storage.reference.child(storagePath)

            val uploadTask = storageRef.putBytes(processedData.bytes, metadata)

            // Listener de progresso
            uploadTask.addOnProgressListener { snapshot ->
                val progress = UploadResult.Progress(
                    bytesTransferred = snapshot.bytesTransferred,
                    totalBytes = snapshot.totalByteCount
                )
                trySend(progress)
            }.addOnSuccessListener {
                // Upload completo - obter URL
                storageRef.downloadUrl.addOnSuccessListener { uri ->
                    // Upload do thumbnail no escopo do callbackFlow (cancela junto
                    // com o Flow via awaitClose) em vez de um CoroutineScope solto.
                    launch(Dispatchers.IO) {
                        val thumbUrl = uploadThumbnail(locationId, fieldId, thumbnailData)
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

            // FIX #584/H8: pause() não libera recursos. Use cancel() pra abort.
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
     * Processa e faz upload de uma foto de quadra (versão simplificada sem progresso).
     *
     * @param locationId ID do local
     * @param fieldId ID da quadra (ou timestamp se nova quadra)
     * @param imageUri URI da imagem selecionada (pode ser content:// ou file://)
     * @return UploadResult com URL da foto ou erro
     */
    suspend fun uploadFieldPhoto(
        locationId: String,
        fieldId: String,
        imageUri: Uri
    ): UploadResult {
        return withContext(Dispatchers.IO) {
            try {
                AppLogger.d(TAG) { "Starting field photo upload for location: $locationId, field: $fieldId" }

                // 1. Validar arquivo
                val validationResult = validateImageFile(imageUri)
                if (validationResult != null) {
                    return@withContext validationResult
                }

                // 2. Decodificar e processar imagem
                val processedData = processImage(imageUri)

                AppLogger.d(TAG) { "Processing complete - Size: ${processedData.bytes.size / 1024}KB, " +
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
                val storagePath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$PHOTO_NAME"
                val storageRef = storage.reference.child(storagePath)

                AppLogger.d(TAG) { "Uploading to: $storagePath" }

                val uploadTask = storageRef.putBytes(processedData.bytes, metadata).await()
                val downloadUrl = uploadTask.storage.downloadUrl.await().toString()

                // 5. Upload do thumbnail
                val thumbnailData = createThumbnail(processedData.bitmap)
                val thumbUrl = uploadThumbnail(locationId, fieldId, thumbnailData)

                // 6. Liberar bitmap
                processedData.bitmap.recycle()

                AppLogger.d(TAG) { "Upload successful: $downloadUrl" }

                UploadResult.Success(downloadUrl, thumbUrl)

            } catch (e: Exception) {
                AppLogger.e(TAG, "Error uploading field photo", e)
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
     * Processa e faz upload a partir de um file path (compatibilidade com API existente).
     *
     * @param locationId ID do local
     * @param fieldId ID da quadra
     * @param filePath Caminho do arquivo (content:// ou file://)
     * @return UploadResult com URL da foto ou erro
     */
    suspend fun uploadFieldPhotoFromPath(
        locationId: String,
        fieldId: String,
        filePath: String
    ): UploadResult {
        val uri = when {
            filePath.startsWith("content://") -> filePath.toUri()
            filePath.startsWith("file://") -> filePath.toUri()
            else -> Uri.fromFile(File(filePath))
        }
        return uploadFieldPhoto(locationId, fieldId, uri)
    }

    /**
     * Valida o arquivo de imagem:
     * - Tamanho máximo
     * - Magic bytes (conteúdo real, não só extensão)
     */
    private fun validateImageFile(uri: Uri): UploadResult? {
        val fileSize = PhotoUploadUtils.getFileSize(context, uri, TAG)
        if (fileSize > MAX_FILE_SIZE_BYTES) {
            AppLogger.w(TAG) { "File too large: ${fileSize / 1024 / 1024}MB (max: $MAX_FILE_SIZE_MB MB)" }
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

        val resizedBitmap = PhotoUploadUtils.resizeToMaxDimensions(
            originalBitmap,
            FIELD_PHOTO_MAX_WIDTH,
            FIELD_PHOTO_MAX_HEIGHT
        )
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
     * Cria um thumbnail da imagem.
     */
    private fun createThumbnail(bitmap: Bitmap): ByteArray =
        PhotoUploadUtils.createAspectThumbnailBytes(bitmap, THUMBNAIL_MAX_WIDTH, THUMBNAIL_MAX_HEIGHT)

    /**
     * Faz upload do thumbnail.
     */
    private suspend fun uploadThumbnail(
        locationId: String,
        fieldId: String,
        bytes: ByteArray
    ): String? {
        return try {
            val thumbPath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$THUMBNAIL_NAME"
            val thumbRef = storage.reference.child(thumbPath)

            val metadata = storageMetadata {
                contentType = "image/jpeg"
                setCustomMetadata("type", "thumbnail")
                setCustomMetadata("max_width", THUMBNAIL_MAX_WIDTH.toString())
                setCustomMetadata("max_height", THUMBNAIL_MAX_HEIGHT.toString())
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
     * Obtém a URL da foto da quadra.
     */
    suspend fun getFieldPhotoUrl(locationId: String, fieldId: String): String? {
        return try {
            val storagePath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$PHOTO_NAME"
            val storageRef = storage.reference.child(storagePath)
            storageRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            AppLogger.d(TAG) { "No photo found for field: $fieldId" }
            null
        }
    }

    /**
     * Obtém a URL do thumbnail da quadra.
     */
    suspend fun getThumbnailUrl(locationId: String, fieldId: String): String? {
        return try {
            val thumbPath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$THUMBNAIL_NAME"
            val storageRef = storage.reference.child(thumbPath)
            storageRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            // Fallback para foto principal se thumbnail não existir
            getFieldPhotoUrl(locationId, fieldId)
        }
    }

    /**
     * Deleta a foto da quadra.
     */
    suspend fun deleteFieldPhoto(locationId: String, fieldId: String): Boolean {
        return try {
            val photoPath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$PHOTO_NAME"
            val thumbPath = "$LOCATIONS_PATH/$locationId/$FIELDS_FOLDER/$fieldId/$THUMBNAIL_NAME"

            val photoRef = storage.reference.child(photoPath)
            val thumbRef = storage.reference.child(thumbPath)

            // Deletar ambos (ignorar erro se não existir, mas logar)
            try { photoRef.delete().await() } catch (e: Exception) { AppLogger.w(TAG) { "Falha ao deletar foto principal: ${e.message}" } }
            try { thumbRef.delete().await() } catch (e: Exception) { AppLogger.w(TAG) { "Falha ao deletar thumbnail: ${e.message}" } }

            AppLogger.d(TAG) { "Field photo deleted for field: $fieldId" }
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting field photo", e)
            false
        }
    }
}
