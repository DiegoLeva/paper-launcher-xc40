package com.matteolobello.launcher.volvo.auth

import com.matteolobello.launcher.volvo.VolvoConstants
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** PKCE (RFC 7636) con metodo S256. */
object Pkce {

    private const val VERIFIER_CHARS =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    const val VERIFIER_LENGTH = 64
    const val METHOD = "S256"

    fun generateVerifier(random: SecureRandom = SecureRandom()): String =
        buildString(VERIFIER_LENGTH) {
            repeat(VERIFIER_LENGTH) { append(VERIFIER_CHARS[random.nextInt(VERIFIER_CHARS.length)]) }
        }

    /** BASE64URL(SHA256(verifier)) senza padding. */
    fun challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64Url(digest)
    }

    /** 32 byte casuali in base64url. */
    fun generateState(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return base64Url(bytes)
    }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** URL di autorizzazione di Volvo ID (Keycloak). Gli spazi dello scope diventano %20. */
fun buildAuthorizationUrl(
    clientId: String,
    redirectUri: String,
    scopes: String,
    state: String,
    codeChallenge: String,
    authorizationEndpoint: String = VolvoConstants.AUTHORIZATION_URL,
): String = authorizationEndpoint.toHttpUrl().newBuilder()
    .addQueryParameter("response_type", "code")
    .addQueryParameter("client_id", clientId)
    .addQueryParameter("redirect_uri", redirectUri)
    .addQueryParameter("scope", scopes)
    .addQueryParameter("state", state)
    .addQueryParameter("code_challenge", codeChallenge)
    .addQueryParameter("code_challenge_method", Pkce.METHOD)
    .build()
    .toString()
