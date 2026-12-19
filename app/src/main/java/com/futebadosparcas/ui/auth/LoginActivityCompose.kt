package com.futebadosparcas.ui.auth

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.lifecycleScope
import com.futebadosparcas.BuildConfig
import com.futebadosparcas.data.auth.PasskeyManager
import com.futebadosparcas.ui.main.MainActivityCompose
import com.futebadosparcas.ui.theme.FutebaTheme
import com.futebadosparcas.util.AppLogger
import com.futebadosparcas.util.AuthErrorMapper
import com.futebadosparcas.util.GoogleCredentialErrorMapper
import com.futebadosparcas.data.repository.AuthRepository as AndroidAuthRepository
import com.futebadosparcas.util.BiometricHelper
import com.futebadosparcas.util.PreferencesManager
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.Firebase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import com.futebadosparcas.R

/**
 * Activity de Login com suporte a Google Sign-In e autenticação biométrica.
 * Modernizada para Jetpack Compose.
 *
 * Fluxo de autenticação:
 * 1. Verifica usuário já logado (onStart)
 * 2. Tenta autenticação biométrica se disponível
 * 3. Permite login com Google Credential Manager
 */
class LoginActivityCompose : AppCompatActivity() {

    private val viewModel: LoginViewModel by viewModel()

    private lateinit var auth: FirebaseAuth
    private lateinit var credentialManager: CredentialManager

    private val preferencesManager: PreferencesManager by inject()
    private val androidAuthRepository: AndroidAuthRepository by inject()
    private val passkeyManager: PasskeyManager by inject()

    private var hasNavigatedToMain = false
    private var isPasskeyLoading by mutableStateOf(false)

    companion object {
        private const val TAG = "LoginActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        auth = Firebase.auth
        credentialManager = CredentialManager.create(this)

        setContent {
            FutebaTheme {
                val uiState by viewModel.loginState.collectAsStateWithLifecycle()
                val resetState by viewModel.resetState.collectAsStateWithLifecycle()

                // Feedback do reset de senha só APÓS o resultado assíncrono (#3184):
                // antes o toast de sucesso disparava imediatamente ao clicar
                LaunchedEffect(resetState) {
                    when (val state = resetState) {
                        is ResetState.EmailSent -> {
                            showToast(getString(R.string.auth_reset_email_sent))
                            viewModel.consumeResetState()
                        }
                        is ResetState.Error -> {
                            showToast(getString(state.errorResId))
                            viewModel.consumeResetState()
                        }
                        else -> Unit
                    }
                }

                LoginScreen(
                    uiState = uiState,
                    versionName = BuildConfig.VERSION_NAME,
                    onGoogleSignInClick = { signInWithGoogle() },
                    onAppleSignInClick = { signInWithApple() },
                    onPasskeySignInClick = { signInWithPasskey() },
                    isPasskeyLoading = isPasskeyLoading,
                    onEmailPasswordSignIn = { email, password ->
                        viewModel.signInWithEmailAndPassword(email, password)
                    },
                    onForgotPassword = { email ->
                        viewModel.sendPasswordResetEmail(email)
                    },
                    onNavigateToRegister = {
                        val intent = Intent(this, RegisterActivityCompose::class.java)
                        startActivity(intent)
                    },
                    onNavigateToMain = { navigateToMain() }
                )
            }
        }

        // Tentar autenticação biométrica se disponível
        tryBiometricAuth()
    }

    /**
     * Tenta autenticação biométrica para usuários que já fizeram login antes.
     */
    private fun tryBiometricAuth() {
        val biometricHelper = BiometricHelper(this)

        // Verificar se biometria está disponível, habilitada nas preferências E se usuário já fez login antes
        if (preferencesManager.isBiometricLockEnabled() &&
            biometricHelper.isBiometricAvailable() &&
            preferencesManager.getLastLoginTime() > 0 &&
            auth.currentUser != null) {

            biometricHelper.showBiometricPrompt(
                activity = this,
                title = getString(R.string.toast_welcome_user, ""),
                subtitle = getString(R.string.biometric_subtitle),
                negativeButtonText = getString(R.string.biometric_negative_button),
                onSuccess = {
                    // Autenticação biométrica bem-sucedida
                    preferencesManager.setLastLoginTime()
                    navigateToMain()
                },
                onError = { error ->
                    // Erro na biometria - mostrar botão Google
                    AppLogger.d(TAG) { getString(R.string.login_biometric_failed) + ": $error" }
                },
                onFailed = {
                    // Falha na autenticação - mostrar botão Google
                    AppLogger.d(TAG) { getString(R.string.login_biometric_failed) }
                }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        // Recupera resultado pendente do fluxo OAuth da Apple caso a Activity tenha sido recriada.
        val pending = auth.pendingAuthResult
        if (pending != null) {
            pending.addOnSuccessListener { authResult ->
                handleAppleSignInSuccess(authResult)
            }.addOnFailureListener { error ->
                handleAppleAuthError(error)
            }
            return
        }
        // Check if user is already signed in
        val currentUser = auth.currentUser
        if (currentUser != null) {
            viewModel.onGoogleSignInSuccess()
        }
    }

    /**
     * Inicia o fluxo de login sem senha via Passkey nativa (`CredentialManager`).
     * Cancelamentos explícitos do usuário não exibem mensagem de erro falsa.
     */
    private fun signInWithPasskey(email: String? = null) {
        if (isPasskeyLoading) return
        isPasskeyLoading = true
        lifecycleScope.launch {
            try {
                val result = passkeyManager.signInWithPasskey(
                    activity = this@LoginActivityCompose,
                    email = email
                )
                result
                    .onSuccess {
                        viewModel.onGoogleSignInSuccess()
                    }
                    .onFailure { error ->
                        if (PasskeyManager.isUserCancellation(error)) {
                            if (error is CancellationException) throw error
                            AppLogger.d(TAG) { "Login com Passkey cancelado pelo usuário" }
                            viewModel.resetState()
                            return@onFailure
                        }
                        AppLogger.e(TAG, "Passkey Sign-In failed: ${error.message}", error)
                        val errorResId = when (error) {
                            is NoCredentialException -> R.string.auth_passkey_no_credential
                            else -> R.string.auth_passkey_error
                        }
                        showToast(getString(errorResId))
                        viewModel.onGoogleSignInError(errorResId)
                    }
            } finally {
                isPasskeyLoading = false
            }
        }
    }

    /**
     * Inicia o fluxo de Sign in with Apple via Firebase OAuthProvider (Custom Tabs).
     * Sincroniza automaticamente com a mesma conta Apple usada no iOS e na Web.
     */
    private fun signInWithApple() {
        val pendingTask = auth.pendingAuthResult
        if (pendingTask != null) {
            pendingTask
                .addOnSuccessListener { handleAppleSignInSuccess(it) }
                .addOnFailureListener { handleAppleAuthError(it) }
            return
        }

        val provider = OAuthProvider.newBuilder("apple.com")
            .setScopes(listOf("email", "name"))
            .addCustomParameter("locale", "pt")
            .build()

        auth.startActivityForSignInWithProvider(this, provider)
            .addOnSuccessListener { authResult ->
                handleAppleSignInSuccess(authResult)
            }
            .addOnFailureListener { error ->
                handleAppleAuthError(error)
            }
    }

    private fun handleAppleSignInSuccess(authResult: AuthResult?) {
        val extractedName = extractAppleFullName(authResult?.additionalUserInfo?.profile)
        val missingDisplayName = authResult?.user?.displayName.isNullOrBlank()
        if (missingDisplayName && !extractedName.isNullOrBlank()) {
            lifecycleScope.launch {
                androidAuthRepository.syncAppleDisplayNameIfNeeded(extractedName)
                viewModel.onGoogleSignInSuccess()
            }
        } else {
            viewModel.onGoogleSignInSuccess()
        }
    }

    private fun extractAppleFullName(profile: Map<String, Any>?): String? {
        if (profile == null) return null
        val directName = (profile["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        if (directName != null) return directName

        val nestedNameMap = profile["name"] as? Map<*, *>
        val firstName = (
            (nestedNameMap?.get("firstName") as? String)
                ?: (profile["firstName"] as? String)
                ?: (profile["given_name"] as? String)
            )?.trim().orEmpty()
        val lastName = (
            (nestedNameMap?.get("lastName") as? String)
                ?: (profile["lastName"] as? String)
                ?: (profile["family_name"] as? String)
            )?.trim().orEmpty()

        return listOf(firstName, lastName)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .takeIf { it.isNotEmpty() }
    }

    private fun handleAppleAuthError(error: Exception) {
        val message = error.message.orEmpty()
        if (message.contains("canceled", ignoreCase = true) ||
            message.contains("cancelled", ignoreCase = true)
        ) {
            AppLogger.d(TAG) { "Apple Sign-In cancelado pelo usuário" }
            viewModel.resetState()
            return
        }
        AppLogger.e(TAG, "Apple Sign-In failed: ${error.message}", error)
        val errorResId = AuthErrorMapper.mapAuthError(error)
        showToast(getString(errorResId))
        viewModel.onGoogleSignInError(errorResId)
    }

    /**
     * Inicia o fluxo de Google Sign-In usando Credential Manager.
     *
     * Primeiro tenta a folha de contas (GetGoogleIdOption). Se o aparelho não
     * tiver credencial compatível (NoCredentialException), repete com o fluxo
     * "Fazer login com o Google" (GetSignInWithGoogleOption), que deixa o
     * usuário escolher ou adicionar a conta.
     */
    private fun signInWithGoogle(useSignInWithGoogleFlow: Boolean = false) {
        AppLogger.d(TAG) { "=== ${getString(R.string.login_google_signin_started)} ===" }
        val serverClientId = getString(R.string.default_web_client_id)

        val credentialOption = if (useSignInWithGoogleFlow) {
            GetSignInWithGoogleOption.Builder(serverClientId).build()
        } else {
            GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(serverClientId)
                .build()
        }

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(credentialOption)
            .build()

        lifecycleScope.launch {
            try {
                AppLogger.d(TAG) { "Requesting credentials (signInWithGoogleFlow=$useSignInWithGoogleFlow)" }
                val result = credentialManager.getCredential(
                    request = request,
                    context = this@LoginActivityCompose
                )
                AppLogger.d(TAG) {
                    getString(R.string.login_credentials_received, result.credential.type)
                }
                handleSignInResult(result)
            } catch (e: GetCredentialCancellationException) {
                // O usuário fechou a folha do Google: não é erro
                AppLogger.d(TAG) { "Google Sign-In cancelado pelo usuário" }
                viewModel.resetState()
            } catch (e: NoCredentialException) {
                if (!useSignInWithGoogleFlow) {
                    AppLogger.d(TAG) { "Sem credencial na folha de contas; usando o fluxo Sign in with Google" }
                    signInWithGoogle(useSignInWithGoogleFlow = true)
                } else {
                    reportGoogleSignInError(e)
                }
            } catch (e: GetCredentialException) {
                reportGoogleSignInError(e)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Unexpected error during sign-in: ${e.message}", e)
                val errorResId = AuthErrorMapper.mapAuthError(e)
                showToast(getString(errorResId))
                viewModel.onGoogleSignInError(errorResId)
            }
        }
    }

    private fun reportGoogleSignInError(e: GetCredentialException) {
        AppLogger.e(TAG, "Google Sign-In failed: ${e.javaClass.simpleName} (${e.type}) - ${e.message}", e)
        val errorResId = GoogleCredentialErrorMapper.map(e)
        showToast(getString(errorResId))
        viewModel.onGoogleSignInError(errorResId)
    }

    /**
     * Processa o resultado do Credential Manager.
     */
    private fun handleSignInResult(result: GetCredentialResponse) {
        AppLogger.d(TAG) { "=== HANDLING SIGN-IN RESULT ===" }
        val credential = result.credential
        AppLogger.d(TAG) { "Credential type: ${credential.javaClass.simpleName}" }

        when (credential) {
            is CustomCredential -> {
                AppLogger.d(TAG) {
                    getString(R.string.login_custom_credential_type, credential.type)
                }
                if (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    try {
                        AppLogger.d(TAG) { getString(R.string.login_parsing_token) }
                        val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                        AppLogger.d(TAG) {
                            getString(R.string.login_google_id, googleIdTokenCredential.id)
                        }
                        AppLogger.d(TAG) {
                            getString(
                                R.string.login_display_name,
                                googleIdTokenCredential.displayName ?: "N/A"
                            )
                        }
                        AppLogger.d(TAG) {
                            getString(R.string.login_email, googleIdTokenCredential.id)
                        }
                        firebaseAuthWithGoogle(googleIdTokenCredential.idToken)
                    } catch (e: GoogleIdTokenParsingException) {
                        AppLogger.e(TAG, "Invalid Google ID token", e)
                        showToast(getString(R.string.login_error_token_google))
                        viewModel.onGoogleSignInError(R.string.login_error_token_google)
                    }
                } else {
                    AppLogger.e(TAG, "Unexpected credential type: ${credential.type}")
                    showToast(getString(R.string.login_error_unsupported_credential))
                    viewModel.onGoogleSignInError(R.string.login_error_unsupported_credential)
                }
            }
            else -> {
                AppLogger.e(TAG, "Not a CustomCredential: ${credential.javaClass.name}")
                showToast(getString(R.string.login_error_invalid_credential))
                viewModel.onGoogleSignInError(R.string.login_error_invalid_credential)
            }
        }
    }

    /**
     * Autentica com Firebase usando o token do Google.
     */
    private fun firebaseAuthWithGoogle(idToken: String) {
        AppLogger.d(TAG) { "=== ${getString(R.string.login_signin_with_credential)} ===" }
        AppLogger.d(TAG) { "Creating Firebase credential with Google ID token" }

        val credential = GoogleAuthProvider.getCredential(idToken, null)

        AppLogger.d(TAG) { "Signing in with Firebase credential" }
        auth.signInWithCredential(credential)
            .addOnCompleteListener(this) { task ->
                AppLogger.d(TAG) { getString(R.string.login_signin_credential_completed) }

                if (task.isSuccessful) {
                    val user = auth.currentUser
                    AppLogger.d(TAG) {
                        getString(R.string.login_signin_success, user?.uid ?: "null")
                    }
                    AppLogger.d(TAG) {
                        getString(R.string.login_user_email, user?.email ?: "N/A")
                    }
                    AppLogger.d(TAG) {
                        getString(
                            R.string.login_user_display_name,
                            user?.displayName ?: "N/A"
                        )
                    }
                    AppLogger.d(TAG) { getString(R.string.login_calling_viewmodel) }
                    viewModel.onGoogleSignInSuccess()
                } else {
                    AppLogger.e(
                        TAG,
                        "${getString(R.string.login_signin_failure)} - ${task.exception?.message}",
                        task.exception
                    )
                    // Mapeia o erro bruto do Firebase para mensagem amigável PT-BR (#3184)
                    val errorResId = task.exception
                        ?.let { AuthErrorMapper.mapAuthError(it) }
                        ?: R.string.auth_error_generic
                    showToast(getString(errorResId))
                    viewModel.onGoogleSignInError(errorResId)
                }
            }
    }

    /**
     * Exibe um toast message.
     */
    private fun showToast(message: String) {
        Toast.makeText(this@LoginActivityCompose, message, Toast.LENGTH_LONG).show()
    }

    /**
     * Navega para a tela principal.
     */
    private fun navigateToMain() {
        // Biometria e continuação automática da sessão (onStart) podem concluir juntas
        // agora que todo login grava o horário: navega uma vez só (spec
        // BUGFIX_2026-11-09_SPLASH_TRAVADA_REVISAO_PLAY).
        if (hasNavigatedToMain) return
        hasNavigatedToMain = true
        val intent = Intent(this, MainActivityCompose::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
}
