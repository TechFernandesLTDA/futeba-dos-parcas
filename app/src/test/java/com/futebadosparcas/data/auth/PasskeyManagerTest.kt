package com.futebadosparcas.data.auth

import android.app.Activity
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.futebadosparcas.domain.model.PasskeyAuthResult
import com.futebadosparcas.domain.model.PasskeyChallengeResult
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.util.MockLogExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith

@DisplayName("PasskeyManager Tests")
@ExtendWith(MockLogExtension::class)
class PasskeyManagerTest {

    private lateinit var authRepository: AuthRepository
    private lateinit var credentialManager: CredentialManager
    private lateinit var activity: Activity
    private lateinit var passkeyManager: PasskeyManager

    private val registrationJson = """{"id":"cred-1","type":"public-key"}"""
    private val authJson = """{"id":"cred-1","response":{}}"""
    private val optionsJson = """{"challenge":"abc123","rp":{"name":"Futeba"}}"""

    @BeforeEach
    fun setup() {
        authRepository = mockk(relaxed = true)
        credentialManager = mockk(relaxed = true)
        activity = mockk(relaxed = true)
        passkeyManager = PasskeyManager(
            authRepository = authRepository,
            credentialManagerProvider = { credentialManager },
            platform = "android",
            createRequestFactory = { mockk<CreatePublicKeyCredentialRequest>(relaxed = true) }
        )
    }

    @Test
    fun registerPasskey_success_verifiesWithBackend() = runTest {
        coEvery { authRepository.generatePasskeyRegistrationOptions() } returns Result.success(
            PasskeyChallengeResult(challengeId = "ch-1", optionsJson = optionsJson)
        )
        val createResponse = mockk<CreatePublicKeyCredentialResponse> {
            every { registrationResponseJson } returns registrationJson
        }
        coEvery {
            credentialManager.createCredential(activity, any<CreatePublicKeyCredentialRequest>())
        } returns createResponse
        coEvery {
            authRepository.verifyPasskeyRegistration("ch-1", registrationJson, "Pixel 9", "android")
        } returns Result.success(true)

        val result = passkeyManager.registerPasskey(activity, "Pixel 9")

        assertTrue(result.isSuccess)
        assertEquals(true, result.getOrNull())
        coVerify(exactly = 1) {
            authRepository.verifyPasskeyRegistration("ch-1", registrationJson, "Pixel 9", "android")
        }
    }

    @Test
    fun registerPasskey_challengeFailure_doesNotInvokeCredentialManager() = runTest {
        coEvery { authRepository.generatePasskeyRegistrationOptions() } returns
            Result.failure(RuntimeException("offline"))

        val result = passkeyManager.registerPasskey(activity, "Pixel 9")

        assertTrue(result.isFailure)
        assertFalse(PasskeyManager.isUserCancellation(result.exceptionOrNull()))
        coVerify(exactly = 0) { credentialManager.createCredential(any(), any()) }
    }

    @Test
    fun registerPasskey_userCancellation_returnsCancelledException() = runTest {
        coEvery { authRepository.generatePasskeyRegistrationOptions() } returns Result.success(
            PasskeyChallengeResult(challengeId = "ch-1", optionsJson = optionsJson)
        )
        coEvery {
            credentialManager.createCredential(activity, any<CreatePublicKeyCredentialRequest>())
        } throws CreateCredentialCancellationException("user cancelled")

        val result = passkeyManager.registerPasskey(activity, "Pixel 9")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is PasskeyCancelledException)
        assertTrue(PasskeyManager.isUserCancellation(result.exceptionOrNull()))
        coVerify(exactly = 0) { authRepository.verifyPasskeyRegistration(any(), any(), any(), any()) }
    }

    @Test
    fun registerPasskey_coroutineCancellation_isRethrown() = runTest {
        coEvery { authRepository.generatePasskeyRegistrationOptions() } returns Result.success(
            PasskeyChallengeResult(challengeId = "ch-1", optionsJson = optionsJson)
        )
        coEvery {
            credentialManager.createCredential(activity, any<CreatePublicKeyCredentialRequest>())
        } throws CancellationException("job cancelled")

        assertThrows<CancellationException> {
            passkeyManager.registerPasskey(activity, "Pixel 9")
        }
    }

    @Test
    fun signInWithPasskey_success_signsInWithCustomToken() = runTest {
        coEvery { authRepository.generatePasskeyAuthOptions("atleta@futeba.com") } returns Result.success(
            PasskeyChallengeResult(challengeId = "auth-ch-1", optionsJson = optionsJson)
        )
        val publicKeyCredential = mockk<PublicKeyCredential> {
            every { authenticationResponseJson } returns authJson
        }
        val getResponse = mockk<GetCredentialResponse> {
            every { credential } returns publicKeyCredential
        }
        coEvery {
            credentialManager.getCredential(activity, any<GetCredentialRequest>())
        } returns getResponse
        coEvery {
            authRepository.verifyPasskeyAuthentication("auth-ch-1", authJson, "android")
        } returns Result.success(
            PasskeyAuthResult(
                verified = true,
                uid = "uid-42",
                customToken = "custom-token-abc",
                sessionId = "sess-1"
            )
        )
        coEvery { authRepository.signInWithCustomToken("custom-token-abc") } returns
            Result.success("uid-42")

        val result = passkeyManager.signInWithPasskey(activity, "  atleta@futeba.com  ")

        assertTrue(result.isSuccess)
        assertEquals("uid-42", result.getOrNull())
        coVerify(exactly = 1) { authRepository.signInWithCustomToken("custom-token-abc") }
    }

    @Test
    fun signInWithPasskey_userCancellation_returnsCancelledException() = runTest {
        coEvery { authRepository.generatePasskeyAuthOptions(null) } returns Result.success(
            PasskeyChallengeResult(challengeId = "auth-ch-1", optionsJson = optionsJson)
        )
        coEvery {
            credentialManager.getCredential(activity, any<GetCredentialRequest>())
        } throws GetCredentialCancellationException("dismissed")

        val result = passkeyManager.signInWithPasskey(activity)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is PasskeyCancelledException)
        assertTrue(PasskeyManager.isUserCancellation(result.exceptionOrNull()))
        coVerify(exactly = 0) { authRepository.signInWithCustomToken(any()) }
    }

    @Test
    fun signInWithPasskey_noCredential_isNotCancellation() = runTest {
        coEvery { authRepository.generatePasskeyAuthOptions(null) } returns Result.success(
            PasskeyChallengeResult(challengeId = "auth-ch-1", optionsJson = optionsJson)
        )
        coEvery {
            credentialManager.getCredential(activity, any<GetCredentialRequest>())
        } throws NoCredentialException("no passkeys")

        val result = passkeyManager.signInWithPasskey(activity)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is NoCredentialException)
        assertFalse(PasskeyManager.isUserCancellation(result.exceptionOrNull()))
    }

    @Test
    fun signInWithPasskey_unverifiedBackendResult_failsWithoutCustomTokenLogin() = runTest {
        coEvery { authRepository.generatePasskeyAuthOptions(null) } returns Result.success(
            PasskeyChallengeResult(challengeId = "auth-ch-1", optionsJson = optionsJson)
        )
        val publicKeyCredential = mockk<PublicKeyCredential> {
            every { authenticationResponseJson } returns authJson
        }
        val getResponse = mockk<GetCredentialResponse> {
            every { credential } returns publicKeyCredential
        }
        coEvery {
            credentialManager.getCredential(activity, any<GetCredentialRequest>())
        } returns getResponse
        coEvery {
            authRepository.verifyPasskeyAuthentication("auth-ch-1", authJson, "android")
        } returns Result.success(PasskeyAuthResult(verified = false, customToken = ""))

        val result = passkeyManager.signInWithPasskey(activity)

        assertTrue(result.isFailure)
        coVerify(exactly = 0) { authRepository.signInWithCustomToken(any()) }
    }

    @Test
    fun defaultDeviceName_isNeverBlank() {
        assertTrue(PasskeyManager.defaultDeviceName().isNotBlank())
    }
}
