package com.matteolobello.launcher.volvo.auth

import com.matteolobello.launcher.volvo.FakeClock
import com.matteolobello.launcher.volvo.InMemoryStore
import com.matteolobello.launcher.volvo.testConfigStore
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Base64

class AuthManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var secure: InMemoryStore
    private lateinit var prefs: InMemoryStore
    private val clock = FakeClock()
    private lateinit var auth: AuthManager

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        secure = InMemoryStore()
        prefs = InMemoryStore()
        val tokenClient = TokenClient(OkHttpClient(), prefs, server.url("/token").toString())
        auth = AuthManager(secure, testConfigStore(), tokenClient, clock)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun tokenJson(access: String, refresh: String, expiresIn: Int = 300, refreshExpiresIn: Int = 15_552_000) =
        """{"access_token":"$access","refresh_token":"$refresh","expires_in":$expiresIn,
           "refresh_expires_in":$refreshExpiresIn,"token_type":"Bearer"}"""

    /** Esegue il login completo con un codice finto e restituisce lo state usato. */
    private suspend fun login(refreshExpiresIn: Int = 15_552_000) {
        val url = auth.startLogin().toHttpUrl()
        server.enqueue(MockResponse().setBody(tokenJson("A1", "R1", refreshExpiresIn = refreshExpiresIn)))
        auth.completeLogin(code = "the-code", state = url.queryParameter("state"))
    }

    @Test
    fun exchangeCode_sendsPkceVerifierAndBasicHeader() = runTest {
        val url = auth.startLogin().toHttpUrl()
        val challenge = url.queryParameter("code_challenge")!!
        server.enqueue(MockResponse().setBody(tokenJson("A1", "R1")))

        val tokens = auth.completeLogin(code = "the-code", state = url.queryParameter("state"))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        val expectedBasic = "Basic " + Base64.getEncoder().encodeToString("test-client:test-secret".toByteArray())
        assertEquals(expectedBasic, request.getHeader("Authorization"))
        val form = parseForm(request.body.readUtf8())
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("the-code", form["code"])
        assertEquals("https://example.test/callback/", form["redirect_uri"])
        assertEquals(challenge, Pkce.challenge(form["code_verifier"]!!))
        assertNull(form["client_secret"])

        assertEquals("A1", tokens.accessToken)
        assertEquals("R1", tokens.refreshToken)
        assertEquals(clock.now + 300_000, tokens.accessExpiresAtMillis)
        assertTrue(auth.state.value is AuthState.LoggedIn)
        assertFalse(tokens.isRememberMeMissing)
    }

    @Test
    fun invalidClient_retriesOnceWithCredentialsInBody() = runTest {
        val url = auth.startLogin().toHttpUrl()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid_client"}"""))
        server.enqueue(MockResponse().setBody(tokenJson("A1", "R1")))

        auth.completeLogin(code = "c", state = url.queryParameter("state"))

        val first = server.takeRequest()
        assertTrue(first.getHeader("Authorization")!!.startsWith("Basic "))
        val second = server.takeRequest()
        assertNull(second.getHeader("Authorization"))
        val form = parseForm(second.body.readUtf8())
        assertEquals("test-client", form["client_id"])
        assertEquals("test-secret", form["client_secret"])
        // La variante che funziona viene ricordata.
        assertEquals("BODY", prefs.map["token_client_auth_mode"])
    }

    @Test
    fun wrongState_isRejectedWithoutCallingVolvo() = runTest {
        auth.startLogin()
        try {
            auth.completeLogin(code = "c", state = "not-the-state")
            fail()
        } catch (e: AuthException.InvalidState) {
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun expiredPendingLogin_isRejected() = runTest {
        val url = auth.startLogin().toHttpUrl()
        clock.advance(AuthManager.PENDING_LOGIN_VALIDITY_MILLIS + 1)
        try {
            auth.completeLogin(code = "c", state = url.queryParameter("state"))
            fail()
        } catch (e: AuthException.InvalidState) {
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun refresh_rotatesRefreshToken() = runTest {
        login()
        server.takeRequest()
        clock.advance(300_000 - 59_000) // a meno di 60 s dalla scadenza: va rinnovato
        server.enqueue(MockResponse().setBody(tokenJson("A2", "R2")))

        assertEquals("A2", auth.accessToken())

        val form = parseForm(server.takeRequest().body.readUtf8())
        assertEquals("refresh_token", form["grant_type"])
        assertEquals("R1", form["refresh_token"])
        assertNull(form["code_verifier"])
        assertEquals("R2", auth.currentTokens()!!.refreshToken)

        // Token valido: nessuna nuova chiamata.
        assertEquals("A2", auth.accessToken())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun invalidGrant_marksSessionExpired() = runTest {
        login()
        server.takeRequest()
        clock.advance(400_000)
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant","error_description":"Token is not active"}"""))

        try {
            auth.accessToken()
            fail()
        } catch (e: AuthException.SessionExpired) {
            // atteso
        }
        assertEquals(AuthState.SessionExpired, auth.state.value)
        assertNull(auth.currentTokens())
        // La configurazione resta: dopo il logout si torna a «disconnesso».
        auth.logout()
        assertEquals(AuthState.LoggedOut, auth.state.value)
    }

    @Test
    fun shortSession_isFlaggedAsRememberMeMissing() = runTest {
        login(refreshExpiresIn = 43_200)
        assertTrue(auth.currentTokens()!!.isRememberMeMissing)
    }

    @Test
    fun reloginWarning_fromDay170() = runTest {
        login()
        val tokens = auth.currentTokens()!!
        assertFalse(tokens.isReloginSoon(clock.now + 169L * 24 * 3600 * 1000))
        assertTrue(tokens.isReloginSoon(clock.now + 170L * 24 * 3600 * 1000))
    }

    @Test
    fun oauthError_fromRedirect_isReported() = runTest {
        val url = auth.startLogin().toHttpUrl()
        try {
            auth.completeLogin(null, url.queryParameter("state"), "access_denied", "User cancelled")
            fail()
        } catch (e: AuthException.OAuth) {
            assertEquals("access_denied", e.error)
            assertEquals("User cancelled", e.message)
        }
    }

    private fun parseForm(body: String): Map<String, String> =
        body.split('&').filter { it.isNotEmpty() }.associate {
            val (k, v) = it.split('=', limit = 2)
            java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
        }
}
