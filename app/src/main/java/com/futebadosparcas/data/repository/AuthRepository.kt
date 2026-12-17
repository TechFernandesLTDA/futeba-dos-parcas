package com.futebadosparcas.data.repository

import android.app.Activity
import com.futebadosparcas.domain.auth.UserProfileNotReadyException
import com.futebadosparcas.domain.model.User
import com.futebadosparcas.util.AppLogger
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import com.futebadosparcas.data.util.toObjectTolerant

class AuthRepository constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val functions: FirebaseFunctions
) {
    companion object {
        private const val TAG = "AuthRepository"
        private const val GOOGLE_PROVIDER_ID = "google.com"
        private const val APPLE_PROVIDER_ID = "apple.com"
        private const val PASSWORD_PROVIDER_ID = "password"
        private val PRIMARY_PROVIDER_IDS = setOf(
            PASSWORD_PROVIDER_ID,
            GOOGLE_PROVIDER_ID,
            APPLE_PROVIDER_ID
        )
        private val USER_DOC_BACKOFF_MS = listOf(250L, 500L, 1000L, 2000L, 3500L)
    }

    private val usersCollection = firestore.collection("users")

    // Escopo singleton para manter o stateIn ativo durante ciclo da app.
    // Cancelar via cancel() quando a app é destruída para evitar leak (#2282).
    private val authScopeJob = SupervisorJob()
    private val authScope = CoroutineScope(authScopeJob + Dispatchers.Main)

    // Flow raw para listeners de autenticação
    private val rawAuthStateFlow: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            val user = auth.currentUser
            trySend(user)
            if (user != null) {
                FirebaseCrashlytics.getInstance().setUserId(user.uid)
            } else {
                FirebaseCrashlytics.getInstance().setUserId("")
            }
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    /**
     * Estado de autenticação compartilhado com stateIn().
     * Benefícios:
     * - Evita reexecução de listeners ao subscrever múltiplas vezes
     * - Mantém último valor sem subscrição ativa
     * - WhileSubscribed(5000) permite resubscription automática eficiente
     */
    val authStateFlow: StateFlow<FirebaseUser?> = rawAuthStateFlow
        .stateIn(
            scope = authScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = auth.currentUser
        )

    private val _profileComplete = MutableStateFlow<Boolean?>(null)
    val profileComplete: StateFlow<Boolean?> = _profileComplete.asStateFlow()

    fun checkProfileComplete() {
        authScope.launch {
            val user = auth.currentUser
            if (user == null) {
                _profileComplete.value = false
                return@launch
            }
            try {
                val result = user.getIdToken(false).await()
                _profileComplete.value = result?.claims?.get("profileComplete") == true
            } catch (e: Exception) {
                AppLogger.e(TAG, "checkProfileComplete failed: ${e.message}", e)
                _profileComplete.value = null
            }
        }
    }

    suspend fun refreshProfileComplete() {
        val user = auth.currentUser
        if (user == null) {
            _profileComplete.value = false
            return
        }
        try {
            val result = user.getIdToken(true).await()
            _profileComplete.value = result?.claims?.get("profileComplete") == true
        } catch (e: Exception) {
            AppLogger.e(TAG, "refreshProfileComplete failed: ${e.message}", e)
            _profileComplete.value = null
        }
    }

    fun isLoggedIn(): Boolean = auth.currentUser != null

    fun getCurrentFirebaseUser(): FirebaseUser? = auth.currentUser

    fun getCurrentUserId(): String? = auth.currentUser?.uid

    suspend fun getCurrentUser(): Result<User> {
        AppLogger.d(TAG) { "=== getCurrentUser() START ===" }
        return try {
            // Retry em IO para não bloquear a Main thread e causar frame drops
            val uid = withContext(Dispatchers.IO) {
                var result: String? = null
                var retries = 0
                val maxRetries = 5
                val baseDelay = 200L

                AppLogger.d(TAG) { "Starting retry loop (max $maxRetries attempts)" }
                while (result == null && retries < maxRetries) {
                    result = auth.currentUser?.uid
                    AppLogger.d(TAG) { "Retry $retries: uid exists = ${result != null}" }
                    if (result == null) {
                        val delay = baseDelay * (retries + 1)
                        AppLogger.d(TAG) { "Waiting ${delay}ms before next retry" }
                        kotlinx.coroutines.delay(delay)
                        retries++
                    }
                }
                result
            }

            if (uid == null) {
                AppLogger.e(TAG, "FAILED: No UID after retries")
                return Result.failure(Exception("Usuario nao autenticado"))
            }

            AppLogger.d(TAG) { "SUCCESS: Got UID" }
            val doc = awaitUserDocumentWithBackoff(uid)

            if (doc != null && doc.exists()) {
                AppLogger.d(TAG) { "User document EXISTS in Firestore" }
                var user = doc.toObjectTolerant(User::class.java)
                    ?: return Result.failure(Exception("Erro ao converter usuario"))

                AppLogger.d(TAG) { "User loaded successfully" }

                val firebaseUser = auth.currentUser
                val googlePhotoUrl = firebaseUser?.photoUrl?.toString()?.takeIf { it.isNotBlank() }
                val authDisplayName = firebaseUser?.displayName?.trim()?.takeIf { it.isNotBlank() }

                val updates = mutableMapOf<String, Any>()
                // Nunca sobrescrever foto customizada do usuário: só sincronizar quando photo_url estiver vazia.
                if (googlePhotoUrl != null && user.photoUrl.isNullOrBlank()) {
                    updates["photo_url"] = googlePhotoUrl
                    user = user.copy(photoUrl = googlePhotoUrl)
                }
                if (user.name.isBlank() && authDisplayName != null) {
                    updates["name"] = authDisplayName
                    user = user.copy(name = authDisplayName)
                }
                if (updates.isNotEmpty()) {
                    runCatching {
                        usersCollection.document(uid).update(updates).await()
                    }.onFailure { err ->
                        AppLogger.w(TAG) { "Non-fatal profile sync update failed: ${err.message}" }
                    }
                }

                AppLogger.d(TAG) { "=== getCurrentUser() SUCCESS ===" }
                Result.success(user)
            } else {
                // O documento users/{uid} é criado exclusivamente pela trigger server-side onUserCreate.
                // Nunca fazer set(perfilNovo) no cliente sem invited_by_code (gera PERMISSION_DENIED).
                AppLogger.w(TAG) { "User document users/$uid still not created by onUserCreate after backoff" }
                Result.failure(UserProfileNotReadyException())
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "=== getCurrentUser() EXCEPTION: ${e.message} ===", e)
            Result.failure(e)
        }
    }

    private suspend fun awaitUserDocumentWithBackoff(
        uid: String
    ): com.google.firebase.firestore.DocumentSnapshot? {
        var doc = usersCollection.document(uid).get().await()
        if (doc.exists()) return doc
        for (delayMs in USER_DOC_BACKOFF_MS) {
            kotlinx.coroutines.delay(delayMs)
            doc = usersCollection.document(uid).get().await()
            if (doc.exists()) return doc
        }
        return doc
    }

    fun logout() {
        auth.signOut()
        FirebaseCrashlytics.getInstance().setUserId("")
    }

    suspend fun createUserWithEmailAndPassword(email: String, password: String, name: String): Result<User> {
        return try {
            val trimmedName = name.trim()
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val firebaseUser = result.user ?: auth.currentUser
            if (firebaseUser != null && trimmedName.isNotEmpty()) {
                val profileUpdates = UserProfileChangeRequest.Builder()
                    .setDisplayName(trimmedName)
                    .build()
                firebaseUser.updateProfile(profileUpdates).await()

                val doc = awaitUserDocumentWithBackoff(firebaseUser.uid)
                if (doc != null && doc.exists()) {
                    usersCollection.document(firebaseUser.uid)
                        .update("name", trimmedName)
                        .await()
                }
            }
            getCurrentUser()
        } catch (e: Exception) {
            AppLogger.e(TAG, "createUserWithEmailAndPassword failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Sincroniza o nome extraído no 1º login com Conta Apple no Firebase Auth e em `users/{uid}`
     * sem sobrescrever um nome já preenchido pelo usuário.
     */
    suspend fun syncAppleDisplayNameIfNeeded(extractedName: String?): Result<Unit> {
        val trimmedName = extractedName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Result.success(Unit)
        val firebaseUser = auth.currentUser ?: return Result.success(Unit)
        return try {
            if (firebaseUser.displayName.isNullOrBlank()) {
                val profileUpdates = UserProfileChangeRequest.Builder()
                    .setDisplayName(trimmedName)
                    .build()
                firebaseUser.updateProfile(profileUpdates).await()
            }
            val doc = awaitUserDocumentWithBackoff(firebaseUser.uid)
            if (doc != null && doc.exists()) {
                val currentDocName = doc.getString("name")?.trim().orEmpty()
                if (currentDocName.isEmpty()) {
                    usersCollection.document(firebaseUser.uid)
                        .update("name", trimmedName)
                        .await()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.w(TAG) { "syncAppleDisplayNameIfNeeded failed (non-fatal): ${e.message}" }
            Result.failure(e)
        }
    }

    suspend fun signInWithEmailAndPassword(email: String, password: String): Result<User> {
        return try {
            auth.signInWithEmailAndPassword(email, password).await()
            getCurrentUser()
        } catch (e: Exception) {
            AppLogger.e(TAG, "signInWithEmailAndPassword failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> {
        return try {
            auth.sendPasswordResetEmail(email).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "sendPasswordResetEmail failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Exclui a conta via callable `deleteAccount` (#4391).
     * Falhas de negócio viram [DeleteAccountError] dentro do Result.failure:
     * [DeleteAccountError.RequiresRecentLogin] e [DeleteAccountError.SoleOwnerGroups].
     */
    suspend fun deleteAccount(): Result<Unit> {
        return try {
            functions
                .getHttpsCallable("deleteAccount")
                .call()
                .await()
            auth.signOut()
            FirebaseCrashlytics.getInstance().setUserId("")
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "deleteAccount failed: ${e.message}", e)
            Result.failure(mapDeleteAccountError(e))
        }
    }

    /** Provedores de reautenticação suportados pelo app: "google.com", "apple.com" e/ou "password". */
    fun getReauthProviders(): List<String> =
        getLinkedProviders().filter { it in PRIMARY_PROVIDER_IDS }

    /** Reautentica com Conta Apple via OAuthProvider e renova o ID token (`auth_time`). */
    suspend fun reauthenticateWithApple(activity: Activity): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not authenticated"))
        return try {
            val provider = OAuthProvider.newBuilder(APPLE_PROVIDER_ID)
                .setScopes(listOf("email", "name"))
                .addCustomParameter("locale", "pt")
                .build()
            user.startActivityForReauthenticateWithProvider(activity, provider).await()
            user.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "reauthenticateWithApple failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /** Reautentica com um Google ID token e renova o ID token (atualiza `auth_time`). */
    suspend fun reauthenticateWithGoogle(idToken: String): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not authenticated"))
        return try {
            user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
            user.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "reauthenticateWithGoogle failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /** Reautentica com e-mail/senha da conta atual e renova o ID token. */
    suspend fun reauthenticateWithPassword(password: String): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not authenticated"))
        val email = user.email ?: return Result.failure(IllegalStateException("No email"))
        return try {
            user.reauthenticate(EmailAuthProvider.getCredential(email, password)).await()
            user.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "reauthenticateWithPassword failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Cancela o escopo de coroutines do repositório.
     * Deve ser chamado quando a aplicação é destruída para liberar recursos (#2282).
     */
    fun cancel() {
        authScopeJob.cancel()
    }

    // ============================================================
    // #3190: Contas conectadas — vincular/desvincular Google
    // ============================================================

    /**
     * Lista os provedores de login vinculados à conta atual
     * (ex: "password", "google.com", "phone"). Vazio se não logado.
     */
    fun getLinkedProviders(): List<String> =
        auth.currentUser?.providerData
            ?.map { it.providerId }
            ?.filter { it != "firebase" }
            .orEmpty()

    /**
     * Lista os detalhes de cada provedor vinculado (e-mail, telefone e nome de exibição)
     * excluindo a entrada interna `"firebase"`.
     */
    fun getLinkedProviderDetails(): List<LinkedProviderDetail> =
        auth.currentUser?.providerData
            ?.filter { it.providerId != "firebase" }
            ?.map { info ->
                LinkedProviderDetail(
                    providerId = info.providerId,
                    email = info.email?.takeIf { it.isNotBlank() },
                    phoneNumber = info.phoneNumber?.takeIf { it.isNotBlank() },
                    displayName = info.displayName?.takeIf { it.isNotBlank() }
                )
            }
            .orEmpty()

    /**
     * Retorna o e-mail principal autenticado (ou o primeiro e-mail presente nos provedores vinculados).
     */
    fun getCurrentUserEmail(): String? {
        val current = auth.currentUser ?: return null
        return current.email?.takeIf { it.isNotBlank() }
            ?: current.providerData
                .firstNotNullOfOrNull { info -> info.email?.takeIf { it.isNotBlank() } }
    }

    /**
     * Define uma senha de acesso (`password`) vinculada ao e-mail da conta atual.
     */
    suspend fun linkEmailPassword(password: String): Result<Unit> {
        val currentUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        val email = getCurrentUserEmail()
            ?: return Result.failure(IllegalStateException("No email on account"))
        return try {
            val credential = EmailAuthProvider.getCredential(email, password)
            currentUser.linkWithCredential(credential).await()
            currentUser.reload().await()
            currentUser.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "linkEmailPassword failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * #3190: Vincula uma conta Google à conta email/senha atual.
     * @param idToken Google ID token obtido via Credential Manager.
     * @return Result.success(Unit) em caso de sucesso; Result.failure em
     *   falha (inclui credential-already-in-use, requires-recent-login, etc.).
     */
    suspend fun linkGoogleAccount(idToken: String): Result<Unit> {
        val currentUser = auth.currentUser
        if (currentUser == null) {
            return Result.failure(IllegalStateException("Not authenticated"))
        }
        return try {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            currentUser.linkWithCredential(credential).await()
            currentUser.reload().await()
            // Força refresh do ID token para propagar o novo provedor
            currentUser.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "linkGoogleAccount failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * #3190 + Multi-provider: Desvincula a conta Google. Guard: só permite se
     * restar outro método de login primário (password ou apple.com); telefone não conta.
     */
    suspend fun unlinkGoogleAccount(): Result<Unit> = unlinkPrimaryProvider(GOOGLE_PROVIDER_ID)

    /**
     * Vincula uma Conta Apple (`apple.com`) à conta atual via Firebase OAuthProvider.
     */
    suspend fun linkAppleAccount(activity: Activity): Result<Unit> {
        val currentUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        return try {
            val provider = OAuthProvider.newBuilder(APPLE_PROVIDER_ID)
                .setScopes(listOf("email", "name"))
                .addCustomParameter("locale", "pt")
                .build()
            currentUser.startActivityForLinkWithProvider(activity, provider).await()
            currentUser.reload().await()
            currentUser.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "linkAppleAccount failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Desvincula a Conta Apple. Guard: só permite se restar outro método
     * de login primário (password ou google.com); telefone não conta.
     */
    suspend fun unlinkAppleAccount(): Result<Unit> = unlinkPrimaryProvider(APPLE_PROVIDER_ID)

    private suspend fun unlinkPrimaryProvider(providerId: String): Result<Unit> {
        val currentUser = auth.currentUser
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        val otherPrimaryProviders = currentUser.providerData
            .map { it.providerId }
            .filter { it in PRIMARY_PROVIDER_IDS && it != providerId }
        if (otherPrimaryProviders.isEmpty()) {
            return Result.failure(IllegalStateException("app/require-primary-method"))
        }
        return try {
            currentUser.unlink(providerId).await()
            currentUser.reload().await()
            currentUser.getIdToken(true).await()
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "unlinkPrimaryProvider($providerId) failed: ${e.message}", e)
            Result.failure(e)
        }
    }
}


/** Detalhes de um provedor vinculado à sessão do Firebase Auth. */
data class LinkedProviderDetail(
    val providerId: String,
    val email: String? = null,
    val phoneNumber: String? = null,
    val displayName: String? = null
) {
    val isApplePrivateRelay: Boolean
        get() = email?.endsWith("@privaterelay.appleid.com", ignoreCase = true) == true
}

/** Grupo que impede a exclusão da conta (usuário é dono e há outros membros ativos). */
data class BlockingGroup(val id: String, val name: String)

/** Erros tipados da callable `deleteAccount` (#4391). */
sealed class DeleteAccountError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** Login com mais de 10 min: é preciso reautenticar e repetir. */
    class RequiresRecentLogin(cause: Throwable? = null) :
        DeleteAccountError("requires-recent-login", cause)

    /** Usuário é dono de grupos com outros membros ativos. */
    class SoleOwnerGroups(val groups: List<BlockingGroup>, cause: Throwable? = null) :
        DeleteAccountError("sole-owner-groups", cause)

    /** Qualquer outra falha. */
    class Generic(cause: Throwable? = null) :
        DeleteAccountError(cause?.message ?: "delete-account-failed", cause)
}

/**
 * Converte a exceção da callable em [DeleteAccountError], lendo
 * `details.reason` de um FAILED_PRECONDITION.
 */
fun mapDeleteAccountError(error: Throwable): DeleteAccountError {
    if (error is DeleteAccountError) return error
    if (error !is FirebaseFunctionsException ||
        error.code != FirebaseFunctionsException.Code.FAILED_PRECONDITION
    ) {
        return DeleteAccountError.Generic(error)
    }
    val details = error.details as? Map<*, *> ?: return DeleteAccountError.Generic(error)
    return when (details["reason"]) {
        "requires-recent-login" -> DeleteAccountError.RequiresRecentLogin(error)
        "sole-owner-groups" -> {
            val groups = (details["groups"] as? List<*>).orEmpty().mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val id = map["id"] as? String ?: return@mapNotNull null
                BlockingGroup(id = id, name = (map["name"] as? String).orEmpty())
            }
            DeleteAccountError.SoleOwnerGroups(groups, error)
        }
        else -> DeleteAccountError.Generic(error)
    }
}
