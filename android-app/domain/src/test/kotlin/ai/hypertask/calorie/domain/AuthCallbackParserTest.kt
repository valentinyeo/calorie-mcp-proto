package ai.hypertask.calorie.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthCallbackParserTest {
    @Test
    fun `extracts a plain session token from the callback fragment`() {
        val token = AuthCallbackParser.extractToken("calorietracker://auth/callback#token=session-123")

        assertEquals(SessionToken("session-123"), token)
    }

    @Test
    fun `decodes a URL-encoded session token without turning plus into a space`() {
        val token = AuthCallbackParser.extractToken("calorietracker://auth/callback#token=abc%2B123%2Fdef%3D+end")

        assertEquals(SessionToken("abc+123/def=+end"), token)
    }

    @Test
    fun `finds the token parameter among other fragment parameters`() {
        val token = AuthCallbackParser.extractToken("calorietracker://auth/callback#state=ok&token=tok_42&x=1")

        assertEquals(SessionToken("tok_42"), token)
    }

    @Test
    fun `rejects wrong scheme, host, authority or path`() {
        assertNull(AuthCallbackParser.extractToken("https://auth/callback#token=abc"))
        assertNull(AuthCallbackParser.extractToken("other://auth/callback#token=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://other/callback#token=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://user@auth/callback#token=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth:443/callback#token=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/other#token=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth#token=abc"))
    }

    @Test
    fun `rejects missing fragment, query-only token, missing key, blank token or malformed URI`() {
        assertNull(AuthCallbackParser.extractToken(null))
        assertNull(AuthCallbackParser.extractToken(""))
        assertNull(AuthCallbackParser.extractToken("not a valid uri :::"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/callback"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/callback?token=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/callback#code=abc"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/callback#token="))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/callback#token=%20%20"))
        assertNull(AuthCallbackParser.extractToken("calorietracker://auth/callback#token=%ZZ"))
    }
}
