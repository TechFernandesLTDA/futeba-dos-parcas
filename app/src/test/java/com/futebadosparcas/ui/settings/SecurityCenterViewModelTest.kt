package com.futebadosparcas.ui.settings

import android.app.Activity
import com.futebadosparcas.R
import com.futebadosparcas.data.auth.PasskeyCancelledException
import com.futebadosparcas.data.auth.PasskeyManager
import com.futebadosparcas.domain.model.ActiveSessionSummary
import com.futebadosparcas.domain.model.PasskeySummary
import com.futebadosparcas.domain.model.RevokeSessionsResult
import com.futebadosparcas.domain.model.SecurityAuditEvent
import com.futebadosparcas.domain.model.SecurityCenterState
import com.futebadosparcas.domain.model.SecurityReceiptVerificationResult
import com.futebadosparcas.domain.model.SecurityScoreBreakdown
import com.futebadosparcas.domain.model.TotpConfirmResult
import com.futebadosparcas.domain.model.TotpEnrollmentResult
import com.futebadosparcas.domain.repository.AuthRepository
import com.futebadosparcas.util.MockLogExtension
import com.futebadosparcas.util.PreferencesManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@DisplayName("SecurityCenterViewModel Tests")
@ExtendWith(MockLogExtension::class)
class SecurityCenterViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var authRepository: AuthRepository
    private lateinit var passkeyManager: PasskeyManager
    private lateinit var preferencesManager: PreferencesManager

    private val sampleState = SecurityCenterState(
        securityScore = 75,
        breakdown = SecurityScoreBreakdown(
            passkey = true,
            mfaEnabled = false,
            multipleProviders = true,
            emailVerified = true,
            cpfVerified = true,
            pqcActive = true
        ),
        passkeys = listOf(
            PasskeySummary(credentialId = "pk-1", deviceName = "Pixel 9", platform = "android", backedUp = true)
        ),
        mfaEnabled = false,
        recoveryCodesRemaining = 0,
        activeSessions = listOf(
            ActiveSessionSummary(sessionId = "s-1", platform = "android", deviceLabel = "Pixel 9")
        ),
        recentEvents = listOf(
            SecurityAuditEvent(id = "ev-1", eventType = "PASSKEY_REGISTERED", occurredAt = "2026-12-19T14:00:00Z")
        )
    )

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        authRepository = mockk(relaxed = true)
        passkeyManager = mockk(relaxed = true)
        preferencesManager = mockk(relaxed = true)
        every { preferencesManager.isBiometricLockEnabled() } returns true
        coEvery { authRepository.getSecurityCenterState() } returns Result.success(sampleState)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun init_loadsSecurityStateAndScore() = runTest(testDispatcher) {
        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertNull(state.loadErrorRes)
        assertEquals(75, state.displayScore)
        assertEquals(1, state.securityState.passkeys.size)
        assertTrue(state.biometricLockEnabled)
    }

    @Test
    fun init_failure_setsLoadErrorRes() = runTest(testDispatcher) {
        coEvery { authRepository.getSecurityCenterState() } returns Result.failure(RuntimeException("boom"))

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(R.string.security_center_load_error, state.loadErrorRes)
    }

    @Test
    fun registerPasskey_cancellation_emitsNoErrorEvent() = runTest(testDispatcher) {
        val activity = mockk<Activity>(relaxed = true)
        coEvery { passkeyManager.registerPasskey(activity, "Pixel 9") } returns
            Result.failure(PasskeyCancelledException())

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        val events = mutableListOf<SecurityCenterEvent>()
        val collector = launch { vm.events.toList(events) }

        vm.registerPasskey(activity, "Pixel 9")
        advanceUntilIdle()
        collector.cancel()

        assertTrue(events.isEmpty())
        assertFalse(vm.uiState.value.isBusy)
    }

    @Test
    fun revokePasskey_success_removesPasskeyAndEmitsSuccess() = runTest(testDispatcher) {
        coEvery { authRepository.revokeUserPasskey("pk-1") } returns Result.success(true)
        coEvery { authRepository.getSecurityCenterState() } returnsMany listOf(
            Result.success(sampleState),
            Result.success(sampleState.copy(passkeys = emptyList(), securityScore = 50))
        )

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        val events = mutableListOf<SecurityCenterEvent>()
        val collector = launch { vm.events.toList(events) }

        vm.revokePasskey("pk-1")
        advanceUntilIdle()
        collector.cancel()

        assertTrue(vm.uiState.value.securityState.passkeys.isEmpty())
        assertEquals(50, vm.uiState.value.displayScore)
        assertTrue(events.any { it is SecurityCenterEvent.ShowSuccess && it.messageRes == R.string.security_center_passkeys_revoked })
    }

    @Test
    fun totpEnrollment_andConfirm_updatesMfaAndExposesRecoveryCodes() = runTest(testDispatcher) {
        val enrollment = TotpEnrollmentResult(
            otpauthUri = "otpauth://totp/Futeba:user",
            manualSecret = "JBSWY3DPEHPK3PXP"
        )
        val recoveryCodes = listOf("AAAA-1111", "BBBB-2222", "CCCC-3333", "DDDD-4444", "EEEE-5555", "FFFF-6666", "GGGG-7777", "HHHH-8888")
        coEvery { authRepository.enrollTotpMfa() } returns Result.success(enrollment)
        coEvery { authRepository.confirmTotpMfa("123456") } returns Result.success(
            TotpConfirmResult(enabled = true, recoveryCodes = recoveryCodes)
        )
        coEvery { authRepository.getSecurityCenterState() } returnsMany listOf(
            Result.success(sampleState),
            Result.success(sampleState.copy(mfaEnabled = true, recoveryCodesRemaining = 8, securityScore = 100))
        )

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        vm.startTotpEnrollment()
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.pendingTotpEnrollment)

        // Código inválido não deve chamar o backend
        vm.confirmTotpEnrollment("12a")
        advanceUntilIdle()
        coVerify(exactly = 0) { authRepository.confirmTotpMfa(any()) }

        vm.confirmTotpEnrollment("123456")
        advanceUntilIdle()

        assertNull(vm.uiState.value.pendingTotpEnrollment)
        assertTrue(vm.uiState.value.securityState.mfaEnabled)
        assertEquals(8, vm.uiState.value.generatedRecoveryCodes.size)
        assertEquals(100, vm.uiState.value.displayScore)
    }

    @Test
    fun disableTotp_success_clearsMfaFlag() = runTest(testDispatcher) {
        coEvery { authRepository.getSecurityCenterState() } returnsMany listOf(
            Result.success(sampleState.copy(mfaEnabled = true, recoveryCodesRemaining = 8)),
            Result.success(sampleState.copy(mfaEnabled = false, recoveryCodesRemaining = 0))
        )
        coEvery { authRepository.disableTotpMfa("654321") } returns Result.success(true)

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        vm.disableTotp("654321")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.securityState.mfaEnabled)
        assertEquals(0, vm.uiState.value.securityState.recoveryCodesRemaining)
    }

    @Test
    fun revokeAllOtherSessions_success_emitsRevokedCount() = runTest(testDispatcher) {
        coEvery { authRepository.revokeAllOtherSessions(null) } returns Result.success(
            RevokeSessionsResult(revoked = true, revokedCount = 3, revokedAt = "2026-12-19T14:10:00Z")
        )

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        val events = mutableListOf<SecurityCenterEvent>()
        val collector = launch { vm.events.toList(events) }

        vm.revokeAllOtherSessions()
        advanceUntilIdle()
        collector.cancel()

        assertEquals(1, events.size)
        val success = events.first() as SecurityCenterEvent.ShowSuccess
        assertEquals(R.string.security_center_sessions_revoked, success.messageRes)
        assertEquals("3", success.formatArg)
    }

    @Test
    fun verifySecurityReceipt_storesReceiptAndEmitsValidOrInvalid() = runTest(testDispatcher) {
        coEvery { authRepository.verifySecurityReceipt("ev-1") } returns Result.success(
            SecurityReceiptVerificationResult(
                eventId = "ev-1",
                valid = true,
                alg = "HYBRID-ED25519-ML-DSA-65"
            )
        )

        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        val events = mutableListOf<SecurityCenterEvent>()
        val collector = launch { vm.events.toList(events) }

        vm.verifySecurityReceipt("ev-1")
        advanceUntilIdle()
        collector.cancel()

        assertEquals(true, vm.uiState.value.verifiedReceipts["ev-1"]?.valid)
        assertTrue(events.any { it is SecurityCenterEvent.ShowSuccess && it.messageRes == R.string.security_center_audit_verified_valid })
    }

    @Test
    fun setBiometricLockEnabled_persistsPreferenceAndUpdatesState() = runTest(testDispatcher) {
        val vm = SecurityCenterViewModel(authRepository, passkeyManager, preferencesManager)
        advanceUntilIdle()

        vm.setBiometricLockEnabled(false)
        advanceUntilIdle()

        verify(exactly = 1) { preferencesManager.setBiometricLockEnabled(false) }
        assertFalse(vm.uiState.value.biometricLockEnabled)
    }
}
