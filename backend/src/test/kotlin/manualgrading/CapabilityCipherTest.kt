package fi.aalto.cs.hanami.manualgrading

import javax.crypto.AEADBadTagException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CapabilityCipherTest {
    private val context = "course:1\u0000submission:501".toByteArray()

    @Test
    fun `rotation reads capabilities written by the retired key and writes with the active key`() {
        val retiredCiphertext = CapabilityCipher.fromSecret(RETIRED_KEY).encrypt(CAPABILITY, context)
        val rotated = CapabilityCipher.fromSecrets(listOf(ACTIVE_KEY, RETIRED_KEY))

        assertEquals(CAPABILITY, rotated.decrypt(retiredCiphertext, context))

        val rotatedCiphertext = rotated.encrypt(CAPABILITY, context)
        assertEquals(
            CAPABILITY,
            CapabilityCipher.fromSecret(ACTIVE_KEY).decrypt(rotatedCiphertext, context),
            "new capabilities are encrypted with the first configured key",
        )
        assertFailsWith<ManualGradingEncryptionKeyException> {
            CapabilityCipher.fromSecret(RETIRED_KEY).decrypt(rotatedCiphertext, context)
        }
    }

    @Test
    fun `dropping a key refuses its capabilities instead of decrypting them`() {
        val retiredCiphertext = CapabilityCipher.fromSecret(RETIRED_KEY).encrypt(CAPABILITY, context)

        assertFailsWith<ManualGradingEncryptionKeyException> {
            CapabilityCipher.fromSecret(ACTIVE_KEY).decrypt(retiredCiphertext, context)
        }
    }

    @Test
    fun `every key is validated for length and distinctness`() {
        assertFailsWith<IllegalArgumentException> { CapabilityCipher.fromSecrets(emptyList()) }
        assertFailsWith<IllegalArgumentException>("the active key is too short") {
            CapabilityCipher.fromSecrets(listOf("short-manual-grading-key", RETIRED_KEY))
        }
        assertFailsWith<IllegalArgumentException>("a retired key is too short") {
            CapabilityCipher.fromSecrets(listOf(ACTIVE_KEY, "short-manual-grading-key"))
        }
        assertFailsWith<IllegalArgumentException>("keys must be distinct") {
            CapabilityCipher.fromSecrets(listOf(ACTIVE_KEY, RETIRED_KEY, ACTIVE_KEY))
        }
    }

    @Test
    fun `ciphertext stays bound to its registration context`() {
        val cipher = CapabilityCipher.fromSecrets(listOf(ACTIVE_KEY, RETIRED_KEY))
        val ciphertext = cipher.encrypt(CAPABILITY, context)

        assertFailsWith<AEADBadTagException> { cipher.decrypt(ciphertext, "course:2\u0000submission:502".toByteArray()) }
    }

    private companion object {
        const val ACTIVE_KEY = "manual-grading-active-encryption-key"
        const val RETIRED_KEY = "manual-grading-retired-encryption-key"
        const val CAPABILITY = "s501.x.secret-callback-hash"
    }
}
