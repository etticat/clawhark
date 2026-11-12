package ai.etti.clawhark.companion

import ai.etti.clawhark.companion.agent.AgentPrompt
import ai.etti.clawhark.companion.agent.AgentScope
import ai.etti.clawhark.companion.data.OAuthConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPromptTest {
    private fun prompt(
        secret: String = "",
        email: String? = "me@example.com",
        scopes: Set<AgentScope> = AgentScope.Default
    ) = AgentPrompt.build("123-abc.apps.googleusercontent.com", secret, email, scopes)

    @Test
    fun promptCarriesRepoGuideAndClient() {
        val text = prompt()
        assertTrue(text.contains("git clone https://github.com/etticat/clawhark"))
        assertTrue(text.contains("docs/AGENT_SETUP.md"))
        assertTrue(text.contains("--client-id '123-abc.apps.googleusercontent.com'"))
        assertTrue(text.contains("me@example.com"))
        assertTrue(text.contains("no ClawHark server", ignoreCase = true))
    }

    @Test
    fun secretFlagOnlyAppearsWhenClientHasOne() {
        assertFalse(prompt(secret = "").contains("--client-secret"))
        assertTrue(prompt(secret = "s3cret").contains("--client-secret 's3cret'"))
    }

    @Test
    fun scopesControlWhatTheAgentIsAskedToSetUp() {
        val minimal = prompt(scopes = emptySet())
        assertTrue(minimal.contains("- Recordings:"))
        assertFalse(minimal.contains("- Transcripts:"))
        assertFalse(minimal.contains("- Watch face:"))
        assertFalse(minimal.contains("- Health & status:"))
        val faceOnly = prompt(scopes = setOf(AgentScope.WatchFace))
        assertTrue(faceOnly.contains("agent_face.json"))
        assertFalse(faceOnly.contains("- Transcripts:"))
    }

    @Test
    fun missingEmailFallsBackToGenericWording() {
        assertTrue(prompt(email = null).contains("same Google account my watch uploads to"))
    }

    @Test
    fun promptNeverContainsARefreshToken() {
        assertFalse(prompt().contains("refresh_token"))
    }

    @Test
    fun shellQuoteNeutralisesQuotes() {
        assertEquals("'a'\\''b'", AgentPrompt.shellQuote("a'b"))
    }

    @Test
    fun scopeKeysRoundTrip() {
        assertEquals(AgentScope.Default, AgentScope.fromKeys(AgentScope.Default.map { it.key }.toSet()))
        assertTrue(AgentScope.fromKeys(setOf("nope")).isEmpty())
    }

    @Test
    fun oauthConfigRejectsPlaceholderAndGarbage() {
        assertNull(OAuthConfig.parse("""{"client_id":"YOUR_CLIENT_ID.apps.googleusercontent.com"}"""))
        assertNull(OAuthConfig.parse("nope"))
        assertNull(OAuthConfig.parse("""{"client_id":""}"""))
        assertEquals(
            OAuthConfig("abc.apps.googleusercontent.com", ""),
            OAuthConfig.parse("""{"client_id":"abc.apps.googleusercontent.com"}""")
        )
    }
}

class OAuthConfigWebClientTest {
    @Test
    fun webClientIsOptionalAndIgnoresPlaceholders() {
        val base = """"client_id":"abc.apps.googleusercontent.com","client_secret":"s""""
        assertNull(OAuthConfig.parse("{$base}")!!.webClientId)
        assertNull(OAuthConfig.parse("""{$base,"web_client_id":""}""")!!.webClientId)
        assertNull(OAuthConfig.parse("""{$base,"web_client_id":"YOUR_WEB_CLIENT"}""")!!.webClientId)
        val full = OAuthConfig.parse("""{$base,"web_client_id":"w.apps.googleusercontent.com","web_client_secret":"ws"}""")!!
        assertEquals("w.apps.googleusercontent.com", full.webClientId)
        assertEquals("ws", full.webClientSecret)
        // The device-code client is untouched by the web client.
        assertEquals("abc.apps.googleusercontent.com", full.clientId)
    }
}
