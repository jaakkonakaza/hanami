package fi.aalto.cs.hanami.adapter

import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AplusJwtVerifierTest {
    private val verifier = AplusJwtVerifier(rsaPublicKey(pem(aplusKeys)), APLUS_UID, clock = fixedClock)

    @Test
    fun `a token signed by the configured A+ key is accepted`() {
        verifier.verify(bearer())
    }

    @Test
    fun `a token A plus signed for one of its users is rejected`() {
        val minted = signedToken(subject = "user:mallory", audience = "some-other-service", expiresAtSeconds = NOW_MILLIS / 1_000 + 300)

        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(minted)) }
    }

    @Test
    fun `a token issued by another party is rejected`() {
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(signedToken(issuer = "grader"))) }
    }

    @Test
    fun `a configured audience is enforced`() {
        val pinned = AplusJwtVerifier(rsaPublicKey(pem(aplusKeys)), APLUS_UID, "hanami-adapter", fixedClock)

        pinned.verify(bearer(signedToken(audience = "hanami-adapter")))
        assertFailsWith<JwtVerificationException> { pinned.verify(bearer(signedToken(audience = "unknown"))) }
    }

    @Test
    fun `the RSA family of signature algorithms is accepted`() {
        verifier.verify(bearer(signedToken(algorithm = "RS512", signatureAlgorithm = "SHA512withRSA")))
    }

    @Test
    fun `a missing header is rejected`() {
        assertFailsWith<JwtVerificationException> { verifier.verify(null) }
        assertFailsWith<JwtVerificationException> { verifier.verify("") }
        assertFailsWith<JwtVerificationException> { verifier.verify("Bearer ") }
        assertFailsWith<JwtVerificationException> { verifier.verify(signedToken()) }
    }

    @Test
    fun `a token signed by another key is rejected`() {
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(signedToken(key = otherKeys.private))) }
    }

    @Test
    fun `a tampered payload is rejected`() {
        val token = signedToken()
        val forged = token.split('.').toMutableList()
        forged[1] = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":99999999999}""".toByteArray())
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(forged.joinToString("."))) }
    }

    @Test
    fun `an unsigned token is rejected`() {
        val header = encodeSegment("""{"alg":"none","typ":"JWT"}""")
        val payload = encodeSegment("""{"exp":${NOW_MILLIS / 1_000 + 300}}""")
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer("$header.$payload.")) }
    }

    @Test
    fun `a symmetric signature over the public key is rejected`() {
        val header = encodeSegment("""{"alg":"HS256","typ":"JWT"}""")
        val payload = encodeSegment("""{"exp":${NOW_MILLIS / 1_000 + 300}}""")
        val mac =
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(aplusKeys.public.encoded, "HmacSHA256"))
                doFinal("$header.$payload".toByteArray(Charsets.US_ASCII))
            }
        val forged = "$header.$payload.${Base64.getUrlEncoder().withoutPadding().encodeToString(mac)}"
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(forged)) }
    }

    @Test
    fun `an expired token is rejected`() {
        val expired = signedToken(expiresAtSeconds = NOW_MILLIS / 1_000 - 120)
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(expired)) }
    }

    @Test
    fun `the lifetime-free token A plus actually sends is accepted`() {
        verifier.verify(bearer(signedToken(expiresAtSeconds = null, issuedAtSeconds = null)))
    }

    @Test
    fun `a token issued in the future is rejected`() {
        val early = signedToken(issuedAtSeconds = NOW_MILLIS / 1_000 + 600)
        assertFailsWith<JwtVerificationException> { verifier.verify(bearer(early)) }
    }

    @Test
    fun `garbage is rejected`() {
        assertFailsWith<JwtVerificationException> { verifier.verify("Bearer not-a-jwt") }
        assertFailsWith<JwtVerificationException> { verifier.verify("Bearer a.b.c") }
    }

    @Test
    fun `only SubjectPublicKeyInfo RSA keys are configurable`() {
        assertFailsWith<IllegalArgumentException> { rsaPublicKey("not a key") }
        assertFailsWith<IllegalArgumentException> {
            rsaPublicKey("-----BEGIN PUBLIC KEY-----\nnot-base64!\n-----END PUBLIC KEY-----")
        }
    }

    @Test
    fun `escaped newlines in the configured PEM are accepted`() {
        val escaped = pem(aplusKeys).replace("\n", "\\n")
        assertEquals(aplusKeys.public, rsaPublicKey(escaped))
    }

    private fun encodeSegment(value: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
}
