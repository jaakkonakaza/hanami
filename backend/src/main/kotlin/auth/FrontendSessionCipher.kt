package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.encoding.LengthPrefixedFields
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal class FrontendSessionCipher(
    keys: Map<String, ByteArray>,
    private val random: SecureRandom = SecureRandom(),
) {
    private val keys = keys.mapValues { (_, key) -> SecretKeySpec(key.copyOf(), "AES") }

    init {
        require(keys.isNotEmpty()) { "At least one frontend session encryption key is required" }
        require(keys.values.all { it.size == 32 }) { "Frontend session encryption keys must contain exactly 32 bytes" }
    }

    fun encrypt(
        token: String,
        keyVersion: String,
        context: FrontendSessionCipherContext,
    ): String {
        val key = requireNotNull(keys[keyVersion]) { "Unknown frontend session encryption key version" }
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(context.bytes())
        return Base64.getEncoder().encodeToString(nonce + cipher.doFinal(token.toByteArray(StandardCharsets.UTF_8)))
    }

    fun decrypt(
        encryptedToken: String,
        keyVersion: String,
        context: FrontendSessionCipherContext,
    ): String {
        val key = requireNotNull(keys[keyVersion]) { "Unknown frontend session encryption key version" }
        val encoded = Base64.getDecoder().decode(encryptedToken)
        require(encoded.size > NONCE_BYTES) { "Invalid encrypted frontend session token" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, encoded.copyOfRange(0, NONCE_BYTES)))
        cipher.updateAAD(context.bytes())
        return cipher.doFinal(encoded.copyOfRange(NONCE_BYTES, encoded.size)).toString(StandardCharsets.UTF_8)
    }

    private companion object {
        const val NONCE_BYTES = 12
        const val TAG_BITS = 128
    }
}

internal data class FrontendSessionCipherContext(
    val digest: String,
    val userId: Long,
    val createdAtMillis: Long,
    val absoluteExpiresAtMillis: Long,
) {
    fun bytes(): ByteArray =
        LengthPrefixedFields.encode(
            FRONTEND_SESSION_CIPHER_AAD_DOMAIN,
            LengthPrefixedFields.utf8(digest),
            LengthPrefixedFields.long(userId),
            LengthPrefixedFields.long(createdAtMillis),
            LengthPrefixedFields.long(absoluteExpiresAtMillis),
        )
}

private const val FRONTEND_SESSION_CIPHER_AAD_DOMAIN = "frontend-session-cipher-aad/v1"
