package fi.aalto.cs.hanami.adapter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.time.Clock
import java.util.Base64

/** Signals that a request did not carry a signature the configured A+ instance could have produced. */
class JwtVerificationException(
    message: String,
) : RuntimeException(message)

/**
 * Verifies the aplus-auth RSA JWT that A+ sends in the `Authorization` header.
 *
 * Only RSA signatures are accepted: the algorithm is looked up in a fixed table and the key type is
 * fixed by configuration, so a token cannot select a different verification scheme.
 *
 * The signature alone does not identify the caller. A+ signs a token with the same instance key for
 * any logged-in user who asks its remote authenticator, and those tokens carry the requester as
 * `sub` (`user:<username>`). Requiring both `iss` and `sub` to be the A+ instance itself keeps the
 * adapter reachable only by A+'s own service requests, and [audience], when configured, narrows
 * that further to tokens A+ minted for this adapter.
 */
class AplusJwtVerifier(
    private val publicKey: RSAPublicKey,
    private val issuer: String,
    private val audience: String? = null,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun verify(authorizationHeader: String?) {
        val token = bearerToken(authorizationHeader)
        val segments = token.split('.')
        if (segments.size != 3) throw JwtVerificationException("bearer token is not a JWT")
        val signatureAlgorithm =
            SIGNATURE_ALGORITHMS[claims(segments[0], "header").string("alg")]
                ?: throw JwtVerificationException("unsupported JWT signature algorithm")
        verifySignature(signatureAlgorithm, "${segments[0]}.${segments[1]}", segments[2])
        val payload = claims(segments[1], "payload")
        verifyIdentity(payload)
        verifyLifetime(payload)
    }

    private fun verifyIdentity(payload: JsonObject) {
        if (payload.string("iss") != issuer) throw JwtVerificationException("JWT was not issued by the configured A+ instance")
        if (payload.string("sub") != issuer) throw JwtVerificationException("JWT subject is not the configured A+ instance")
        if (audience != null && payload.string("aud") != audience) {
            throw JwtVerificationException("JWT audience is not this adapter")
        }
    }

    private fun verifySignature(
        signatureAlgorithm: String,
        signedInput: String,
        encodedSignature: String,
    ) {
        val accepted =
            try {
                Signature.getInstance(signatureAlgorithm).run {
                    initVerify(publicKey)
                    update(signedInput.toByteArray(Charsets.US_ASCII))
                    verify(decodeSegment(encodedSignature, "signature"))
                }
            } catch (error: GeneralSecurityException) {
                throw JwtVerificationException("JWT signature could not be verified: ${error::class.simpleName}")
            }
        if (!accepted) throw JwtVerificationException("JWT signature does not match the configured A+ public key")
    }

    // aplus-auth omits exp, iat, and nbf from the tokens A+ signs for exercise-service requests
    // (Payload() leaves them unset and Payload.to_dict drops what is None), so a missing lifetime
    // claim cannot be treated as a forgery. Whatever is present is still enforced.
    private fun verifyLifetime(payload: JsonObject) {
        val nowSeconds = clock.millis() / 1_000
        payload.long("exp")?.let { expiresAt ->
            if (expiresAt + CLOCK_SKEW_SECONDS < nowSeconds) throw JwtVerificationException("JWT has expired")
        }
        payload.long("nbf")?.let { notBefore ->
            if (notBefore - CLOCK_SKEW_SECONDS > nowSeconds) throw JwtVerificationException("JWT is not valid yet")
        }
        payload.long("iat")?.let { issuedAt ->
            if (issuedAt - CLOCK_SKEW_SECONDS > nowSeconds) throw JwtVerificationException("JWT was issued in the future")
        }
    }

    private fun bearerToken(authorizationHeader: String?): String {
        val header = authorizationHeader?.trim().orEmpty()
        if (!header.startsWith(BEARER_PREFIX, ignoreCase = true)) {
            throw JwtVerificationException("request has no bearer token")
        }
        return header.substring(BEARER_PREFIX.length).trim().also {
            if (it.isEmpty()) throw JwtVerificationException("request has no bearer token")
        }
    }

    private fun claims(
        segment: String,
        part: String,
    ): JsonObject =
        runCatching { json.decodeFromString<JsonObject>(decodeSegment(segment, part).decodeToString()) }
            .getOrElse { throw JwtVerificationException("JWT $part is not a JSON object") }

    private fun decodeSegment(
        segment: String,
        part: String,
    ): ByteArray =
        runCatching { Base64.getUrlDecoder().decode(segment) }
            .getOrElse { throw JwtVerificationException("JWT $part is not base64url") }

    private fun JsonObject.string(name: String): String? = this[name]?.runCatching { jsonPrimitive.content }?.getOrNull()

    private fun JsonObject.long(name: String): Long? = this[name]?.runCatching { jsonPrimitive.longOrNull }?.getOrNull()

    private companion object {
        const val BEARER_PREFIX = "Bearer "
        const val CLOCK_SKEW_SECONDS = 60L
        val SIGNATURE_ALGORITHMS =
            mapOf(
                "RS256" to "SHA256withRSA",
                "RS384" to "SHA384withRSA",
                "RS512" to "SHA512withRSA",
            )
        val json = Json { ignoreUnknownKeys = true }
    }
}

/**
 * Parses an RSA public key in PEM `SubjectPublicKeyInfo` form.
 *
 * Environments commonly carry PEM keys with escaped newlines, so both forms are accepted.
 */
fun rsaPublicKey(pem: String): RSAPublicKey {
    val normalized = pem.replace("\\n", "\n")
    require(normalized.contains(PEM_HEADER) && normalized.contains(PEM_FOOTER)) {
        "expected a $PEM_HEADER block"
    }
    val body = normalized.substringAfter(PEM_HEADER).substringBefore(PEM_FOOTER)
    val encoded =
        runCatching { Base64.getMimeDecoder().decode(body) }
            .getOrElse { throw IllegalArgumentException("PEM body is not base64", it) }
    val key =
        runCatching { KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(encoded)) }
            .getOrElse { throw IllegalArgumentException("PEM body is not a SubjectPublicKeyInfo RSA key", it) }
    require(key is RSAPublicKey) { "PEM body is not an RSA key" }
    require(key.modulus.bitLength() >= MIN_RSA_KEY_BITS) { "RSA key must be at least $MIN_RSA_KEY_BITS bits" }
    return key
}

private const val PEM_HEADER = "-----BEGIN PUBLIC KEY-----"
private const val PEM_FOOTER = "-----END PUBLIC KEY-----"
private const val MIN_RSA_KEY_BITS = 2048
