package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DriveLinkFailureTest {
    @Test
    fun wrongOAuthClientTypeExplainsLimitedInputRequirement() {
        val message = DriveLinkFailure.fromDeviceCodeResponse(
            httpCode = 401,
            body = """{"error":"invalid_client","error_description":"Invalid client type."}"""
        )

        assertEquals("Wrong OAuth client type.\nNeeds TV/limited-input client.", message)
    }

    @Test
    fun otherGoogleErrorsShowGoogleReason() {
        val message = DriveLinkFailure.fromDeviceCodeResponse(
            httpCode = 401,
            body = """{"error":"invalid_client","error_description":"The OAuth client was not found."}"""
        )

        assertEquals("Google: The OAuth client was not found.", message)
    }

    @Test
    fun deletedClientIsNamed() {
        val message = DriveLinkFailure.fromDeviceCodeResponse(
            httpCode = 401,
            body = """{"error":"deleted_client","error_description":"The OAuth client was deleted."}"""
        )

        assertEquals("Google: The OAuth client was deleted.", message)
    }

    @Test
    fun errorCodeIsUsedWhenDescriptionMissing() {
        assertEquals(
            "Google: unauthorized_client",
            DriveLinkFailure.fromDeviceCodeResponse(400, """{"error":"unauthorized_client"}""")
        )
    }

    @Test
    fun unreadableBodyFallsBackToHttpCode() {
        assertEquals("Drive code failed (HTTP 503)", DriveLinkFailure.fromDeviceCodeResponse(503, "<html>busy</html>"))
        assertEquals("Drive code failed (HTTP 500)", DriveLinkFailure.fromDeviceCodeResponse(500, null))
    }

    @Test
    fun longGoogleReasonIsTrimmedForWatchScreen() {
        val message = DriveLinkFailure.fromDeviceCodeResponse(
            httpCode = 400,
            body = """{"error":"invalid_request","error_description":"${"x".repeat(200)}"}"""
        )

        assertTrue(message.length <= DriveLinkFailure.MAX_MESSAGE_CHARS)
        assertTrue(message.endsWith("…"))
    }

    @Test
    fun linkFlowShowsAuthManagerFailureInsteadOfGenericHint() {
        val auth = File("src/main/java/ai/etti/clawhark/AuthManager.kt").readText()
        val main = File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText()

        assertTrue(auth.contains("DriveLinkFailure.fromDeviceCodeResponse("))
        assertTrue(auth.contains("lastDeviceCodeFailure"))
        assertTrue(main.contains("AuthManager.lastDeviceCodeFailure"))
    }
}
