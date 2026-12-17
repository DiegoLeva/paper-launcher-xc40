package com.matteolobello.launcher.volvo.auth

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceTest {

    @Test
    fun challenge_matchesRfc7636Vector() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        )
    }

    @Test
    fun verifier_has64UnreservedCharacters() {
        repeat(20) {
            val v = Pkce.generateVerifier()
            assertEquals(64, v.length)
            assertTrue(v, v.matches(Regex("[A-Za-z0-9\\-._~]{64}")))
        }
        assertNotEquals(Pkce.generateVerifier(), Pkce.generateVerifier())
    }

    @Test
    fun state_is32BytesBase64UrlWithoutPadding() {
        val s = Pkce.generateState()
        assertEquals(43, s.length)
        assertTrue(s.matches(Regex("[A-Za-z0-9_-]+")))
    }

    @Test
    fun authorizationUrl_hasAllParametersEncoded() {
        val url = buildAuthorizationUrl(
            clientId = "vid-dc-test",
            redirectUri = "https://diegoleva.github.io/paper-launcher-xc40/callback/",
            scopes = "openid conve:lock location:read",
            state = "st4te",
            codeChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
        )
        assertTrue(url, url.startsWith("https://auth.volvocars.com/realms/volvocars/protocol/openid-connect/auth?"))
        // Spazi dello scope codificati come %20 (mai «+»), indirizzo di ritorno codificato.
        val scope = url.substringAfter("scope=").substringBefore('&')
        assertTrue(scope, scope.startsWith("openid%20conve"))
        assertTrue(scope, !scope.contains(' ') && !scope.contains('+'))
        val redirect = url.substringAfter("redirect_uri=").substringBefore('&')
        assertTrue(redirect, redirect.startsWith("https%3A%2F%2Fdiegoleva.github.io%2F"))

        val parsed = url.toHttpUrl()
        assertEquals("code", parsed.queryParameter("response_type"))
        assertEquals("vid-dc-test", parsed.queryParameter("client_id"))
        assertEquals("https://diegoleva.github.io/paper-launcher-xc40/callback/", parsed.queryParameter("redirect_uri"))
        assertEquals("openid conve:lock location:read", parsed.queryParameter("scope"))
        assertEquals("st4te", parsed.queryParameter("state"))
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", parsed.queryParameter("code_challenge"))
        assertEquals("S256", parsed.queryParameter("code_challenge_method"))
    }
}
