package fi.aalto.cs.hanami.manualgrading

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts manual-grading capabilities under an ordered set of keys.
 *
 * The first key encrypts new capabilities and every configured key still decrypts, so a rotation
 * leaves outstanding callbacks usable until they drain. Each ciphertext carries the identifier of
 * the key that produced it, so a capability whose key has been retired fails with a configuration
 * error rather than an indistinguishable decryption failure.
 */
class CapabilityCipher private constructor(
    private val keys: Map<String, SecretKeySpec>,
    private val activeKeyId: String,
) {
    private val random = SecureRandom()

    fun encrypt(
        value: String,
        context: ByteArray,
    ): String {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keys.getValue(activeKeyId), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(context)
        val envelope = activeKeyId.toByteArray(Charsets.US_ASCII) + nonce + cipher.doFinal(value.toByteArray())
        return Base64.getEncoder().encodeToString(envelope)
    }

    fun decrypt(
        value: String,
        context: ByteArray,
    ): String {
        val encoded = Base64.getDecoder().decode(value)
        require(encoded.size > KEY_ID_CHARS + NONCE_BYTES) { "invalid encrypted manual grading capability" }
        val keyId = encoded.copyOfRange(0, KEY_ID_CHARS).toString(Charsets.US_ASCII)
        val key =
            keys[keyId]
                ?: throw ManualGradingEncryptionKeyException(
                    "manual grading capability was encrypted with key $keyId, which is no longer configured",
                )
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val nonce = encoded.copyOfRange(KEY_ID_CHARS, KEY_ID_CHARS + NONCE_BYTES)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(context)
        return cipher.doFinal(encoded.copyOfRange(KEY_ID_CHARS + NONCE_BYTES, encoded.size)).decodeToString()
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_ID_CHARS = 8
        private const val MINIMUM_KEY_BYTES = 32
        private val KEY_ID_DOMAIN = "hanami-manual-grading-capability-key".toByteArray()

        fun fromSecret(secret: String): CapabilityCipher = fromSecrets(listOf(secret))

        /** Builds a cipher whose first secret encrypts and whose remaining secrets only decrypt. */
        fun fromSecrets(secrets: List<String>): CapabilityCipher {
            require(secrets.isNotEmpty()) { "at least one manual grading encryption key is required" }
            val keys = LinkedHashMap<String, SecretKeySpec>(secrets.size)
            secrets.forEach { secret ->
                require(secret.toByteArray().size >= MINIMUM_KEY_BYTES) {
                    "every manual grading encryption key must contain at least 32 UTF-8 bytes"
                }
                val material = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray())
                val id = keyId(material)
                require(id !in keys) { "manual grading encryption keys must be distinct" }
                keys[id] = SecretKeySpec(material, "AES")
            }
            return CapabilityCipher(keys, keys.keys.first())
        }

        private fun keyId(material: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(KEY_ID_DOMAIN)
            return HexFormat.of().formatHex(digest.digest(material).copyOfRange(0, KEY_ID_CHARS / 2))
        }
    }
}
