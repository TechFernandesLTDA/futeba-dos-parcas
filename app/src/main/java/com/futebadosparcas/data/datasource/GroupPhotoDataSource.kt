package com.futebadosparcas.data.datasource

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.futebadosparcas.util.AppLogger
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.google.firebase.storage.storageMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * DataSource para gerenciar upload e processamento de fotos de grupos.
 *
 * Implementa o mesmo padrão de qualidade do ProfilePhotoDataSource:
 * - Validação de tamanho máximo (2MB)
 * - Validação de magic bytes (JPEG, PNG, WebP)
 * - Compressão adaptativa baseada no tamanho original
 * - Redimensionamento para 600x600 (grupos podem precisar de mais resolução)
 * - Geração de thumbnail (200x200) para listagens
 * - Metadados de upload (uploader_id, timestamp, compression_ratio)
 * - Cache-Control headers (30 dias)
 * - Progress tracking via Flow
 *
 * Path no Storage: groups/{groupId}/logo.jpg + groups/{groupId}/thumb.jpg
 */
class GroupPhotoDataSource constructor(
    private val storage: FirebaseStorage,
    private val context: Context
) {
    companion object {
        private const val TAG = "GroupPhotoDataSource"

        // Limites de tamanho
        private const val MAX_FILE_SIZE_MB = 2
        private const val MAX_FILE_SIZE_BYTES = MAX_FILE_SIZE_MB * 1024 * 1024

        // Dimensões otimizadas (grupos podem precisar de mais resolução que perfil)
        private const val GROUP_PHOTO_SIZE = 600  // 600x600 para logo
        private const val THUMBNAIL_SIZE = 200     // Para listagens

        // Paths padronizados
        private const val GROUPS_PATH = "groups"
        private const val LOGO_NAME = "logo.jpg"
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
     * Processa e faz upload de uma foto de grupo com progresso.
     *
     * @param groupId ID do grupo
     * @param imageUri URI da imagem selecionada
     * @return Flow<UploadResult> com progresso e resultado final
     */
    fun uploadGroupPhotoWithProgress(groupId: String, imageUri: Uri): Flow<UploadResult> = callbackFlow {
        try {
            AppLogger.d(TAG) { "Starting group photo upload for group: $groupId" }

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
            val storageRef = storage.reference
                .child("$GROUPS_PATH/$groupId/$LOGO_NAME")

            val uploadTask = storageRef.putBytes(processedData.bytes, metadata)

            // Listeners de progresso/sucesso/falha
            val progressListener = com.google.firebase.storage.OnProgressListener<com.google.firebase.storage.UploadTask.TaskSnapshot> { snapshot ->
                val progress = UploadResult.Progress(
                    bytesTransferred = snapshot.bytesTransferred,
                    totalBytes = snapshot.totalByteCount
                )
                trySend(progress)
            }

            val successListener = com.google.android.gms.tasks.OnSuccessListener<com.google.firebase.storage.UploadTask.TaskSnapshot> {
                // Upload completo - obter URL
                storageRef.downloadUrl.addOnSuccessListener { uri ->
                    // Upload do thumbnail no escopo do callbackFlow (cancela junto
                    // com o Flow via awaitClose) em vez de um CoroutineScope solto.
                    launch(Dispatchers.IO) {
                        val thumbUrl = uploadThumbnail(groupId, thumbnailData)
                        trySend(UploadResult.Success(uri.toString(), thumbUrl))
                        close()
                    }
                }.addOnFailureListener { e ->
                    AppLogger.e(TAG, "Failed to get download URL", e)
                    val errorMessage = parseStorageError(e)
                    trySend(UploadResult.Error(errorMessage.first, errorMessage.second))
                    close()
                }
            }

            val failureListener = com.google.android.gms.tasks.OnFailureListener { e: Exception ->
                AppLogger.e(TAG, "Upload failed", e)
                val errorMessage = parseStorageError(e)
                trySend(UploadResult.Error(errorMessage.first, errorMessage.second))
                close()
            }

            uploadTask.addOnProgressListener(progressListener)
            uploadTask.addOnSuccessListener(successListener)
            uploadTask.addOnFailureListener(failureListener)

            // FIX #584/H8: pause() não libera recursos. Use cancel() pra abort.
            awaitClose {
                uploadTask.removeOnProgressListener(progressListener)
                uploadTask.removeOnSuccessListener(successListener)
                uploadTask.removeOnFailureListener(failureListener)
                uploadTask.cancel()
            }

        } catch (e: Exception) {
            AppLogger.e(TAG, "Error in upload flow", e)
            trySend(UploadResult.Error(e.message ?: "Erro desconhecido"))
            close()
        }
    }

    /**
     * Processa e faz upload de uma foto de grupo (versão simplificada sem progresso).
     *
     * @param groupId ID do grupo
     * @param imageUri URI da imagem selecionada
     * @return UploadResult com URL da foto ou erro
     */
    suspend fun uploadGroupPhoto(groupId: String, imageUri: Uri): UploadResult {
        return withContext(Dispatchers.IO) {
            try {
                AppLogger.d(TAG) { "Starting group photo upload for group: $groupId" }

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
                val storageRef = storage.reference
                    .child("$GROUPS_PATH/$groupId/$LOGO_NAME")

                AppLogger.d(TAG) { "Uploading to: $GROUPS_PATH/$groupId/$LOGO_NAME" }

                val uploadTask = storageRef.putBytes(processedData.bytes, metadata).await()
                val downloadUrl = uploadTask.storage.downloadUrl.await().toString()

                // 5. Upload do thumbnail
                val thumbnailData = createThumbnail(processedData.bitmap)
                val thumbUrl = uploadThumbnail(groupId, thumbnailData)

                // 6. Liberar bitmap
                processedData.bitmap.recycle()

                AppLogger.d(TAG) { "Upload successful: $downloadUrl" }

                UploadResult.Success(downloadUrl, thumbUrl)

            } catch (e: Exception) {
                AppLogger.e(TAG, "Error uploading group photo", e)

                // Mapear erros específicos do Firebase Storage para mensagens amigáveis
                val errorMessage = e.message ?: ""
                val (message, isRecoverable) = when {
                    // Erro de permissão (403) - pode ser rate limiting do App Check
                    errorMessage.contains("403") ||
                    errorMessage.contains("permission", ignoreCase = true) ||
                    errorMessage.contains("not authorized", ignoreCase = true) -> {
                        "Sem permissão para fazer upload. Tente novamente em alguns minutos." to false
                    }
                    // Erro de autenticação
                    errorMessage.contains("401") ||
                    errorMessage.contains("unauthenticated", ignoreCase = true) -> {
                        "Sessão expirada. Faça login novamente." to false
                    }
                    // Rate limiting
                    errorMessage.contains("Too many", ignoreCase = true) ||
                    errorMessage.contains("rate", ignoreCase = true) -> {
                        "Muitas tentativas. Aguarde alguns minutos e tente novamente." to true
                    }
                    // Erro de rede
                    errorMessage.contains("network", ignoreCase = true) ||
                    errorMessage.contains("timeout", ignoreCase = true) ||
                    errorMessage.contains("connection", ignoreCase = true) -> {
                        "Erro de conexão. Verifique sua internet e tente novamente." to true
                    }
                    // Cota excedida
                    errorMessage.contains("quota", ignoreCase = true) -> {
                        "Limite de armazenamento atingido." to false
                    }
                    // Erro genérico
                    else -> {
                        "Erro ao fazer upload da foto. Tente novamente." to true
                    }
                }

                UploadResult.Error(message = message, isRecoverable = isRecoverable)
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

        val resizedBitmap = PhotoUploadUtils.resizeToMaxDimensions(originalBitmap, GROUP_PHOTO_SIZE, GROUP_PHOTO_SIZE)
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
        PhotoUploadUtils.createAspectThumbnailBytes(bitmap, THUMBNAIL_SIZE, THUMBNAIL_SIZE)

    /**
     * Faz upload do thumbnail.
     */
    private suspend fun uploadThumbnail(groupId: String, bytes: ByteArray): String? {
        return try {
            val thumbRef = storage.reference
                .child("$GROUPS_PATH/$groupId/$THUMBNAIL_NAME")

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
     * Converte erros do Firebase Storage em mensagens amigáveis.
     * @return Pair(mensagem, isRecoverable)
     */
    private fun parseStorageError(e: Exception): Pair<String, Boolean> {
        val errorMessage = e.message ?: ""
        return when {
            // Erro de permissão (403)
            errorMessage.contains("403") ||
            errorMessage.contains("permission", ignoreCase = true) ||
            errorMessage.contains("not authorized", ignoreCase = true) -> {
                "Sem permissão para fazer upload. Tente novamente em alguns minutos." to false
            }
            // Erro de autenticação
            errorMessage.contains("401") ||
            errorMessage.contains("unauthenticated", ignoreCase = true) -> {
                "Sessão expirada. Faça login novamente." to false
            }
            // Rate limiting
            errorMessage.contains("Too many", ignoreCase = true) ||
            errorMessage.contains("rate", ignoreCase = true) -> {
                "Muitas tentativas. Aguarde alguns minutos e tente novamente." to true
            }
            // Erro de rede
            errorMessage.contains("network", ignoreCase = true) ||
            errorMessage.contains("timeout", ignoreCase = true) ||
            errorMessage.contains("connection", ignoreCase = true) -> {
                "Erro de conexão. Verifique sua internet e tente novamente." to true
            }
            // Cota excedida
            errorMessage.contains("quota", ignoreCase = true) -> {
                "Limite de armazenamento atingido." to false
            }
            // Erro genérico
            else -> {
                "Erro ao fazer upload da foto. Tente novamente." to true
            }
        }
    }

    /**
     * Obtém a URL da foto do grupo.
     */
    suspend fun getGroupPhotoUrl(groupId: String): String? {
        return try {
            val storageRef = storage.reference.child("$GROUPS_PATH/$groupId/$LOGO_NAME")
            storageRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            AppLogger.d(TAG) { "No photo found for group: $groupId" }
            null
        }
    }

    /**
     * Obtém a URL do thumbnail do grupo.
     */
    suspend fun getThumbnailUrl(groupId: String): String? {
        return try {
            val storageRef = storage.reference.child("$GROUPS_PATH/$groupId/$THUMBNAIL_NAME")
            storageRef.downloadUrl.await().toString()
        } catch (e: Exception) {
            // Fallback para foto principal se thumbnail não existir
            getGroupPhotoUrl(groupId)
        }
    }

    /**
     * Deleta a foto do grupo.
     */
    suspend fun deleteGroupPhoto(groupId: String): Boolean {
        return try {
            val photoRef = storage.reference.child("$GROUPS_PATH/$groupId/$LOGO_NAME")
            val thumbRef = storage.reference.child("$GROUPS_PATH/$groupId/$THUMBNAIL_NAME")

            // Deletar ambos (ignorar erro se não existir)
            deletePhotoRef(photoRef, "logo")
            deletePhotoRef(thumbRef, "thumb")

            AppLogger.d(TAG) { "Group photo deleted for group: $groupId" }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting group photo", e)
            false
        }
    }

    private suspend fun deletePhotoRef(ref: StorageReference, label: String) {
        try {
            ref.delete().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: StorageException) {
            if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) {
                AppLogger.w(TAG) { "Failed to delete group $label photo: ${e.message}" }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG) { "Failed to delete group $label photo: ${e.message}" }
        }
    }
}
