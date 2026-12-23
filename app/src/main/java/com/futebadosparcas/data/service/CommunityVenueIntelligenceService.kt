package com.futebadosparcas.data.service

import android.content.Context
import android.net.Uri
import com.futebadosparcas.domain.model.CommunityPricingSummary
import com.futebadosparcas.domain.model.CommunityVenueStatus
import com.futebadosparcas.domain.model.ContributorTier
import com.futebadosparcas.domain.model.CrossValidationAttribute
import com.futebadosparcas.domain.model.ModalityPricingBreakdown
import com.futebadosparcas.domain.model.OwnershipClaimRole
import com.futebadosparcas.domain.model.PriceTimeSlot
import com.futebadosparcas.domain.model.PricingConfidenceLevel
import com.futebadosparcas.domain.model.TimeSlotPricingSummary
import com.futebadosparcas.domain.model.VenueIntelligenceScore
import com.futebadosparcas.domain.model.VenueModality
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.tasks.await
import org.koin.core.context.GlobalContext

data class LiveVenueIntelligence(
    val pricingSummary: CommunityPricingSummary?,
    val intelligenceScore: VenueIntelligenceScore
)

data class DuplicateVenueCandidate(
    val locationId: String,
    val name: String,
    val city: String,
    val state: String,
    val address: String? = null,
    val distanceMeters: Double? = null,
    val nameSimilarity: Double = 0.0,
    val reason: String = ""
)

data class CreateCommunityVenueResult(
    val created: Boolean,
    val duplicateFound: Boolean,
    val locationId: String?,
    val duplicateCandidates: List<DuplicateVenueCandidate>
)

data class RankedContributorItem(
    val uid: String,
    val displayName: String,
    val tier: ContributorTier,
    val points: Int,
    val trustScore: Double,
    val venuesCreated: Int,
    val pricesReported: Int,
    val validationsCount: Int
)

data class RankedVenueItem(
    val locationId: String,
    val name: String,
    val city: String,
    val state: String,
    val communityIntelligenceScore: Int,
    val freshnessScore: Int,
    val sampleCount: Int,
    val medianHourlyPrice: Double?,
    val missingCount: Int = 0
)

data class VenueIntelligenceRankingsResult(
    val topContributors: List<RankedContributorItem>,
    val topVenues: List<RankedVenueItem>,
    val venuesNeedingHelp: List<RankedVenueItem>
)

data class OwnershipClaimResult(
    val claimId: String,
    val status: String,
    val supportEmail: String,
    val mailtoUrl: String,
    val whatsappUrl: String
)

data class CommunityVenuePhotoItem(
    val id: String,
    val uploaderUid: String,
    val uploaderName: String,
    val photoUrl: String,
    val category: String,
    val caption: String?,
    val status: String,
    val hasCheckinEvidence: Boolean,
    val confirmWeight: Int,
    val rejectWeight: Int,
    val myVote: String?
)

data class CommunityVenuePostItem(
    val id: String,
    val authorUid: String,
    val authorName: String,
    val type: String,
    val message: String,
    val likesCount: Int,
    val flagsCount: Int,
    val likedByMe: Boolean,
    val flaggedByMe: Boolean
)

data class VenueSelfServiceSnapshot(
    val photos: List<CommunityVenuePhotoItem> = emptyList(),
    val posts: List<CommunityVenuePostItem> = emptyList()
)

/**
 * Serviço direto para leitura ao vivo no Firestore e chamada das Cloud Functions
 * de Inteligência Comunitária e Autogestão de Quadras (southamerica-east1),
 * obtendo FirebaseFirestore e FirebaseStorage via Koin.
 */
object CommunityVenueIntelligenceService {
    private const val REGION = "southamerica-east1"

    private fun firestore(): FirebaseFirestore = GlobalContext.get().get()
    private fun storage(): FirebaseStorage = GlobalContext.get().get()
    private fun currentUid(): String? = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
    private fun functions(): FirebaseFunctions = FirebaseFunctions.getInstance(REGION)

    suspend fun fetchLiveVenueIntelligence(locationId: String): Result<LiveVenueIntelligence> =
        runCatching {
            val snap = firestore().collection("locations").document(locationId).get().await()
            val data = snap.data.orEmpty()

            val pricingMap = data["community_pricing"] as? Map<*, *>
            val pricingSummary = pricingMap?.let(::parsePricingSummary)

            val status = CommunityVenueStatus.fromString(data["community_status"] as? String)
            val intelligenceScoreValue = (data["community_intelligence_score"] as? Number)?.toInt() ?: 0
            val freshnessValue = (data["freshness_score"] as? Number)?.toInt() ?: 0
            val contributors = (data["community_contributors_count"] as? Number)?.toInt()
                ?: (data["community_verified_count"] as? Number)?.toInt() ?: 0
            val validations = (data["community_validations_count"] as? Number)?.toInt()
                ?: (data["community_verified_count"] as? Number)?.toInt() ?: 0
            val gamesCount = (data["games_count"] as? Number)?.toInt() ?: 0
            val reviewsCount = (data["rating_count"] as? Number)?.toInt() ?: 0
            val hasClaim = (data["has_active_ownership_claim"] as? Boolean) ?: false

            LiveVenueIntelligence(
                pricingSummary = pricingSummary,
                intelligenceScore = VenueIntelligenceScore(
                    locationId = locationId,
                    communityStatus = status,
                    communityIntelligenceScore = intelligenceScoreValue.coerceIn(0, 100),
                    freshnessScore = freshnessValue.coerceIn(0, 100),
                    communityContributorsCount = contributors.coerceAtLeast(0),
                    communityValidationsCount = validations.coerceAtLeast(0),
                    gamesCount = gamesCount.coerceAtLeast(0),
                    reviewsCount = reviewsCount.coerceAtLeast(0),
                    hasActiveOwnershipClaim = hasClaim
                )
            )
        }

    suspend fun createCommunityLocation(
        name: String,
        city: String,
        state: String,
        address: String?,
        neighborhood: String?,
        modalities: List<VenueModality>,
        hourlyPrice: Double?,
        confirmNotDuplicate: Boolean
    ): Result<CreateCommunityVenueResult> = runCatching {
        val payload = hashMapOf<String, Any>(
            "name" to name.trim(),
            "city" to city.trim(),
            "state" to state.trim().uppercase(),
            "modalities" to modalities.map { it.name },
            "confirmNotDuplicate" to confirmNotDuplicate
        )
        if (!address.isNullOrBlank()) payload["address"] = address.trim()
        if (!neighborhood.isNullOrBlank()) payload["neighborhood"] = neighborhood.trim()
        if (hourlyPrice != null && hourlyPrice > 0.0) payload["initialHourlyPrice"] = hourlyPrice

        val result = functions().getHttpsCallable("createCommunityLocation").call(payload).await()
        val map = result.data as? Map<*, *> ?: emptyMap<String, Any>()
        val candidatesRaw = map["duplicateCandidates"] as? List<*> ?: emptyList<Any>()
        val candidates = candidatesRaw.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            DuplicateVenueCandidate(
                locationId = m["locationId"] as? String ?: return@mapNotNull null,
                name = m["name"] as? String ?: "Quadra existente",
                city = m["city"] as? String ?: "",
                state = m["state"] as? String ?: "",
                address = m["address"] as? String,
                distanceMeters = (m["distanceMeters"] as? Number)?.toDouble(),
                nameSimilarity = (m["nameSimilarity"] as? Number)?.toDouble() ?: 0.0,
                reason = m["reason"] as? String ?: ""
            )
        }

        CreateCommunityVenueResult(
            created = map["created"] as? Boolean ?: false,
            duplicateFound = map["duplicateFound"] as? Boolean ?: false,
            locationId = map["locationId"] as? String,
            duplicateCandidates = candidates
        )
    }

    suspend fun submitPriceReport(
        locationId: String,
        modality: VenueModality,
        timeSlot: PriceTimeSlot,
        hourlyPrice: Double?,
        perPlayerPrice: Double?,
        notes: String?
    ): Result<Int> = runCatching {
        val payload = hashMapOf<String, Any>(
            "locationId" to locationId,
            "modality" to modality.name,
            "timeSlot" to timeSlot.name
        )
        if (hourlyPrice != null && hourlyPrice > 0.0) payload["hourlyPrice"] = hourlyPrice
        if (perPlayerPrice != null && perPlayerPrice > 0.0) payload["perPlayerPrice"] = perPlayerPrice
        if (!notes.isNullOrBlank()) payload["notes"] = notes.trim()

        val result = functions().getHttpsCallable("submitLocationPriceReport").call(payload).await()
        val map = result.data as? Map<*, *> ?: emptyMap<String, Any>()
        (map["pointsAwarded"] as? Number)?.toInt() ?: 0
    }

    suspend fun submitCrossValidation(
        locationId: String,
        attribute: CrossValidationAttribute,
        vote: String,
        suggestedValue: String? = null,
        notes: String? = null
    ): Result<Int> = runCatching {
        val payload = hashMapOf<String, Any>(
            "locationId" to locationId,
            "attribute" to attribute.wireName,
            "vote" to vote
        )
        if (!suggestedValue.isNullOrBlank()) payload["suggestedValue"] = suggestedValue.trim()
        if (!notes.isNullOrBlank()) payload["notes"] = notes.trim()

        val payloadAttr = attribute.wireName
        payload["attribute"] = payloadAttr
        val result = functions().getHttpsCallable("submitLocationCrossValidation").call(payload).await()
        val map = result.data as? Map<*, *> ?: emptyMap<String, Any>()
        (map["pointsAwarded"] as? Number)?.toInt() ?: 0
    }

    suspend fun getVenueIntelligenceRankings(
        city: String? = null,
        state: String? = null,
        limit: Int = 10
    ): Result<VenueIntelligenceRankingsResult> = runCatching {
        val payload = hashMapOf<String, Any>("limit" to limit)
        if (!city.isNullOrBlank()) payload["city"] = city.trim()
        if (!state.isNullOrBlank()) payload["state"] = state.trim().uppercase()

        val result = functions().getHttpsCallable("getVenueIntelligenceRankings").call(payload).await()
        val map = result.data as? Map<*, *> ?: emptyMap<String, Any>()

        val contributors = (map["topContributors"] as? List<*>).orEmpty().mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            RankedContributorItem(
                uid = m["uid"] as? String ?: return@mapNotNull null,
                displayName = m["displayName"] as? String ?: "Boleiro",
                tier = ContributorTier.fromString(m["tier"] as? String),
                points = (m["points"] as? Number)?.toInt() ?: 0,
                trustScore = (m["trustScore"] as? Number)?.toDouble() ?: 50.0,
                venuesCreated = (m["venuesCreated"] as? Number)?.toInt() ?: 0,
                pricesReported = (m["pricesReported"] as? Number)?.toInt() ?: 0,
                validationsCount = (m["validationsCount"] as? Number)?.toInt() ?: 0
            )
        }

        val parseVenue: (Any?) -> RankedVenueItem? = { entry ->
            val m = entry as? Map<*, *>
            val id = m?.get("locationId") as? String
            if (m == null || id == null) {
                null
            } else {
                val missingFields = m["missingFields"] as? List<*>
                RankedVenueItem(
                    locationId = id,
                    name = m["name"] as? String ?: "Quadra",
                    city = m["city"] as? String ?: "",
                    state = m["state"] as? String ?: "",
                    communityIntelligenceScore = ((m["communityIntelligenceScore"]
                        ?: m["intelligenceScore"]) as? Number)?.toInt() ?: 0,
                    freshnessScore = (m["freshnessScore"] as? Number)?.toInt() ?: 0,
                    sampleCount = (m["sampleCount"] as? Number)?.toInt() ?: 0,
                    medianHourlyPrice = ((m["medianHourlyPrice"]
                        ?: m["medianHourly"]) as? Number)?.toDouble(),
                    missingCount = missingFields?.size ?: (m["missingCount"] as? Number)?.toInt() ?: 0
                )
            }
        }

        VenueIntelligenceRankingsResult(
            topContributors = contributors,
            topVenues = (map["topVenues"] as? List<*>).orEmpty().mapNotNull(parseVenue),
            venuesNeedingHelp = (map["venuesNeedingHelp"] as? List<*>).orEmpty().mapNotNull(parseVenue)
        )
    }

    suspend fun submitOwnershipClaim(
        locationId: String,
        ownerName: String,
        role: OwnershipClaimRole,
        phone: String,
        email: String,
        cnpj: String?,
        proofNote: String?
    ): Result<OwnershipClaimResult> = runCatching {
        val payload = hashMapOf<String, Any>(
            "locationId" to locationId,
            "ownerName" to ownerName.trim(),
            "role" to role.name,
            "phone" to phone.trim(),
            "email" to email.trim()
        )
        if (!cnpj.isNullOrBlank()) payload["cnpj"] = cnpj.trim()
        if (!proofNote.isNullOrBlank()) payload["proofNote"] = proofNote.trim()

        val result = functions().getHttpsCallable("submitLocationOwnershipClaim").call(payload).await()
        val map = result.data as? Map<*, *> ?: emptyMap<String, Any>()
        OwnershipClaimResult(
            claimId = map["claimId"] as? String ?: "",
            status = map["status"] as? String ?: "PENDING_REVIEW",
            supportEmail = map["supportEmail"] as? String ?: "contato@techfernandes.com.br",
            mailtoUrl = map["mailtoUrl"] as? String ?: "",
            whatsappUrl = map["whatsappUrl"] as? String ?: ""
        )
    }

    private fun parsePricingSummary(map: Map<*, *>): CommunityPricingSummary {
        val confidenceScore = (map["confidence_score"] as? Number)?.toDouble() ?: 0.0
        val sampleCount = (map["sample_count"] as? Number)?.toInt() ?: 0
        val confidenceLevel = PricingConfidenceLevel.fromString(map["confidence_level"] as? String)
            ?: when {
                sampleCount <= 0 -> PricingConfidenceLevel.NONE
                confidenceScore >= 75.0 -> PricingConfidenceLevel.HIGH
                confidenceScore >= 40.0 -> PricingConfidenceLevel.MEDIUM
                else -> PricingConfidenceLevel.LOW
            }
        val byModalityRaw = map["by_modality"] as? Map<*, *> ?: emptyMap<String, Any>()
        val byModality = buildMap {
            byModalityRaw.forEach { (key, rawValue) ->
                val modKey = key as? String ?: return@forEach
                val m = rawValue as? Map<*, *> ?: return@forEach
                val bySlotRaw = m["by_time_slot"] as? Map<*, *> ?: emptyMap<String, Any>()
                val bySlot = buildMap {
                    bySlotRaw.forEach { (slotKey, slotRaw) ->
                        val sk = slotKey as? String ?: return@forEach
                        val sm = slotRaw as? Map<*, *> ?: return@forEach
                        put(
                            sk,
                            TimeSlotPricingSummary(
                                medianHourly = (sm["median_hourly"] as? Number)?.toDouble(),
                                minHourly = (sm["min_hourly"] as? Number)?.toDouble(),
                                maxHourly = (sm["max_hourly"] as? Number)?.toDouble(),
                                sampleCount = (sm["sample_count"] as? Number)?.toInt() ?: 0
                            )
                        )
                    }
                }
                put(
                    modKey,
                    ModalityPricingBreakdown(
                        medianHourly = (m["median_hourly"] as? Number)?.toDouble(),
                        minHourly = (m["min_hourly"] as? Number)?.toDouble(),
                        maxHourly = (m["max_hourly"] as? Number)?.toDouble(),
                        sampleCount = (m["sample_count"] as? Number)?.toInt() ?: 0,
                        byTimeSlot = bySlot
                    )
                )
            }
        }
        val updatedAtMillis = when (val rawTs = map["updated_at"]) {
            is Timestamp -> rawTs.toDate().time
            is Number -> rawTs.toLong()
            else -> null
        }

        return CommunityPricingSummary(
            medianHourly = (map["median_hourly"] as? Number)?.toDouble(),
            minHourly = (map["min_hourly"] as? Number)?.toDouble(),
            maxHourly = (map["max_hourly"] as? Number)?.toDouble(),
            medianPerPlayer = (map["median_per_player"] as? Number)?.toDouble(),
            confidenceScore = confidenceScore,
            confidenceLevel = confidenceLevel.name,
            sampleCount = sampleCount,
            outlierCount = (map["outlier_count"] as? Number)?.toInt() ?: 0,
            byModality = byModality,
            updatedAt = updatedAtMillis
        )
    }

    suspend fun fetchVenueSelfService(locationId: String): Result<VenueSelfServiceSnapshot> =
        runCatching {
            val uid = currentUid()
            val locRef = firestore().collection("locations").document(locationId)
            val photosSnap = locRef.collection("community_photos")
                .whereIn("status", listOf("APPROVED", "PENDING"))
                .orderBy("created_at", Query.Direction.DESCENDING)
                .limit(20)
                .get()
                .await()

            val postsSnap = locRef.collection("community_posts")
                .whereEqualTo("status", "ACTIVE")
                .orderBy("created_at", Query.Direction.DESCENDING)
                .limit(25)
                .get()
                .await()

            val photos = photosSnap.documents.map { doc ->
                val d = doc.data.orEmpty()
                val voters = d["voters"] as? Map<*, *>
                val myEntry = uid?.let { voters?.get(it) as? Map<*, *> }
                CommunityVenuePhotoItem(
                    id = doc.id,
                    uploaderUid = d["uploader_uid"] as? String ?: "",
                    uploaderName = d["uploader_name"] as? String ?: "Boleiro",
                    photoUrl = d["photo_url"] as? String ?: "",
                    category = d["category"] as? String ?: "PITCH",
                    caption = d["caption"] as? String,
                    status = d["status"] as? String ?: "PENDING",
                    hasCheckinEvidence = d["has_checkin_evidence"] as? Boolean ?: false,
                    confirmWeight = (d["confirm_weight"] as? Number)?.toInt() ?: 0,
                    rejectWeight = (d["reject_weight"] as? Number)?.toInt() ?: 0,
                    myVote = myEntry?.get("vote") as? String
                )
            }

            val posts = postsSnap.documents.map { doc ->
                val d = doc.data.orEmpty()
                val likedBy = (d["liked_by"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                val flaggedBy = (d["flagged_by"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                CommunityVenuePostItem(
                    id = doc.id,
                    authorUid = d["author_uid"] as? String ?: "",
                    authorName = d["author_name"] as? String ?: "Boleiro",
                    type = d["type"] as? String ?: "RESENHA",
                    message = d["message"] as? String ?: "",
                    likesCount = (d["likes_count"] as? Number)?.toInt() ?: likedBy.size,
                    flagsCount = (d["flags_count"] as? Number)?.toInt() ?: flaggedBy.size,
                    likedByMe = uid != null && likedBy.contains(uid),
                    flaggedByMe = uid != null && flaggedBy.contains(uid)
                )
            }

            VenueSelfServiceSnapshot(photos = photos, posts = posts)
        }

    suspend fun uploadAndSubmitCommunityPhoto(
        context: Context,
        locationId: String,
        uri: Uri,
        category: String = "PITCH",
        caption: String? = null,
        isCoverCandidate: Boolean = false
    ): Result<Pair<String, Int>> = runCatching {
        val uid = currentUid() ?: error("Usuário não autenticado.")
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val ext = when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Não foi possível ler a imagem selecionada.")
        require(bytes.size <= 5 * 1024 * 1024) { "A foto deve ter no máximo 5 MB." }

        val path = "locations/$locationId/community_photos/$uid/${System.currentTimeMillis()}.$ext"
        val ref = storage().reference.child(path)
        val metadata = StorageMetadata.Builder().setContentType(mime).build()
        ref.putBytes(bytes, metadata).await()
        val downloadUrl = ref.downloadUrl.await().toString()

        val payload = hashMapOf<String, Any>(
            "locationId" to locationId,
            "photoUrl" to downloadUrl,
            "storagePath" to path,
            "category" to category,
            "isCoverCandidate" to isCoverCandidate
        )
        caption?.trim()?.takeIf { it.isNotEmpty() }?.let { payload["caption"] = it }

        val res = functions().getHttpsCallable("submitCommunityVenuePhoto").call(payload).await()
        val map = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        val status = map["status"] as? String ?: "PENDING"
        val points = (map["pointsAwarded"] as? Number)?.toInt() ?: 15
        status to points
    }

    suspend fun voteCommunityVenuePhoto(
        locationId: String,
        photoId: String,
        vote: String
    ): Result<String> = runCatching {
        val res = functions().getHttpsCallable("voteCommunityVenuePhoto").call(
            hashMapOf(
                "locationId" to locationId,
                "photoId" to photoId,
                "vote" to vote
            )
        ).await()
        val map = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        map["status"] as? String ?: "PENDING"
    }

    suspend fun postVenueCommunityMessage(
        locationId: String,
        type: String,
        message: String
    ): Result<Int> = runCatching {
        val res = functions().getHttpsCallable("postVenueCommunityMessage").call(
            hashMapOf(
                "locationId" to locationId,
                "type" to type,
                "message" to message.trim()
            )
        ).await()
        val map = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        (map["pointsAwarded"] as? Number)?.toInt() ?: 5
    }

    suspend fun reactVenueCommunityMessage(
        locationId: String,
        postId: String,
        action: String
    ): Result<String> = runCatching {
        val res = functions().getHttpsCallable("reactVenueCommunityMessage").call(
            hashMapOf(
                "locationId" to locationId,
                "postId" to postId,
                "action" to action
            )
        ).await()
        val map = res.data as? Map<*, *> ?: emptyMap<String, Any>()
        map["status"] as? String ?: "ACTIVE"
    }
}
