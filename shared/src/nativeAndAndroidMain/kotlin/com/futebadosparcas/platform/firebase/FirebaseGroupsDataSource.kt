package com.futebadosparcas.platform.firebase

import com.futebadosparcas.domain.firestore.FirestoreWritePayloads
import com.futebadosparcas.domain.model.*
import com.futebadosparcas.domain.policy.GroupGameCreationPolicy
import com.futebadosparcas.domain.util.chunkDistinctIds
import com.futebadosparcas.domain.util.suspendRunCatching
import com.futebadosparcas.platform.UuidGenerator
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.Direction
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FieldPath
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.firestore
import dev.gitlive.firebase.functions.functions
import dev.gitlive.firebase.storage.FirebaseStorage
import dev.gitlive.firebase.storage.storage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable

@Serializable
private data class GenerateInviteCodeResponse(
    val code: String = ""
)

internal class FirebaseGroupsDataSource(
    private val firestore: FirebaseFirestore = Firebase.firestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val storage: FirebaseStorage = Firebase.storage
) {
    // ========== GROUPS ==========

    private fun isGroupDocActive(doc: DocumentSnapshot): Boolean {
        if (!doc.exists) return false
        val hasDeletedAt = doc.tryGet<Timestamp?>("deleted_at") != null
        val status = doc.tryGet<String>("status")
        return GroupGameCreationPolicy.isGroupActive(status, hasDeletedAt)
    }

    private suspend fun hydrateUserGroups(userId: String, mirrors: List<UserGroup>): List<UserGroup> {
        val activeMirrors = mirrors.filter { GroupGameCreationPolicy.isGroupActive(it.groupStatus) }
        if (activeMirrors.isEmpty()) return emptyList()

        val chunks = chunkDistinctIds(activeMirrors.map { it.groupId.ifBlank { it.id } })
        val fetchedDocs = mutableMapOf<String, DocumentSnapshot>()
        val missingOrFailedIds = mutableListOf<String>()

        coroutineScope {
            chunks.map { chunk ->
                async {
                    val chunkResult = suspendRunCatching {
                        firestore.collection(COLLECTION_GROUPS)
                            .where { FieldPath.documentId inArray chunk }
                            .get()
                            .documents
                    }
                    chunk to chunkResult
                }
            }.awaitAll()
        }.forEach { (chunk, result) ->
            if (result.isSuccess) {
                val docs = result.getOrThrow()
                docs.forEach { fetchedDocs[it.id] = it }
                val returnedIds = docs.map { it.id }.toSet()
                chunk.filterNot { it in returnedIds }.forEach { missingOrFailedIds.add(it) }
            } else {
                missingOrFailedIds.addAll(chunk)
            }
        }

        // Fallback individual quando a query em lote falhar ou omitir algum ID.
        if (missingOrFailedIds.isNotEmpty()) {
            coroutineScope {
                missingOrFailedIds.distinct().map { id ->
                    async {
                        id to suspendRunCatching {
                            firestore.collection(COLLECTION_GROUPS).document(id).get()
                        }
                    }
                }.awaitAll()
            }.forEach { (id, docResult) ->
                if (docResult.isSuccess) {
                    fetchedDocs[id] = docResult.getOrThrow()
                }
            }
        }

        return activeMirrors.mapNotNull { mirror ->
            val targetId = mirror.groupId.ifBlank { mirror.id }
            val liveDoc = fetchedDocs[targetId] ?: return@mapNotNull mirror
            if (!isGroupDocActive(liveDoc)) return@mapNotNull null

            val liveGroup = liveDoc.toGroupOrNull() ?: return@mapNotNull mirror
            val resolvedRole = GroupGameCreationPolicy.resolveEffectiveRole(mirror.role, liveGroup.ownerId, userId)
            mirror.copy(
                groupId = targetId,
                groupName = liveGroup.name.ifBlank { mirror.groupName },
                groupPhoto = liveGroup.photoUrl?.takeIf { it.isNotBlank() } ?: mirror.groupPhoto,
                memberCount = liveGroup.membersCount,
                groupStatus = "ACTIVE",
                role = resolvedRole
            )
        }
    }

    suspend fun getUserGroups(userId: String): Result<List<UserGroup>> = suspendRunCatching {
        val snapshot = firestore.collection("users")
            .document(userId)
            .collection("groups")
            .orderBy("joined_at", Direction.DESCENDING)
            .get()

        hydrateUserGroups(userId, snapshot.documents.mapNotNull { it.toUserGroupOrNull() })
    }

    fun getUserGroupsFlow(userId: String): Flow<Result<List<UserGroup>>> {
        return firestore.collection("users")
            .document(userId)
            .collection("groups")
            .orderBy("joined_at", Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                val mirrors = snapshot.documents.mapNotNull { it.toUserGroupOrNull() }
                Result.success(hydrateUserGroups(userId, mirrors))
            }
            .catch { e -> emit(Result.failure(e)) }
    }

    suspend fun getGroupById(groupId: String): Result<UserGroup> = suspendRunCatching {
        val doc = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .get()

        if (!doc.exists) {
            throw NoSuchElementException("Grupo não encontrado: $groupId")
        }

        doc.toUserGroupOrNull()
            ?: error("Erro ao converter grupo")
    }


    // ========== GROUPS MANAGEMENT ==========

    suspend fun createGroup(group: Group): Result<Group> = suspendRunCatching {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: group.ownerId.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Usuário não autenticado")

        val userDoc = suspendRunCatching {
            firestore.collection(COLLECTION_USERS).document(uid).get()
        }.getOrNull()
        val ownerName = userDoc?.tryGet<String>("name")?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: group.ownerName.ifBlank { "Organizador" }
        val ownerPhoto = userDoc?.tryGet<String>("photo_url")
            ?: userDoc?.tryGet<String>("photoUrl")

        val docRef = firestore.collection(COLLECTION_GROUPS).document
        val payloads = FirestoreWritePayloads.buildGroupCreatePayloads(
            group = group,
            groupId = docRef.id,
            ownerId = uid,
            ownerName = ownerName,
            ownerPhoto = ownerPhoto,
            timestampValue = FieldValue.serverTimestamp
        )

        val memberRef = docRef.collection("members").document(uid)
        val userGroupRef = firestore.collection(COLLECTION_USERS)
            .document(uid)
            .collection("groups")
            .document(docRef.id)

        val batch = firestore.batch()
        batch.set(docRef, payloads.group)
        batch.set(memberRef, payloads.ownerMember)
        batch.set(userGroupRef, payloads.ownerMirror)
        batch.commit()

        group.copy(
            id = docRef.id,
            ownerId = uid,
            ownerName = ownerName,
            membersCount = 1,
            isPublic = payloads.group["is_public"] as? Boolean ?: group.isPublic
        )
    }

    suspend fun updateGroup(groupId: String, updates: Map<String, Any>): Result<Unit> = suspendRunCatching {
        val sanitized = FirestoreWritePayloads.sanitizeGroupUpdateMap(updates)
        if (sanitized.isEmpty()) return@suspendRunCatching
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .updateLoose(sanitized)
    }

    suspend fun getGroupMembers(groupId: String): Result<List<GroupMember>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .get()
        snapshot.documents.mapNotNull { it.toGroupMemberOrNull() }
    }

    suspend fun addGroupMember(groupId: String, userId: String, role: String): Result<Unit> = suspendRunCatching {
        val memberData = mapOf(
            "user_id" to userId,
            "role" to role,
            "joined_at" to FieldValue.serverTimestamp
        )
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .document(userId)
            .set(memberData)
    }

    suspend fun removeGroupMember(groupId: String, userId: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .document(userId)
            .delete()
    }

    suspend fun getGroupDetails(groupId: String): Result<Group> = suspendRunCatching {
        val doc = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .get()

        if (!doc.exists) {
            throw NoSuchElementException("Grupo não encontrado: $groupId")
        }

        doc.toGroupOrNull()
            ?: error("Erro ao converter grupo")
    }

    fun getGroupMembersFlow(groupId: String): Flow<Result<List<GroupMember>>> {
        return firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .where { "status" equalTo "ACTIVE" }
            .orderBy("joined_at", Direction.ASCENDING)
            .snapshots()
            .map { snapshot -> Result.success(snapshot.documents.mapNotNull { it.toGroupMemberOrNull() }) }
            .catch { e -> emit(Result.failure(e)) }
    }

    fun getGroupDetailsFlow(groupId: String): Flow<Result<Group>> {
        return firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists) {
                    val group = snapshot.toGroupOrNull()
                    if (group != null) Result.success(group)
                    else Result.failure(Exception("Erro ao converter grupo"))
                } else {
                    Result.failure(Exception("Grupo não encontrado"))
                }
            }
            .catch { e -> emit(Result.failure(e)) }
    }

    // ========== GROUPS ADVANCED ==========

    suspend fun promoteGroupMemberToAdmin(groupId: String, memberId: String): Result<Unit> = suspendRunCatching {
        firestore.runTransaction<Unit> {
            val memberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(memberId)
            update(memberRef, mapOf("role" to "ADMIN"))

            val userGroupRef = firestore.collection("users")
                .document(memberId)
                .collection("groups").document(groupId)
            update(userGroupRef, mapOf("role" to "ADMIN"))
        }
    }

    suspend fun demoteGroupAdminToMember(groupId: String, memberId: String): Result<Unit> = suspendRunCatching {
        firestore.runTransaction<Unit> {
            val memberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(memberId)
            update(memberRef, mapOf("role" to "MEMBER"))

            val userGroupRef = firestore.collection("users")
                .document(memberId)
                .collection("groups").document(groupId)
            update(userGroupRef, mapOf("role" to "MEMBER"))
        }
    }

    suspend fun updateGroupMemberRole(groupId: String, userId: String, role: String): Result<Unit> = suspendRunCatching {
        firestore.runTransaction<Unit> {
            val memberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(userId)
            update(memberRef, mapOf("role" to role))

            val userGroupRef = firestore.collection("users")
                .document(userId)
                .collection("groups").document(groupId)
            update(userGroupRef, mapOf("role" to role))
        }
    }

    suspend fun leaveGroup(groupId: String, userId: String): Result<Unit> = suspendRunCatching {
        firestore.runTransaction<Unit> {
            val memberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(userId)
            update(memberRef, mapOf("status" to "INACTIVE"))

            // member_count é server-authoritative. onMemberWritten observa
            // ACTIVE -> INACTIVE e aplica o único delta idempotente.

            val userGroupRef = firestore.collection("users")
                .document(userId)
                .collection("groups").document(groupId)
            delete(userGroupRef)
        }
    }

    suspend fun archiveGroup(groupId: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .update(mapOf(
                "status" to "ARCHIVED",
                "updated_at" to FieldValue.serverTimestamp
            ))
    }

    suspend fun restoreGroup(groupId: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .update(mapOf(
                "status" to "ACTIVE",
                "updated_at" to FieldValue.serverTimestamp
            ))
    }

    suspend fun deleteGroup(groupId: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .update(mapOf(
                "status" to "DELETED",
                "updated_at" to FieldValue.serverTimestamp
            ))
    }

    suspend fun transferGroupOwnership(
        groupId: String,
        newOwnerId: String,
        oldOwnerId: String,
        newOwnerName: String
    ): Result<Unit> = suspendRunCatching {
        firestore.runTransaction<Unit> {
            val groupRef = firestore.collection(COLLECTION_GROUPS).document(groupId)
            update(groupRef, mapOf(
                "owner_id" to newOwnerId,
                "owner_name" to newOwnerName,
                "updated_at" to FieldValue.serverTimestamp
            ))

            val oldOwnerMemberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(oldOwnerId)
            update(oldOwnerMemberRef, mapOf("role" to "ADMIN"))

            val newOwnerMemberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(newOwnerId)
            update(newOwnerMemberRef, mapOf("role" to "OWNER"))

            val oldOwnerGroupRef = firestore.collection("users")
                .document(oldOwnerId)
                .collection("groups").document(groupId)
            update(oldOwnerGroupRef, mapOf("role" to "ADMIN"))

            val newOwnerGroupRef = firestore.collection("users")
                .document(newOwnerId)
                .collection("groups").document(groupId)
            update(newOwnerGroupRef, mapOf("role" to "OWNER"))
        }
    }

    suspend fun syncGroupMemberCount(groupId: String, userIds: List<String>): Result<Unit> = suspendRunCatching {
        val correctMemberCount = userIds.size
        // groups/{groupId}.member_count é server-authoritative (fieldUnchanged('member_count')).
        // Sincroniza em lotes (< 500 ops) apenas os espelhos users/{uid}/groups/{groupId}.
        val mirrorRefs = userIds.distinct().map { memberId ->
            firestore.collection(COLLECTION_USERS)
                .document(memberId)
                .collection("groups")
                .document(groupId)
        }
        firestore.commitInBatches(mirrorRefs) { userGroupRef ->
            update(userGroupRef, mapOf("member_count" to correctMemberCount))
        }
    }

    suspend fun joinGroupByInviteCode(
        inviteCode: String,
        userId: String,
        userName: String,
        userPhoto: String?
    ): Result<String> = suspendRunCatching {
        // Sistema canonico: lookup primeiro em invites/ (codigos com TTL e tracking)
        // Fallback: groups.invite_code (codes legados, sticky)
        // SPEC: feat-2026-05-08-consolidate-shareable-invites.md
        val normalized = inviteCode.uppercase()

        // 1. Tenta resolver via collection invites/ (caminho CANÔNICO).
        // #2351: doc-id == code — lookup por get(doc-id), nao where('code')
        // (que era LIST e permitia enumerar todos os convites). A rule de
        // `invites` agora bloqueia list p/ nao-admin.
        val invDoc = firestore.collection("invites").document(normalized).get()
        val isModernInvite = run {
            if (!invDoc.exists) return@run false
            if (invDoc.tryGet<Boolean>("used") == true) return@run false
            val expiresAt = invDoc.tryGet<Timestamp>("expires_at")
            val nowMs = Clock.System.now().toEpochMilliseconds()
            if (expiresAt != null && expiresAt.seconds * 1000L < nowMs) return@run false
            true
        }

        if (isModernInvite) {
            // ===== CAMINHO CANÔNICO (invites/) — FIX #2516 / #2517 =====
            // O cliente NÃO cria mais o member doc nem incrementa member_count.
            // Apenas marca o convite como usado; o trigger server-side
            // `onInviteRedeemed` (functions/src/groups/invite-redeemed.ts) cria
            // a membership via admin SDK (bypassa rules), funcionando p/ grupo
            // PRIVADO — espelha `onJoinRequestApproved`. O counter member_count
            // é mantido por `onMemberWritten`.
            //
            // BUGFIX: o fluxo Android antigo NUNCA marcava o convite como usado
            // (criava o member direto), deixando single-use furado. Agora o
            // update é o gatilho do trigger.
            val groupId = invDoc.tryGet<String>("group_id")
                ?: throw Exception("Convite sem grupo associado")

            // A rule de update de invites exige
            // hasOnly(['used','used_by','used_at']), used==true e used_by==self.
            firestore.collection("invites").document(normalized).update(
                mapOf(
                    "used" to true,
                    "used_by" to userId,
                    "used_at" to FieldValue.serverTimestamp
                )
            )

            // FIX #2517: a membership é criada de forma ASSÍNCRONA pelo trigger.
            // Em grupo PRIVADO, voltar antes do member doc existir causaria
            // PERMISSION_DENIED na leitura do grupo. Aguardamos o member doc
            // aparecer (até ~8s, polling leve). Timeout não é erro: a
            // membership já está garantida pelo trigger; só a propagação pode
            // demorar (cold start).
            val memberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(userId)
            val deadlineMs = Clock.System.now().toEpochMilliseconds() + 8000L
            while (Clock.System.now().toEpochMilliseconds() < deadlineMs) {
                if (memberRef.get().exists) break
                delay(500L)
            }

            return Result.success(groupId)
        }

        // ===== CAMINHO LEGADO (groups.invite_code) =====
        // Codes legados, sticky, sem doc em invites/. Um joiner não pode criar
        // um invites/{code} (a rule exige inviter_id==self + admin do grupo),
        // logo o trigger NÃO tem como disparar aqui. Mantemos o member-create
        // pelo cliente — porém ele só é permitido pela rule em grupo PÚBLICO
        // (gate is_public==true, proteção de #2153). Limitação herdada e
        // documentada: convite legado em grupo PRIVADO no Android não entra
        // (a web não suporta legado). Não é regressão deste PR.
        val legacySnap = firestore.collection(COLLECTION_GROUPS)
            .where { "invite_code" equalTo normalized }
            .where { "status" equalTo "ACTIVE" }
            .limit(1)
            .get()

        if (legacySnap.documents.isEmpty()) {
            throw Exception("Código de convite inválido")
        }
        val groupId = legacySnap.documents[0].id

        val groupDoc = firestore.collection(COLLECTION_GROUPS).document(groupId).get()
        if (!groupDoc.exists) {
            throw Exception("Grupo não encontrado")
        }
        val groupStatus = groupDoc.tryGet<String>("status") ?: "ACTIVE"
        if (groupStatus != "ACTIVE") {
            throw Exception("Grupo não está mais ativo")
        }
        val groupName = groupDoc.tryGet<String>("name") ?: ""
        val groupPhoto = groupDoc.tryGet<String>("photo_url")

        firestore.runTransaction<Unit> {
            val memberRef = firestore.collection(COLLECTION_GROUPS)
                .document(groupId)
                .collection("members").document(userId)

            val memberData = mapOf(
                "user_id" to userId,
                "user_name" to userName,
                "user_photo" to userPhoto,
                "role" to "MEMBER",
                "status" to "ACTIVE",
                "joined_at" to FieldValue.serverTimestamp
            )
            set(memberRef, memberData)

            // FIX #2516: REMOVIDO o client-side increment de member_count.
            // Era server-authoritative (rule exige fieldUnchanged('member_count'))
            // e o cliente entrando não é owner/admin → a transação inteira era
            // rejeitada. O trigger `onMemberWritten` faz o +1 via admin SDK ao
            // detectar o set(memberRef) acima. (Paridade com web FIX #611/#626.)

            val userGroupRef = firestore.collection("users")
                .document(userId)
                .collection("groups").document(groupId)

            val userGroupData = mapOf(
                "group_id" to groupId,
                "group_name" to groupName,
                "group_photo" to groupPhoto,
                "role" to "MEMBER",
                "joined_at" to FieldValue.serverTimestamp
            )
            set(userGroupRef, userGroupData)
        }

        groupId
    }

    suspend fun generateGroupInviteCode(groupId: String): Result<String> = suspendRunCatching {
        val groupDoc = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .get()
        val groupName = groupDoc.tryGet<String>("name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Grupo"

        val response = Firebase.functions(FUNCTIONS_REGION)
            .httpsCallable("generateGroupInviteCode")
            .invoke(
                mapOf(
                    "groupId" to groupId,
                    "groupName" to groupName
                )
            )
            .data(GenerateInviteCodeResponse.serializer())

        response.code.takeIf { it.isNotBlank() }
            ?: error("Código de convite não retornado pelo servidor")
    }

    // ========== DISCOVERY (Issue #517 Phase 1) ==========

    suspend fun searchPublicGroups(query: String, limit: Int): Result<List<Group>> = suspendRunCatching {
        val normalized = query.trim().lowercase()
        // Firestore não tem full-text search nativa. Estratégia:
        // 1. Buscar TODOS public+ACTIVE
        // 2. Filtrar in-memory por nome OU descrição contendo o query
        // Aceitável até ~hundreds de grupos públicos. Para escalar, plugar Algolia/MeiliSearch.
        val snap = firestore.collection(COLLECTION_GROUPS)
            .where { "is_public" equalTo true }
            .where { "status" equalTo "ACTIVE" }
            .limit(200)
            .get()

        val all = snap.documents.mapNotNull { doc ->
            try {
                Group(
                    id = doc.id,
                    name = doc.tryGet<String>("name") ?: "",
                    description = doc.tryGet<String>("description") ?: "",
                    photoUrl = doc.tryGet<String>("photo_url"),
                    ownerId = doc.tryGet<String>("owner_id") ?: "",
                    ownerName = doc.tryGet<String>("owner_name") ?: "",
                    isPublic = doc.tryGet<Boolean>("is_public") ?: false,
                    membersCount = doc.safeInt("member_count") ?: doc.safeInt("members_count") ?: 0,
                )
            } catch (_: Exception) {
                null
            }
        }

        val filtered = if (normalized.isBlank()) {
            all
        } else {
            all.filter { g ->
                g.name.lowercase().contains(normalized) ||
                    g.description.lowercase().contains(normalized)
            }
        }

        filtered.take(limit)
    }

    // ========== JOIN REQUESTS (Issue #517 Phase 2) ==========

    suspend fun createGroupJoinRequest(
        groupId: String,
        userId: String,
        userName: String,
        userPhoto: String?,
    ): Result<Unit> = suspendRunCatching {
        val data = mapOf(
            "user_id" to userId,
            "user_name" to userName,
            "user_photo" to userPhoto,
            "status" to "PENDING",
            "requested_at" to FieldValue.serverTimestamp,
        )
        val groupRef = firestore.collection(COLLECTION_GROUPS).document(groupId)
        val requestRef = groupRef.collection("join_requests").document(userId)
        // #4629 item 22: quem foi recusado ou saiu do grupo pode pedir de novo.
        // A regra deixa ler o próprio vínculo e o próprio pedido. Se uma leitura
        // falhar, conta como ausente e a regra de create decide, como no web.
        val (memberStatus, requestStatus) = coroutineScope {
            val memberDeferred = async {
                suspendRunCatching {
                    val memberSnap = groupRef.collection("members").document(userId).get()
                    if (memberSnap.exists) memberSnap.tryGet<String>("status") ?: "ACTIVE" else null
                }.getOrNull()
            }
            val requestDeferred = async {
                suspendRunCatching {
                    val requestSnap = requestRef.get()
                    if (requestSnap.exists) requestSnap.tryGet<String>("status") ?: "PENDING" else null
                }.getOrNull()
            }
            memberDeferred.await() to requestDeferred.await()
        }
        when (planJoinRequestWrite(memberStatus, requestStatus)) {
            JoinRequestWritePlan.NOT_ALLOWED -> throw GroupJoinRequestNotAllowedException()
            JoinRequestWritePlan.ALREADY_PENDING,
            JoinRequestWritePlan.APPROVAL_IN_PROGRESS -> return Result.success(Unit)
            // A regra não deixa o dono do pedido atualizar: apaga o antigo e cria um novo.
            JoinRequestWritePlan.REPLACE -> requestRef.delete()
            JoinRequestWritePlan.CREATE -> Unit
        }
        requestRef.set(data)
    }

    suspend fun cancelGroupJoinRequest(groupId: String, userId: String): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("join_requests")
            .document(userId)
            .delete()
    }

    suspend fun approveGroupJoinRequest(
        groupId: String,
        requesterId: String,
        approverId: String,
    ): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("join_requests")
            .document(requesterId)
            .update(
                mapOf(
                    "status" to "APPROVED",
                    "responded_at" to FieldValue.serverTimestamp,
                    "responded_by" to approverId,
                )
            )
    }

    suspend fun rejectGroupJoinRequest(
        groupId: String,
        requesterId: String,
        approverId: String,
    ): Result<Unit> = suspendRunCatching {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("join_requests")
            .document(requesterId)
            .update(
                mapOf(
                    "status" to "REJECTED",
                    "responded_at" to FieldValue.serverTimestamp,
                    "responded_by" to approverId,
                )
            )
    }

    fun observeMyGroupJoinRequest(
        groupId: String,
        userId: String,
    ): Flow<GroupJoinRequest?> = flow {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("join_requests")
            .document(userId)
            .snapshots
            .collect { snapshot ->
                if (!snapshot.exists) {
                    emit(null)
                } else {
                    emit(parseGroupJoinRequest(snapshot.id, snapshot::get))
                }
            }
    }

    fun observePendingGroupJoinRequests(groupId: String): Flow<List<GroupJoinRequest>> = flow {
        firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("join_requests")
            .where { "status" equalTo "PENDING" }
            .orderBy("requested_at")
            .snapshots
            .collect { snap ->
                val items = snap.documents.mapNotNull { doc ->
                    parseGroupJoinRequest(doc.id, doc::get)
                }
                emit(items)
            }
    }

    private fun parseGroupJoinRequest(
        id: String,
        getter: (String) -> Any?,
    ): GroupJoinRequest? {
        return try {
            @Suppress("UNCHECKED_CAST")
            val requestedAtTs = getter("requested_at") as? Timestamp
            @Suppress("UNCHECKED_CAST")
            val respondedAtTs = getter("responded_at") as? Timestamp
            GroupJoinRequest(
                id = id,
                userId = (getter("user_id") as? String) ?: id,
                userName = (getter("user_name") as? String) ?: "",
                userPhoto = getter("user_photo") as? String,
                status = GroupJoinRequestStatus.fromString(getter("status") as? String),
                requestedAt = requestedAtTs?.let { it.seconds * 1000L + it.nanoseconds / 1_000_000L },
                respondedAt = respondedAtTs?.let { it.seconds * 1000L + it.nanoseconds / 1_000_000L },
                respondedBy = getter("responded_by") as? String,
            )
        } catch (_: Exception) {
            null
        }
    }

    // ========== MÉTODOS AUXILIARES DE GRUPO ==========

    suspend fun getMyRoleInGroup(groupId: String, userId: String): Result<String?> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .document(userId)
            .get()

        snapshot.tryGet<String>("role")
    }

    suspend fun isMemberOfGroup(groupId: String, userId: String): Result<Boolean> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .document(userId)
            .get()

        val status = snapshot.tryGet<String>("status")
        snapshot.exists && (status == null || status == "ACTIVE")
    }

    suspend fun getMyAdminGroups(userId: String): Result<List<String>> = suspendRunCatching {
        getUserGroups(userId).getOrThrow()
            .filter { it.isAdmin() }
            .map { it.groupId.ifBlank { it.id } }
    }

    suspend fun getValidGroupsForGame(userId: String): Result<List<String>> = suspendRunCatching {
        getUserGroups(userId).getOrThrow()
            .filter { it.isValidForGame() }
            .map { it.groupId.ifBlank { it.id } }
    }

    suspend fun canCreateGames(userId: String): Result<Boolean> = suspendRunCatching {
        getUserGroups(userId).getOrThrow().any { it.isValidForGame() }
    }

    suspend fun countMyAdminGroups(userId: String): Result<Int> = suspendRunCatching {
        getUserGroups(userId).getOrThrow().count { it.isAdmin() }
    }

    suspend fun syncAllMyGroupsMemberCount(userId: String): Result<Unit> = suspendRunCatching {
        val groupsSnapshot = firestore.collection(COLLECTION_USERS)
            .document(userId)
            .collection("groups")
            .get()

        val mirrorUpdates = coroutineScope {
            groupsSnapshot.documents.map { userGroupDoc ->
                async {
                    val groupId = userGroupDoc.id
                    val membersSnapshot = firestore.collection(COLLECTION_GROUPS)
                        .document(groupId)
                        .collection("members")
                        .where { "status" equalTo "ACTIVE" }
                        .get()
                    userGroupDoc.reference to membersSnapshot.documents.size
                }
            }.awaitAll()
        }

        // Atualiza somente os espelhos em users/{userId}/groups (groups.member_count é server-authoritative).
        firestore.commitInBatches(mirrorUpdates) { (userGroupRef, memberCount) ->
            update(userGroupRef, mapOf("member_count" to memberCount))
        }
    }

    suspend fun getGroupActiveMemberIds(groupId: String): Result<List<String>> = suspendRunCatching {
        val snapshot = firestore.collection(COLLECTION_GROUPS)
            .document(groupId)
            .collection("members")
            .where { "status" equalTo "ACTIVE" }
            .get()

        snapshot.documents.map { it.id }
    }

    suspend fun uploadGroupPhoto(groupId: String, photoPath: String): Result<String> {
        return Result.failure(Exception("Upload de fotos requer URI Android — não disponível nesta plataforma"))
    }

}
