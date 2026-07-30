package fi.aalto.cs.hanami.auth

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class FrontendSessionCipherTest {
    private val context = FrontendSessionCipherContext("a".repeat(64), 42, 1_000, 2_000)

    @Test
    fun `session context framing binds every field`() {
        val encodings =
            listOf(
                context,
                context.copy(digest = "b".repeat(64)),
                context.copy(userId = 43),
                context.copy(createdAtMillis = 1_001),
                context.copy(absoluteExpiresAtMillis = 2_001),
            ).map { Base64.getEncoder().encodeToString(it.bytes()) }

        assertEquals(encodings.size, encodings.toSet().size)
        assertTrue(context.bytes().contentEquals(context.copy().bytes()))
    }

    @Test
    fun `sessions encrypted with a previous key remain readable during rotation`() {
        val previous = ByteArray(32) { 1 }
        val encrypted = FrontendSessionCipher(mapOf("v1" to previous)).encrypt("token", "v1", context)
        val rotating = FrontendSessionCipher(mapOf("v1" to previous, "v2" to ByteArray(32) { 2 }))

        assertEquals("token", rotating.decrypt(encrypted, "v1", context))
        assertFails { rotating.decrypt(encrypted, "v2", context) }
        assertFails { rotating.decrypt(encrypted, "missing", context) }
    }

    @Test
    fun `ciphertext cannot move between session contexts`() {
        val cipher = FrontendSessionCipher(mapOf("v1" to ByteArray(32) { 1 }))
        val encrypted = cipher.encrypt("token", "v1", context)

        assertFails { cipher.decrypt(encrypted, "v1", context.copy(digest = "b".repeat(64))) }
        assertFails { cipher.decrypt(encrypted, "v1", context.copy(userId = 43)) }
        assertFails { cipher.decrypt(encrypted, "v1", context.copy(createdAtMillis = 1_001)) }
        assertFails { cipher.decrypt(encrypted, "v1", context.copy(absoluteExpiresAtMillis = 2_001)) }
        val tampered = Base64.getDecoder().decode(encrypted).also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFails { cipher.decrypt(Base64.getEncoder().encodeToString(tampered), "v1", context) }
    }
}
