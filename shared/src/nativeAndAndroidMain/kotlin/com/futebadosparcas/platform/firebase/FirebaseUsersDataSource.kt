package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.auth.UserProfileNotReadyException
import com.futebadosparcas.domain.firestore.FirestoreWritePayloads
import com.futebadosparcas.domain.model.*
import com.futebadosparcas.domain.util.CpfValidator
import com.futebadosparcas.domain.util.suspendRunCatching
import com.futebadosparcas.platform.UuidGenerator
import com.futebadosparcas.platform.logging.PlatformLogger
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.auth.FirebaseUser
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.Direction
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.firestore
import dev.gitlive.firebase.functions.FirebaseFunctionsException
import dev.gitlive.firebase.functions.functions
import dev.gitlive.firebase.storage.FirebaseStorage
import dev.gitlive.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.Clock
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Duration.Companion.seconds

internal class FirebaseUsersDataSource(
    private val firestore: FirebaseFirestore = Firebase.firestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val storage: FirebaseStorage = Firebase.storage
) {
    companion object {
        private const val TAG = "FirebaseUsersDS"
        private const val CPF_VERIFY_TIMEOUT_SECONDS = 30L
        private const val ACCOUNT_MERGE_REQUEST_TIMEOUT_SECONDS = 30L
        private const val ACCOUNT_MERGE_COMPLETE_TIMEOUT_SECONDS = 120L
        private val exportJson = Json { prettyPrint = true }

        /**
         * Intervalos de espera pelo documento users/{uid} que a onUserCreate cria
         * no primeiro login. Em prod (nov/2026) a função levou 6-7 s; ~14 s no total
         * fica abaixo do limite de 20 s do login.
         */
        internal val PROFILE_WAIT_DELAYS_MS = listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L, 3_500L)

        internal fun exportPayloadFromCallableData(data: Any?): ExportMyDataPayload {
            val complete = when (data) {
                is JsonObject -> (data["complete"] as? JsonPrimitive)?.content != "false"
                is Map<*, *> -> data["complete"] != false
                else -> true
            }
            val json = exportJson.encodeToString(JsonElement.serializer(), toExportJsonElement(data))
            return ExportMyDataPayload(json = json, complete = complete)
        }

        private fun toExportJsonElement(value: Any?): JsonElement = when (value) {
            null -> JsonNull
            is JsonElement -> value
            is String -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is Map<*, *> -> JsonObject(
                value.entries.associate { (key, item) -> key.toString() to toExportJsonElement(item) }
            )
            is Iterable<*> -> JsonArray(value.map { toExportJsonElement(it) })
            is Array<*> -> JsonArray(value.map { toExportJsonElement(it) })
            else -> JsonPrimitive(value.toString())
        }
    }

    @Serializable
    private data class VerifyCpfResponseDto(
        val success: Boolean = false,
        val cpfMasked: String? = null
    )

    @Serializable
    private data class RequestAccountMergeResponseDto(
        val success: Boolean = true,
        val requestId: String = "",
        @SerialName("request_id") val requestIdSnake: String? = null,
        val status: String = "pending_cpf",
        val cpfRelation: String? = null,
        @SerialName("cpf_relation") val cpfRelationSnake: String? = null
    )

    @Serializable
    private data class CompleteAccountMergeResponseDto(
        val success: Boolean? = null,
        val merged: Boolean? = null,
        val status: String? = null,
        val targetUid: String? = null,
        @SerialName("target_uid") val targetUidSnake: String? = null,
        val alreadyCompleted: Boolean = false,
        val providersToRelink: List<String> = emptyList(),
        @SerialName("providers_to_relink") val providersToRelinkSnake: List<String> = emptyList(),
        val tokenRefreshRequired: Boolean = true
    )

    // ========== MODERATION (BLOCK & REPORT — #4423) ==========

    suspend fun blockUserOnServer(
        userId: String,
        targetUserId: String,
        userName: String,
        reason: String
    ): Result<Unit> = suspendRunCatching {
        require(userId.isNotBlank() && targetUserId.isNotBlank() && userId != targetUserId) {
            "IDs inválidos para bloqueio"
        }
        // Caminho canônico autorizado em firestore.rules: users/{userId}/blocked/{targetUserId}
        firestore.collection(COLLECTION_USERS)
            .document(userId)
            .collection("blocked")
            .document(targetUserId)
            .set(
                mapOf(
                    "target_user_id" to targetUserId,
                    "created_at" to FieldValue.serverTimestamp
                )
            )
        // Caminho espelho opcional users/{userId}/blocked_users/{targetUserId} (best-effort)
        suspendRunCatching {
            firestore.collection(COLLECTION_USERS)
                .document(userId)
                .collection("blocked_users")
                .document(targetUserId)
                .set(
                    mapOf(
                        "target_user_id" to targetUserId,
                        "user_name" to userName,
                        "reason" to reason,
                        "created_at" to FieldValue.serverTimestamp
                    )
                )
        }.onFailure { e ->
            PlatformLogger.w(TAG, "blockUserOnServer: falha no espelho blocked_users (ignorada): ${e.message}")
        }
    }

    suspend fun unblockUserOnServer(userId: String, targetUserId: String): Result<Unit> = suspendRunCatching {
        require(userId.isNotBlank() && targetUserId.isNotBlank()) {
            "IDs inválidos para desbloqueio"
        }
        firestore.collection(COLLECTION_USERS)
            .document(userId)
            .collection("blocked")
            .document(targetUserId)
            .delete()
        suspendRunCatching {
            firestore.collection(COLLECTION_USERS)
                .document(userId)
                .collection("blocked_users")
                .document(targetUserId)
                .delete()
        }.onFailure { e ->
            PlatformLogger.w(TAG, "unblockUserOnServer: falha no espelho blocked_users (ignorada): ${e.message}")
        }
    }

    suspend fun submitPlayerReport(
        reporterId: String,
        targetUserId: String,
        targetUserName: String,
        reason: String,
        gameId: String?,
        groupId: String?
    ): Result<Unit> = suspendRunCatching {
        val normalizedReason = when (reason.trim().lowercase()) {
            "inappropriate_content", "abusive_language", "spam", "harassment", "fake_profile", "other" -> reason.trim().lowercase()
            else -> "harassment"
        }
        // 1. Gravação em abuse_reports (coleção de denúncias; só o autor cria, ninguém lê pelo cliente)
        val reportWrites = mutableListOf<Result<Unit>>()
        reportWrites += submitContentReport(
            targetType = "player",
            targetId = targetUserId,
            targetName = targetUserName,
            reason = normalizedReason,
            gameId = gameId,
            groupId = groupId
        )
        // 2. Fallback via callable submitContentReport quando vinculado a jogo/grupo
        if (reportWrites.none { it.isSuccess } && !gameId.isNullOrBlank()) {
            reportWrites += suspendRunCatching {
                Firebase.functions(FUNCTIONS_REGION)
                    .httpsCallable("submitContentReport")
                    .invoke(
                        mapOf(
                            "targetType" to "game_comment",
                            "gameId" to gameId,
                            "targetId" to targetUserId,
                            "reason" to normalizedReason
                        )
                    )
                Unit
            }
        }
        // A denúncia só conta como enviada se a gravação (ou o fallback) deu certo:
        // o bloqueio abaixo não substitui o registro para a moderação.
        val reportSent = reportWrites.any { it.isSuccess }
        // 3. Garante bloqueio preventivo no servidor (Guideline 1.2 App Store:
        // denunciar jogador também pode isolar o contato imediatamente)
        if (reporterId.isNotBlank() && targetUserId.isNotBlank() && reporterId != targetUserId) {
            blockUserOnServer(
                userId = reporterId,
                targetUserId = targetUserId,
                userName = targetUserName,
                reason = reason
            )
        }
        if (!reportSent) {
            throw (reportWrites.firstOrNull()?.exceptionOrNull() ?: Exception("Falha ao registrar denúncia"))
        }
    }


    /**
     * Grava uma denúncia de jogador ou de grupo em `abuse_reports` (diretriz 1.2 da App Store).
     * As regras do Firestore só deixam o autor criar (reporter_id == uid, doc id
     * `{uid}_{tipo}_{alvo}`, uma vez só) e ninguém ler ou alterar pelo cliente; a moderação lê
     * pelo servidor.
     */
    suspend fun submitContentReport(
        targetType: String,
        targetId: String,
        targetName: String,
        reason: String,
        gameId: String? = null,
        groupId: String? = null,
        details: String? = null
    ): Result<Unit> = suspendRunCatching {
        // O autor é sempre o usuário logado: nunca vem de parâmetro.
        val reporterId = auth.currentUser?.uid
            ?: error("Usuário não autenticado")
        require(targetId.isNotBlank() && !targetId.contains('/') && targetId != reporterId) {
            "Alvo inválido para denúncia"
        }
        val payload = mutableMapOf<String, Any>(
            "reporter_id" to reporterId,
            "target_type" to targetType,
            "target_id" to targetId,
            "target_name" to targetName.trim().take(120),
            "reason" to reason,
            "status" to "OPEN",
            "created_at" to FieldValue.serverTimestamp
        )
        if (!gameId.isNullOrBlank()) payload["game_id"] = gameId
        if (!groupId.isNullOrBlank()) payload["group_id"] = groupId
        // Texto livre opcional, no máximo 500 caracteres (limite das regras do Firestore).
        details?.trim()?.takeIf { it.isNotEmpty() }?.let { payload["details"] = it.take(500) }
        // ID determinístico + "só criar" nas regras: cada pessoa denuncia o mesmo alvo uma vez.
        firestore.collection("abuse_reports")
            .document("${reporterId}_${targetType}_$targetId")
            .set(payload)
    }

    // ========== ACTIVITIES ==========

    /**
     * Busca atividades recentes do feed público.
     */
    suspend fun getRecentActivities(limit: Int): Result<List<Activity>> = suspendRunCatching {
        val snapshot = firestore.collection("activities")
            .where { "visibility" equalTo "PUBLIC" }
            .orderBy("created_at", Direction.DESCENDING)
            .limit(limit)
            .get()

        snapshot.documents.mapNotNull { it.toActivityOrNull() }
    }

    /**
     * Flow de atividades recentes em tempo real.
     */
    fun getRecentActivitiesFlow(limit: Int): Flow<Result<List<Activity>>> {
        return firestore.collection("activities")
            .where { "visibility" equalTo "PUBLIC" }
            .orderBy("created_at", Direction.DESCENDING)
            .limit(limit)
            .snapshots()
            .map { snapshot -> Result.success(snapshot.documents.mapNotNull { it.toActivityOrNull() }) }
            .catch { e -> emit(Result.failure(e)) }
    }

    /**
     * Cria uma nova atividade.
     */
    suspend fun createActivity(activity: Activity): Result<Unit> = suspendRunCatching {
        firestore.collection("activities").add(activityToMap(activity))
    }

    /**
     * Busca atividades de um usuário específico.
     */
    suspend fun getUserActivities(userId: String, limit: Int): Result<List<Activity>> = suspendRunCatching {
        val snapshot = firestore.collection("activities")
            .where { "user_id" equalTo userId }
            .orderBy("created_at", Direction.DESCENDING)
            .limit(limit)
            .get()

        snapshot.documents.mapNotNull { it.toActivityOrNull() }
    }

    // ========== STATISTICS ==========

    suspend fun getUserStatistics(userId: String): Result<Statistics> = suspendRunCatching {
        val doc = firestore.collection(COLLECTION_STATISTICS)
            .document(userId)
            .get()

        doc.toStatisticsOrNull() ?: Statistics(userId = userId)
    }

    fun getUserStatisticsFlow(userId: String): Flow<Result<Statistics>> {
        return firestore.collection(COLLECTION_STATISTICS)
            .document(userId)
            .snapshots()
            .map { snapshot ->
                val stats = snapshot.toStatisticsOrNull() ?: Statistics(userId = userId)
                Result.success(stats)
            }
            .catch { e -> emit(Result.failure(e)) }
    }

    suspend fun updateUserStatistics(userId: String, updates: Map<String, Any>): Result<Unit> = suspendRunCatching {
        try {
            firestore.collection(COLLECTION_STATISTICS)
                .document(userId)
                .updateLoose(updates)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Se o documento não existir, criar com as atualizações
            firestore.collection(COLLECTION_STATISTICS)
                .document(userId)
                .set(updates, merge = true)
        }
    }

    // ========== USERS ==========

    suspend fun getUserById(userId: String): Result<User> = suspendRunCatching {
        val doc = firestore.collection(COLLECTION_USERS)
            .document(userId)
            .get()

        doc.toUserOrNull()
            ?: throw Exception("Usuário não encontrado")
    }

    suspend fun getUsersByIds(userIds: List<String>): Result<List<User>> = suspendRunCatching {
        val requestedIds = userIds.filter { it.isNotBlank() }.distinct()
        if (requestedIds.isEmpty()) return@suspendRunCatching emptyList()

        // O próprio perfil vem do documento (a regra libera GET do dono), com todos os
        // campos; os outros vêm da projeção pública da callable (#3691), porque LIST em
        // `users` é só de admin.
        val selfId = auth.currentUser?.uid
        val othersIds = requestedIds.filter { it != selfId }

        val (self, others) = coroutineScope {
            val selfDeferred = if (selfId != null && selfId in requestedIds) {
                async { getUserById(selfId).getOrNull() }
            } else {
                null
            }
            val othersDeferred = othersIds.chunked(PublicPlayerProjection.MAX_IDS_PER_CALL).map { chunk ->
                async {
                    val response = Firebase.functions(FUNCTIONS_REGION)
                        .httpsCallable(PublicPlayerProjection.CALLABLE_NAME)
                        .invoke(PublicPlayerProjection.request(chunk))
                        // O decodificador do GitLive não é de JSON: `data<JsonElement>()` lança
                        // exceção, por isso a resposta é lida numa classe @Serializable.
                        .data(PublicPlayerProjection.LeaguePlayersResponse.serializer())
                    PublicPlayerProjection.usersFromResponse(response)
                }
            }
            selfDeferred?.await() to othersDeferred.awaitAll().flatten()
        }

        val byId = (others + listOfNotNull(self)).associateBy { it.id }
        requestedIds.mapNotNull { byId[it] }
    }.onFailure { e ->
        // Quem chama costuma trocar a falha por lista vazia; sem este log o erro some.
        PlatformLogger.e(TAG, "getUsersByIds falhou: ${e::class.simpleName}", e)
    }

    suspend fun getCurrentUser(): Result<User> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(Exception("Usuário não autenticado"))

        PlatformLogger.d(TAG, "getCurrentUser: buscando perfil do usuário atual")

        // SECFIX #433 STAGE 2: merge PII de users_private quando próprio user.
        // Stage 1 (PR #482) já popula users_private via triggers + backfill.
        // Backward compat: se users_private vazio/inacessível, fallback pra
        // PII em users (Stage 3 vai remover de users e isolar em users_private).
        val (publicResult, privateResult) = coroutineScope {
            val publicDeferred = async { getUserById(uid) }
            val privateDeferred = async {
                suspendRunCatching {
                    firestore.collection("users_private")
                        .document(uid)
                        .get()
                }
            }
            publicDeferred.await() to privateDeferred.await()
        }
        val publicUser = publicResult.getOrNull() ?: return publicResult

        return privateResult.fold(
            onSuccess = { privateDoc ->
                val mergedUser = if (privateDoc.exists) {
                    publicUser.copy(
                        email = privateDoc.tryGet<String>("email") ?: publicUser.email,
                        fcmToken = privateDoc.tryGet<String>("fcm_token")
                            ?: publicUser.fcmToken,
                        birthDate = privateDoc.safeLong("birth_date")
                            ?: publicUser.birthDate,
                        heightCm = privateDoc.safeInt("height_cm")
                            ?: publicUser.heightCm,
                        weightKg = privateDoc.safeInt("weight_kg")
                            ?: publicUser.weightKg,
                        gender = privateDoc.tryGet<String>("gender")
                            ?: publicUser.gender,
                    )
                } else {
                    publicUser
                }

                PlatformLogger.d(
                    TAG,
                    "getCurrentUser: carregado Level=${mergedUser.level}, " +
                        "source=${if (privateDoc.exists) "users_private" else "users (fallback)"}"
                )
                Result.success(mergedUser)
            },
            onFailure = {
                // Falha lendo users_private → fallback pra user de users (sem merge)
                PlatformLogger.w(TAG, "getCurrentUser: falha ao ler users_private; usando fallback")
                Result.success(publicUser)
            }
        )
    }

    fun getCurrentUserId(): String? {
        return auth.currentUser?.uid
    }

    suspend fun updateUser(userId: String, updates: Map<String, Any>): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_USERS)
            .document(userId)
            .updateLoose(updates)
    }

    /**
     * FIX #578 STAGE 2: chama callable Cloud Function `updateUserPii` (us-central1)
     * pra escrever PII em users_private/{auth.uid}. Owner-only — Cloud Function
     * deduz target user via auth context (não aceita userId no payload).
     *
     * Valida server-side: subset de PII fields (email, fcm_token, birth_date,
     * height_cm, weight_kg, gender) com type checks.
     */
    suspend fun updateUserPiiViaCallable(updates: Map<String, Any>): Result<Unit> = suspendRunCatching {
        val functions = Firebase.functions(FUNCTIONS_REGION)
        functions.httpsCallable("updateUserPii")
            .invoke(updates)
    }

    suspend fun deleteAccount(): Result<Unit> {
        return try {
            Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("deleteAccount")
                .invoke()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            val callable = e.toCallableException()
            if (callable.code == CallableException.UNKNOWN) {
                PlatformLogger.e(
                    TAG,
                    "deleteAccount callable retornou UNKNOWN: message=${e.message}, " +
                        "details=${callable.details}, cause=${e.cause?.let { "${it::class.simpleName}: ${it.message}" }}",
                    e
                )
            }
            Result.failure(callable)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportMyData(): Result<ExportMyDataPayload> {
        return try {
            val response = Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("exportMyData", timeout = EXPORT_MY_DATA_TIMEOUT_SECONDS.seconds)
                .invoke()
                .data<JsonElement>()
            Result.success(exportPayloadFromCallableData(response))
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Renova o ID token com retry/backoff (600ms / 1200ms) antes de callables
     * sensíveis de verificação/merge, evitando rejeição por token stale pós-OTP.
     */
    private suspend fun refreshIdTokenWithRetry(user: FirebaseUser) {
        repeat(3) { attempt ->
            try {
                user.getIdToken(true)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt == 2) throw e
                delay((attempt + 1) * 600L)
            }
        }
    }

    /**
     * Recomputa custom claim `profileComplete` e aquece o ID token local em modo best-effort.
     */
    private suspend fun recomputeClaimsAndWarmTokenBestEffort(user: FirebaseUser) {
        try {
            Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable("recomputeMyProfileClaim")
                .invoke(emptyMap<String, String>())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PlatformLogger.w(TAG, "recomputeMyProfileClaim falhou (não-fatal): ${e.message}")
        }

        for (attempt in 0 until 3) {
            try {
                user.getIdToken(true)
                break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlatformLogger.w(TAG, "Refresh pós-callable tentativa ${attempt + 1}/3 falhou: ${e.message}")
                if (attempt < 2) delay(500L)
            }
        }
    }

    /**
     * Executa `verifyCpf` + `setUserVerified` no servidor (pré-requisito validado e token renovado).
     */
    private suspend fun executeVerifyCpfAndSetVerified(strippedCpf: String) {
        val verifyDto = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("verifyCpf", timeout = CPF_VERIFY_TIMEOUT_SECONDS.seconds)
            .invoke(mapOf("cpf" to strippedCpf))
            .data(VerifyCpfResponseDto.serializer())
        if (!verifyDto.success) {
            throw CallableException(
                code = "app/cpf-verification-failed",
                message = "Não foi possível verificar o CPF."
            )
        }

        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("setUserVerified")
            .invoke(emptyMap<String, String>())
    }

    /**
     * Verifica CPF server-side (`verifyCpf` + `setUserVerified` + `recomputeMyProfileClaim`),
     * alinhado ao contrato de Web (`CpfVerificationScreen.tsx`) e Android (`CpfVerificationViewModel.kt`).
     */
    suspend fun verifyCpfViaCallable(cpf: String): Result<Unit> {
        return try {
            if (!CpfValidator.isValid(cpf)) {
                return Result.failure(
                    CallableException(
                        code = "invalid-argument",
                        message = "CPF inválido. Confira os dígitos."
                    )
                )
            }
            val currentUser = auth.currentUser
                ?: return Result.failure(
                    CallableException(
                        code = CallableException.UNAUTHENTICATED,
                        message = "Sessão expirada. Faça login novamente."
                    )
                )

            refreshIdTokenWithRetry(currentUser)
            executeVerifyCpfAndSetVerified(CpfValidator.strip(cpf))
            recomputeClaimsAndWarmTokenBestEffort(currentUser)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Solicita unificação da conta anterior (`sourceIdToken`) na sessão canônica atual
     * via callable `requestAccountMerge`.
     */
    suspend fun requestAccountMergeViaCallable(
        sourceIdToken: String
    ): Result<AccountMergeRequestResult> {
        return try {
            val trimmedToken = sourceIdToken.trim()
            if (trimmedToken.length < 32) {
                return Result.failure(
                    CallableException(
                        code = "invalid-argument",
                        message = "Token da conta anterior inválido."
                    )
                )
            }
            val currentUser = auth.currentUser
                ?: return Result.failure(
                    CallableException(
                        code = CallableException.UNAUTHENTICATED,
                        message = "Sessão expirada. Faça login novamente."
                    )
                )

            refreshIdTokenWithRetry(currentUser)
            val dto = Firebase.functions(FUNCTIONS_REGION)
                .httpsCallable(
                    "requestAccountMerge",
                    timeout = ACCOUNT_MERGE_REQUEST_TIMEOUT_SECONDS.seconds
                )
                .invoke(mapOf("sourceIdToken" to trimmedToken))
                .data(RequestAccountMergeResponseDto.serializer())

            val resolvedRequestId = dto.requestId.ifBlank { dto.requestIdSnake.orEmpty() }.trim()
            if (resolvedRequestId.isEmpty()) {
                return Result.failure(
                    CallableException(
                        code = CallableException.UNKNOWN,
                        message = "Resposta inválida ao solicitar unificação de contas."
                    )
                )
            }
            val resolvedStatus = dto.status.trim().ifEmpty { "pending_cpf" }
            val resolvedRelation = (dto.cpfRelation ?: dto.cpfRelationSnake)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: if (resolvedStatus == "pending_cpf") "missing_both" else ""

            Result.success(
                AccountMergeRequestResult(
                    requestId = resolvedRequestId,
                    status = resolvedStatus,
                    cpfRelation = resolvedRelation
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Conclui uma unificação de contas previamente autorizada via callable `completeAccountMerge`.
     *
     * Quando [cpf] é informado e nenhuma das contas possuía CPF verificado (`pending_cpf`),
     * tenta primeiro concluir a união diretamente (evitando colisão com CPF já pertencente
     * à conta de origem) e, caso o servidor exija verificação prévia (`failed-precondition`),
     * executa `verifyCpf` + `setUserVerified` antes de concluir `completeAccountMerge`.
     */
    suspend fun completeAccountMergeViaCallable(
        requestId: String,
        cpf: String? = null
    ): Result<AccountMergeCompleteResult> {
        return try {
            val trimmedRequestId = requestId.trim()
            if (trimmedRequestId.isEmpty()) {
                return Result.failure(
                    CallableException(
                        code = "invalid-argument",
                        message = "Pedido de unificação inválido."
                    )
                )
            }
            val strippedCpf = cpf?.trim()?.takeIf { it.isNotEmpty() }?.let { rawCpf ->
                if (!CpfValidator.isValid(rawCpf)) {
                    return Result.failure(
                        CallableException(
                            code = "invalid-argument",
                            message = "CPF inválido. Confira os dígitos."
                        )
                    )
                }
                CpfValidator.strip(rawCpf)
            }
            val currentUser = auth.currentUser
                ?: return Result.failure(
                    CallableException(
                        code = CallableException.UNAUTHENTICATED,
                        message = "Sessão expirada. Faça login novamente."
                    )
                )

            refreshIdTokenWithRetry(currentUser)

            val payload = buildMap<String, Any> {
                put("requestId", trimmedRequestId)
                strippedCpf?.let { put("cpf", it) }
            }

            val dto = try {
                Firebase.functions(FUNCTIONS_REGION)
                    .httpsCallable(
                        "completeAccountMerge",
                        timeout = ACCOUNT_MERGE_COMPLETE_TIMEOUT_SECONDS.seconds
                    )
                    .invoke(payload)
                    .data(CompleteAccountMergeResponseDto.serializer())
            } catch (e: FirebaseFunctionsException) {
                val callableError = e.toCallableException()
                if (strippedCpf != null && callableError.code == CallableException.FAILED_PRECONDITION) {
                    executeVerifyCpfAndSetVerified(strippedCpf)
                    Firebase.functions(FUNCTIONS_REGION)
                        .httpsCallable(
                            "completeAccountMerge",
                            timeout = ACCOUNT_MERGE_COMPLETE_TIMEOUT_SECONDS.seconds
                        )
                        .invoke(payload)
                        .data(CompleteAccountMergeResponseDto.serializer())
                } else {
                    throw e
                }
            }

            recomputeClaimsAndWarmTokenBestEffort(currentUser)

            val isMerged = dto.merged ?: (dto.success == true || dto.status == "completed")
            val resolvedTargetUid = (dto.targetUid ?: dto.targetUidSnake)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: currentUser.uid
            val resolvedProviders = dto.providersToRelink.ifEmpty { dto.providersToRelinkSnake }

            Result.success(
                AccountMergeCompleteResult(
                    merged = isMerged,
                    targetUid = resolvedTargetUid,
                    providersToRelink = resolvedProviders
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            Result.failure(e.toCallableException())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun registerPushToken(registration: PushTokenRegistration): Result<Unit> = suspendRunCatching {
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("registerPushToken")
            .invoke(registration.toPayload())
    }

    suspend fun unregisterPushToken(deviceId: String, sequence: Long, token: String? = null): Result<Unit> = suspendRunCatching {
        require(sequence > 0) { "Sequência da instalação inválida" }
        val payload = mutableMapOf<String, Any>(
            "deviceId" to deviceId.trim(),
            "sequence" to sequence
        )
        token?.trim()?.takeIf { it.isNotEmpty() }?.let { payload["token"] = it }
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("unregisterPushToken")
            .invoke(payload)
    }

    suspend fun submitMvpVoteViaCallable(vote: MVPVote): Result<Unit> = suspendRunCatching {
        if (vote.category == VoteCategory.CUSTOM) {
            throw Exception("Categoria de voto não suportada pelo servidor")
        }

        val functions = Firebase.functions(FUNCTIONS_REGION)
        functions.httpsCallable("submitMvpVote")
            .invoke(
                mapOf(
                    "gameId" to vote.gameId,
                    "votedPlayerId" to vote.votedPlayerId,
                    "category" to vote.category.name
                )
            )
    }

    suspend fun concludeMvpVotingViaCallable(gameId: String): Result<Unit> = suspendRunCatching {
        val functions = Firebase.functions(FUNCTIONS_REGION)
        functions.httpsCallable("concludeMvpVoting")
            .invoke(mapOf("gameId" to gameId))
    }

    suspend fun startGameLifecycleViaCallable(gameId: String): Result<Unit> = suspendRunCatching {
        val functions = Firebase.functions(FUNCTIONS_REGION)
        functions.httpsCallable("startGameLifecycle")
            .invoke(mapOf("gameId" to gameId))
    }

    suspend fun finishGameLifecycleViaCallable(gameId: String): Result<Unit> = suspendRunCatching {
        val functions = Firebase.functions(FUNCTIONS_REGION)
        functions.httpsCallable("finishGameLifecycle")
            .invoke(mapOf("gameId" to gameId))
    }

    suspend fun searchUsers(query: String, limit: Int): Result<List<User>> = suspendRunCatching {
        PlatformLogger.d(TAG, "searchUsers: limit=$limit")
        val collection = firestore.collection(COLLECTION_USERS)

        val snapshot = if (query.isBlank()) {
            collection
                .limit(limit)
                .get()
        } else {
            collection
                .orderBy("name")
                .startAt(query)
                .endAt(query + "\uf8ff")
                .limit(limit)
                .get()
        }

        PlatformLogger.d(TAG, "searchUsers: encontrados ${snapshot.documents.size} documentos")

        val users = snapshot.documents.mapNotNull {
            val user = it.toUserOrNull()
            if (user == null) {
                PlatformLogger.w(TAG, "searchUsers: falha ao mapear documento para User")
            }
            user
        }

        PlatformLogger.d(TAG, "searchUsers: mapeados ${users.size} usuários")
        users
    }.onFailure { e ->
        PlatformLogger.e(TAG, "searchUsers falhou", e)
    }

    suspend fun getAllUsers(): Result<List<User>> = suspendRunCatching {
        // OTIMIZAÇÃO: Limitado a 100 usuários para evitar carregar toda a coleção
        val snapshot = firestore.collection(COLLECTION_USERS)
            .orderBy("name")
            .limit(100)
            .get()

        snapshot.documents.mapNotNull { it.toUserOrNull() }
    }.onFailure { e ->
        PlatformLogger.e(TAG, "getAllUsers falhou", e)
    }

    suspend fun updateUserRole(userId: String, newRole: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_USERS)
            .document(userId)
            .update(mapOf("role" to newRole))
    }.onFailure { e ->
        PlatformLogger.e(TAG, "updateUserRole falhou", e)
    }

    suspend fun updateAutoRatings(
        userId: String,
        autoStrikerRating: Double,
        autoMidRating: Double,
        autoDefenderRating: Double,
        autoGkRating: Double,
        autoRatingSamples: Int
    ): Result<Unit> = suspendRunCatching {
        val updates = mapOf(
            "auto_striker_rating" to autoStrikerRating,
            "auto_mid_rating" to autoMidRating,
            "auto_defender_rating" to autoDefenderRating,
            "auto_gk_rating" to autoGkRating,
            "auto_rating_samples" to autoRatingSamples,
            "auto_rating_updated_at" to FieldValue.serverTimestamp
        )
        firestore.collection(COLLECTION_USERS)
            .document(userId)
            .updateLoose(updates)
    }.onFailure { e ->
        PlatformLogger.e(TAG, "updateAutoRatings falhou", e)
    }

    // ========== PROFILE VISIBILITY ==========

    suspend fun updateProfileVisibility(userId: String, isSearchable: Boolean): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_USERS)
            .document(userId)
            .update(mapOf("is_searchable" to isSearchable))
    }.onFailure { e ->
        PlatformLogger.e(TAG, "updateProfileVisibility falhou", e)
    }

    // ========== FIELD OWNERS ==========

    suspend fun getFieldOwners(): Result<List<User>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_USERS)
            .where { "role" equalTo "FIELD_OWNER" }
            .orderBy("name")
            .get()
        snapshot.documents.mapNotNull { it.toUserOrNull() }
    }.onFailure { e ->
        PlatformLogger.e(TAG, "getFieldOwners falhou", e)
    }

    // ========== FCM TOKEN ==========

    suspend fun updateFcmToken(token: String): Result<Unit> = updateUserPiiViaCallable(
        mapOf("fcm_token" to token)
    ).onFailure { e ->
        PlatformLogger.e(TAG, "updateFcmToken falhou", e)
    }

    // ========== FAVORITE TEAMS ==========

    suspend fun getAllFavoriteTeams(): Result<List<FavoriteTeam>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_FAVORITE_TEAMS)
            .orderBy("name")
            .get()

        snapshot.documents.mapNotNull { it.toFavoriteTeamOrNull() }
    }.onFailure { e ->
        PlatformLogger.e(TAG, "getAllFavoriteTeams falhou", e)
    }

    suspend fun getFavoriteTeamById(teamId: String): Result<FavoriteTeam> = suspendRunCatching {
        val doc = firestore.collection(COLLECTION_FAVORITE_TEAMS)
            .document(teamId)
            .get()

        doc.toFavoriteTeamOrNull()
            ?: throw Exception("Time nao encontrado: $teamId")
    }.onFailure { e ->
        PlatformLogger.e(TAG, "getFavoriteTeamById falhou", e)
    }

    // ========== AUTH ==========

    fun getAuthStateFlow(): Flow<String?> {
        return auth.authStateChanged
            .map { user -> user?.uid }
            .distinctUntilChanged()
            .catch { emit(null) }
    }

    fun isLoggedIn(): Boolean {
        return auth.currentUser != null
    }

    fun getCurrentAuthUserId(): String? {
        return auth.currentUser?.uid
    }

    suspend fun getCurrentAuthUser(): Result<User> = suspendRunCatching {
        PlatformLogger.d(TAG, "getCurrentAuthUser: início")
        // Lógica de retry para confiabilidade do Google Sign-In
        var uid: String? = null
        var retries = 0
        val maxRetries = 10
        val baseDelay = 300L

        PlatformLogger.d(TAG, "getCurrentAuthUser: iniciando loop de retry (máx $maxRetries tentativas)")
        while (uid == null && retries < maxRetries) {
            uid = auth.currentUser?.uid
            PlatformLogger.d(TAG, "getCurrentAuthUser: retry $retries (uidPresent=${uid != null})")
            if (uid == null) {
                val delay = baseDelay * (retries + 1)
                PlatformLogger.d(TAG, "getCurrentAuthUser: aguardando ${delay}ms antes do próximo retry")
                kotlinx.coroutines.delay(delay)
                retries++
            }
        }

        if (uid == null) {
            PlatformLogger.w(TAG, "getCurrentAuthUser: sem UID após $retries retries")
            throw Exception("Usuario nao autenticado")
        }

        PlatformLogger.d(TAG, "getCurrentAuthUser: sessão autenticada obtida")
        kotlinx.coroutines.delay(100)

        // O documento users/{uid} é criado SÓ pela Cloud Function onUserCreate
        // (as regras negam o create vindo do cliente sem role/convite). No
        // primeiro login ele ainda não existe: espera com intervalo crescente.
        var doc = firestore.collection(COLLECTION_USERS).document(uid).get()
        for (waitMs in PROFILE_WAIT_DELAYS_MS) {
            if (doc.exists) break
            PlatformLogger.d(TAG, "getCurrentAuthUser: documento ainda não existe, aguardando ${waitMs}ms")
            kotlinx.coroutines.delay(waitMs)
            doc = firestore.collection(COLLECTION_USERS).document(uid).get()
        }

        if (!doc.exists) {
            PlatformLogger.w(TAG, "getCurrentAuthUser: documento do usuário não foi criado a tempo")
            throw UserProfileNotReadyException()
        }

        var user = doc.toUserOrNull()
            ?: throw Exception("Erro ao converter usuario")

        val authUser = auth.currentUser
        // Sincronização defensiva do nome no 1º login (ex.: Apple/Email quando
        // onUserCreate executou antes de updateProfile concluir no cliente).
        val authDisplayName = authUser?.displayName?.trim()
        if (user.name.isBlank() && !authDisplayName.isNullOrBlank()) {
            suspendRunCatching {
                firestore.collection(COLLECTION_USERS)
                    .document(uid)
                    .update(mapOf("name" to authDisplayName))
                user = user.copy(name = authDisplayName)
            }.onFailure {
                PlatformLogger.w(TAG, "getCurrentAuthUser: falha ao sincronizar nome do Auth (ignorada)")
            }
        }

        // Foto do Google só preenche perfil sem foto (não sobrescreve a foto
        // escolhida pelo usuário). Melhor esforço: nunca derruba o login.
        val googlePhotoUrl = authUser?.photoURL
        if (!googlePhotoUrl.isNullOrBlank() && user.photoUrl.isNullOrBlank()) {
            suspendRunCatching {
                firestore.collection(COLLECTION_USERS)
                    .document(uid)
                    .update(mapOf("photo_url" to googlePhotoUrl))
                user = user.copy(photoUrl = googlePhotoUrl)
            }.onFailure {
                PlatformLogger.w(TAG, "getCurrentAuthUser: falha ao salvar foto do Google (ignorada)")
            }
        }

        PlatformLogger.d(TAG, "getCurrentAuthUser: sucesso")
        user
    }.onFailure { e ->
        PlatformLogger.e(TAG, "getCurrentAuthUser: falha", e)
    }

    /**
     * Atualiza simultaneamente o `displayName` no Firebase Auth e o campo `name`
     * em `users/{uid}` (com tolerância à criação assíncrona via `onUserCreate`).
     */
    suspend fun updateAuthAndProfileName(name: String): Result<Unit> = suspendRunCatching {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Informe seu nome" }
        val currentUser = auth.currentUser
            ?: throw Exception("Usuário não autenticado")
        val uid = currentUser.uid

        currentUser.updateProfile(
            displayName = trimmedName,
            photoUrl = currentUser.photoURL
        )

        val userDocRef = firestore.collection(COLLECTION_USERS).document(uid)
        var userDoc = userDocRef.get()
        if (!userDoc.exists) {
            for (waitMs in listOf(300L, 700L)) {
                delay(waitMs)
                userDoc = userDocRef.get()
                if (userDoc.exists) break
            }
        }
        if (userDoc.exists) {
            userDocRef.update(mapOf("name" to trimmedName))
        }
    }.onFailure { e ->
        PlatformLogger.e(TAG, "updateAuthAndProfileName falhou", e)
    }

    suspend fun signInWithEmailPassword(email: String, password: String): Result<String> = suspendRunCatching {
        val result = auth.signInWithEmailAndPassword(email.trim(), password)
        result.user?.uid
            ?: throw Exception("Falha ao autenticar: usuário nulo")
    }

    suspend fun signUpWithEmailPassword(email: String, password: String): Result<String> = suspendRunCatching {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password)
        result.user?.uid
            ?: throw Exception("Falha ao criar conta: usuário nulo")
    }

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> = suspendRunCatching {
        val trimmed = email.trim()
        require(trimmed.isNotBlank()) { "Informe um e-mail válido" }
        auth.sendPasswordResetEmail(trimmed)
    }

    suspend fun logout() {
        // No iOS, o AppDelegate persiste os identificadores nas mesmas chaves
        // nativas. Assim o fluxo KMP real remove esta instalação enquanto a
        // sessão ainda está autenticada. Falha de rede não bloqueia logout.
        try {
            PushTokenLifecycleStore.nextForUnregister()?.let { stored ->
                withTimeoutOrNull(2_000) {
                    unregisterPushToken(stored.deviceId, stored.sequence)
                        .onSuccess { PushTokenLifecycleStore.clearToken() }
                }
            }
        } finally {
            auth.signOut()
        }
    }


    // ========== NOTIFICATIONS ==========

    suspend fun getMyNotifications(limit: Int): Result<List<AppNotification>> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        firestore.collection("notifications").where { "user_id" equalTo userId }
            .orderBy("created_at", Direction.DESCENDING).limit(limit).get().documents.mapNotNull { it.toAppNotificationOrNull() }
    }.onFailure { e ->
        PlatformLogger.e(TAG, "Erro ao buscar notificações", e)
    }

    fun getMyNotificationsFlow(limit: Int): Flow<List<AppNotification>> = flow {
        val userId = auth.currentUser?.uid ?: run { emit(emptyList()); return@flow }
        firestore.collection("notifications").where { "user_id" equalTo userId }
            .orderBy("created_at", Direction.DESCENDING).limit(limit).snapshots()
            .collect { emit(it.documents.mapNotNull { d -> d.toAppNotificationOrNull() }) }
    }.catch { e ->
        PlatformLogger.e(TAG, "Erro ao observar notificações", e)
        emit(emptyList())
    }

    suspend fun getUnreadNotifications(): Result<List<AppNotification>> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        firestore.collection("notifications").where { "user_id" equalTo userId }
            .where { "read" equalTo false }.get().documents.mapNotNull { it.toAppNotificationOrNull() }
    }.onFailure { e ->
        PlatformLogger.e(TAG, "Erro ao buscar notificações não lidas", e)
    }

    fun getUnreadCountFlow(): Flow<Int> = flow {
        val userId = auth.currentUser?.uid ?: run { emit(0); return@flow }
        firestore.collection("notifications").where { "user_id" equalTo userId }.where { "read" equalTo false }
            .snapshots().collect { emit(it.documents.size) }
    }.distinctUntilChanged().catch { emit(0) }

    suspend fun getUnreadCount(): Result<Int> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        firestore.collection("notifications").where { "user_id" equalTo userId }.where { "read" equalTo false }.get().documents.size
    }.onFailure { e ->
        PlatformLogger.e(TAG, "Erro ao contar notificações não lidas", e)
    }

    suspend fun markNotificationAsRead(notificationId: String): Result<Unit> = suspendRunCatching {
        firestore.collection("notifications").document(notificationId)
            .update(mapOf("read" to true, "read_at" to FieldValue.serverTimestamp))
    }

    suspend fun markNotificationAsUnread(notificationId: String): Result<Unit> = suspendRunCatching {
        firestore.collection("notifications").document(notificationId)
            .update(mapOf("read" to false, "read_at" to FieldValue.delete))
    }

    suspend fun markAllNotificationsAsRead(): Result<Unit> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        val snapshot = firestore.collection("notifications").where { "user_id" equalTo userId }.where { "read" equalTo false }.get()
        if (snapshot.documents.isEmpty()) return@suspendRunCatching
        firestore.commitInBatches(snapshot.documents) { doc ->
            update(doc.reference, mapOf("read" to true, "read_at" to FieldValue.serverTimestamp))
        }
    }

    suspend fun getNotificationById(notificationId: String): Result<AppNotification> = suspendRunCatching {
        val doc = firestore.collection("notifications").document(notificationId).get()
        doc.toAppNotificationOrNull() ?: throw Exception("Notificação não encontrada")
    }

    suspend fun createNotification(notification: AppNotification): Result<String> = suspendRunCatching {
        val uid = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        val docRef = if (notification.id.isNotEmpty()) firestore.collection("notifications").document(notification.id)
        else firestore.collection("notifications").document
        val payload = FirestoreWritePayloads.buildNotificationCreatePayload(
            notification = notification,
            notificationId = docRef.id,
            createdByUid = uid,
            createdAtValue = FieldValue.serverTimestamp
        )
        docRef.set(payload)
        docRef.id
    }

    suspend fun batchCreateNotifications(notifications: List<AppNotification>): Result<Unit> = suspendRunCatching {
        if (notifications.isEmpty()) return@suspendRunCatching
        val uid = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        firestore.commitInBatches(notifications) { notification ->
            val docRef = if (notification.id.isNotEmpty()) firestore.collection("notifications").document(notification.id)
            else firestore.collection("notifications").document
            val payload = FirestoreWritePayloads.buildNotificationCreatePayload(
                notification = notification,
                notificationId = docRef.id,
                createdByUid = uid,
                createdAtValue = FieldValue.serverTimestamp
            )
            set(docRef, payload)
        }
    }

    suspend fun deleteNotification(notificationId: String): Result<Unit> = suspendRunCatching {
        firestore.collection("notifications").document(notificationId).delete()
    }

    suspend fun deleteOldNotifications(): Result<Int> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        val thirtyDaysAgoMs = Clock.System.now().toEpochMilliseconds() - 30L * 24 * 60 * 60 * 1000
        val allSnapshot = firestore.collection("notifications").where { "user_id" equalTo userId }.get()
        val docsToDelete = allSnapshot.documents.filter { doc ->
            val createdAtMs = doc.safeLong("created_at")
            createdAtMs == null || createdAtMs < thirtyDaysAgoMs
        }
        if (docsToDelete.isEmpty()) return@suspendRunCatching 0
        firestore.commitInBatches(docsToDelete) { doc -> delete(doc.reference) }
        docsToDelete.size
    }

    suspend fun getNotificationsByType(type: NotificationType, limit: Int): Result<List<AppNotification>> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        firestore.collection("notifications").where { "user_id" equalTo userId }
            .where { "type" equalTo type.name }.orderBy("created_at", Direction.DESCENDING).limit(limit).get()
            .documents.mapNotNull { it.toAppNotificationOrNull() }
    }

    suspend fun getPendingActionNotifications(): Result<List<AppNotification>> = suspendRunCatching {
        val userId = auth.currentUser?.uid ?: throw Exception("Usuário não autenticado")
        val snapshot = firestore.collection("notifications").where { "user_id" equalTo userId }.where { "read" equalTo false }.get()
        val now = Clock.System.now().toEpochMilliseconds()
        snapshot.documents.mapNotNull { it.toAppNotificationOrNull() }
            .filter { it.requiresResponse() && (it.expiresAt == null || it.expiresAt > now) }
    }

    // ========== SECURITY CENTER, PASSKEYS, 2FA TOTP & PQC ==========

    private val securityJson = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class RecoveryCodesOnlyDto(val recoveryCodes: List<String> = emptyList())

    @Serializable
    private data class RegisterSessionResultDto(val sessionId: String = "")

    suspend fun signInWithCustomToken(customToken: String): Result<String> = suspendRunCatching {
        val res = auth.signInWithCustomToken(customToken)
        res.user?.uid ?: throw Exception("Custom token não retornou usuário")
    }

    suspend fun generatePasskeyRegistrationOptions(): Result<PasskeyChallengeResult> = suspendRunCatching {
        val raw = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("generatePasskeyRegistrationOptions", timeout = 30.seconds)
            .invoke(emptyMap<String, String>())
            .data<JsonObject>()
        val challengeId = (raw["challengeId"] as? JsonPrimitive)?.content.orEmpty()
        val optionsJson = raw["options"]?.toString().orEmpty()
        if (challengeId.isBlank() || optionsJson.isBlank()) {
            throw Exception("Resposta inválida ao iniciar registro de passkey")
        }
        PasskeyChallengeResult(challengeId = challengeId, optionsJson = optionsJson)
    }

    suspend fun verifyPasskeyRegistration(
        challengeId: String,
        responseJson: String,
        deviceName: String,
        platform: String
    ): Result<Boolean> = suspendRunCatching {
        val parsedResponse = securityJson.decodeFromString(JsonObject.serializer(), responseJson)
        val payload = JsonObject(
            mapOf(
                "challengeId" to JsonPrimitive(challengeId),
                "response" to parsedResponse,
                "deviceName" to JsonPrimitive(deviceName),
                "platform" to JsonPrimitive(platform)
            )
        )
        val res = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("verifyPasskeyRegistration", timeout = 30.seconds)
            .invoke(payload)
            .data<JsonObject>()
        (res["verified"] as? JsonPrimitive)?.content == "true"
    }

    suspend fun generatePasskeyAuthOptions(email: String?): Result<PasskeyChallengeResult> = suspendRunCatching {
        val payload = if (!email.isNullOrBlank()) mapOf("email" to email.trim()) else emptyMap()
        val raw = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("generatePasskeyAuthOptions", timeout = 30.seconds)
            .invoke(payload)
            .data<JsonObject>()
        val challengeId = (raw["challengeId"] as? JsonPrimitive)?.content.orEmpty()
        val optionsJson = raw["options"]?.toString().orEmpty()
        if (challengeId.isBlank() || optionsJson.isBlank()) {
            throw Exception("Resposta inválida ao iniciar login com passkey")
        }
        PasskeyChallengeResult(challengeId = challengeId, optionsJson = optionsJson)
    }

    suspend fun verifyPasskeyAuthentication(
        challengeId: String,
        responseJson: String,
        platform: String
    ): Result<PasskeyAuthResult> = suspendRunCatching {
        val parsedResponse = securityJson.decodeFromString(JsonObject.serializer(), responseJson)
        val payload = JsonObject(
            mapOf(
                "challengeId" to JsonPrimitive(challengeId),
                "response" to parsedResponse,
                "platform" to JsonPrimitive(platform)
            )
        )
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("verifyPasskeyAuthentication", timeout = 30.seconds)
            .invoke(payload)
            .data(PasskeyAuthResult.serializer())
    }

    suspend fun revokeUserPasskey(credentialId: String): Result<Boolean> = suspendRunCatching {
        val res = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("revokeUserPasskey", timeout = 30.seconds)
            .invoke(mapOf("credentialId" to credentialId))
            .data<JsonObject>()
        (res["revoked"] as? JsonPrimitive)?.content == "true"
    }

    suspend fun enrollTotpMfa(): Result<TotpEnrollmentResult> = suspendRunCatching {
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("enrollTotpMfa", timeout = 30.seconds)
            .invoke(emptyMap<String, String>())
            .data(TotpEnrollmentResult.serializer())
    }

    suspend fun confirmTotpMfa(code: String): Result<TotpConfirmResult> = suspendRunCatching {
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("confirmTotpMfa", timeout = 30.seconds)
            .invoke(mapOf("code" to code.trim()))
            .data(TotpConfirmResult.serializer())
    }

    suspend fun verifyTotpStepUp(code: String): Result<Boolean> = suspendRunCatching {
        val res = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("verifyTotpStepUp", timeout = 30.seconds)
            .invoke(mapOf("code" to code.trim()))
            .data<JsonObject>()
        (res["verified"] as? JsonPrimitive)?.content == "true"
    }

    suspend fun disableTotpMfa(code: String): Result<Boolean> = suspendRunCatching {
        val res = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("disableTotpMfa", timeout = 30.seconds)
            .invoke(mapOf("code" to code.trim()))
            .data<JsonObject>()
        (res["enabled"] as? JsonPrimitive)?.content == "false"
    }

    suspend fun regenerateRecoveryCodes(code: String): Result<List<String>> = suspendRunCatching {
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("regenerateRecoveryCodes", timeout = 30.seconds)
            .invoke(mapOf("code" to code.trim()))
            .data(RecoveryCodesOnlyDto.serializer())
            .recoveryCodes
    }

    suspend fun registerCurrentSession(
        sessionId: String?,
        platform: String,
        deviceLabel: String,
        authMethod: String
    ): Result<String> = suspendRunCatching {
        val map = buildMap {
            if (!sessionId.isNullOrBlank()) put("sessionId", sessionId)
            put("platform", platform)
            put("deviceLabel", deviceLabel)
            put("authMethod", authMethod)
        }
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("registerCurrentSession", timeout = 20.seconds)
            .invoke(map)
            .data(RegisterSessionResultDto.serializer())
            .sessionId
    }

    suspend fun revokeAllOtherSessions(keepSessionId: String?): Result<RevokeSessionsResult> = suspendRunCatching {
        val map = if (!keepSessionId.isNullOrBlank()) mapOf("keepSessionId" to keepSessionId) else emptyMap()
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("revokeAllOtherSessions", timeout = 30.seconds)
            .invoke(map)
            .data(RevokeSessionsResult.serializer())
    }

    suspend fun getSecurityCenterState(): Result<SecurityCenterState> = suspendRunCatching {
        val raw = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("getSecurityCenterState", timeout = 30.seconds)
            .invoke(emptyMap<String, String>())
            .data<JsonObject>()
        securityJson.decodeFromString(SecurityCenterState.serializer(), raw.toString())
    }

    suspend fun verifySecurityReceipt(eventId: String): Result<SecurityReceiptVerificationResult> = suspendRunCatching {
        Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("verifySecurityReceipt", timeout = 20.seconds)
            .invoke(mapOf("eventId" to eventId))
            .data(SecurityReceiptVerificationResult.serializer())
    }

}
