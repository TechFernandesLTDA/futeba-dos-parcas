package com.futebadosparcas.platform.firebase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mapeamento de `HttpsError.details` da callable `deleteAccount` (#4440). */
class CallableExceptionTest {

    @Test
    fun reasonFromDetails_requiresRecentLogin_returnsReason() {
        val details = mapOf("reason" to "requires-recent-login")
        assertEquals(CallableException.REASON_REQUIRES_RECENT_LOGIN, CallableException.reasonFromDetails(details))
        assertTrue(CallableException.groupsFromDetails(details).isEmpty())
    }

    @Test
    fun reasonAndGroupsFromDetails_soleOwner_returnsReasonAndGroups() {
        val details = mapOf(
            "reason" to "sole-owner-groups",
            "groups" to listOf(
                mapOf("id" to "g1", "name" to "Pelada de Quarta"),
                mapOf("id" to "g2", "name" to "Sexta FC")
            )
        )
        assertEquals(CallableException.REASON_SOLE_OWNER_GROUPS, CallableException.reasonFromDetails(details))
        assertEquals(
            listOf(CallableGroup("g1", "Pelada de Quarta"), CallableGroup("g2", "Sexta FC")),
            CallableException.groupsFromDetails(details)
        )
    }

    @Test
    fun groupsFromDetails_malformedItems_areIgnoredAndMissingNameIsEmpty() {
        val details = mapOf(
            "groups" to listOf(
                mapOf("id" to "g1"),
                mapOf("name" to "sem id"),
                "texto",
                mapOf("id" to 7, "name" to "id numérico")
            )
        )
        assertEquals(listOf(CallableGroup("g1", "")), CallableException.groupsFromDetails(details))
    }

    @Test
    fun detailsNullOrWrongShape_returnsNullReasonAndNoGroups() {
        listOf<Any?>(null, "texto", 42, emptyMap<String, Any>(), mapOf("reason" to 1, "groups" to "x")).forEach {
            assertNull(CallableException.reasonFromDetails(it))
            assertTrue(CallableException.groupsFromDetails(it).isEmpty())
        }
    }

    @Test
    fun fromFunctionsError_unknownPreservesUnderlyingCauseDetailsAndMessage() {
        val rootCause = IllegalStateException("App Check token missing")
        val wrapper = RuntimeException(null, rootCause)

        val result = CallableException.fromFunctionsError(
            code = CallableException.UNKNOWN,
            message = wrapper.message,
            exception = wrapper,
            details = null
        )

        assertEquals(CallableException.UNKNOWN, result.code)
        assertEquals("App Check token missing", result.message)
        assertEquals(rootCause, result.cause)
        val details = result.details as Map<*, *>
        assertEquals("IllegalStateException", details["causeType"])
        assertEquals("App Check token missing", details["causeMessage"])
    }

    @Test
    fun fromFunctionsError_unknownPreservesExplicitDetailsWhenPresent() {
        val explicitDetails = mapOf("raw" to "native-error")
        val rootCause = IllegalArgumentException("bad payload")
        val wrapper = RuntimeException("UNKNOWN", rootCause)

        val result = CallableException.fromFunctionsError(
            code = CallableException.UNKNOWN,
            message = wrapper.message,
            exception = wrapper,
            details = explicitDetails
        )

        assertEquals(explicitDetails, result.details)
        assertEquals("UNKNOWN | bad payload", result.message)
        assertEquals(rootCause, result.cause)
    }

    @Test
    fun fromFunctionsError_knownCodePreservesOriginalExceptionAndReason() {
        val wrapper = RuntimeException("login antigo")
        val details = mapOf("reason" to CallableException.REASON_REQUIRES_RECENT_LOGIN)

        val result = CallableException.fromFunctionsError(
            code = CallableException.FAILED_PRECONDITION,
            message = wrapper.message,
            exception = wrapper,
            details = details
        )

        assertEquals(CallableException.FAILED_PRECONDITION, result.code)
        assertEquals("login antigo", result.message)
        assertEquals(wrapper, result.cause)
        assertEquals(CallableException.REASON_REQUIRES_RECENT_LOGIN, result.reason)
        assertEquals(details, result.details)
    }
}
