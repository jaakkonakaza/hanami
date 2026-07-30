package fi.aalto.cs.hanami.adapter

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AdapterConfigTest {
    private val required =
        mapOf(
            "ADAPTER_APLUS_PUBLIC_KEY" to pem(aplusKeys),
            "ADAPTER_APLUS_ORIGINS" to APLUS_ORIGIN,
            "ADAPTER_BACKEND_URL" to "http://backend:8088",
            "ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET" to REGISTRATION_SECRET,
        )

    @Test
    fun `defaults follow the manual grading limits`() {
        val config = AdapterConfig.fromEnvironment(required)

        assertEquals(20L * 1024 * 1024, config.maxArchiveBytes)
        assertEquals(180L * 86_400_000, config.capabilityLifetimeMillis)
        assertEquals(5_000, config.connectTimeoutMillis)
        assertEquals(10_000, config.requestTimeoutMillis)
        assertEquals(10_000, config.socketTimeoutMillis)
        assertEquals(aplusKeys.public, config.aplusPublicKey)
        assertEquals(APLUS_UID, config.aplusUid)
        assertEquals(null, config.audience)
    }

    @Test
    fun `the intake budget stays under the A plus request timeout`() {
        val config = AdapterConfig.fromEnvironment(required)

        assertTrue(config.intakeBudgetMillis < APLUS_EXERCISE_HTTP_TIMEOUT_MILLIS)
    }

    @Test
    fun `the A plus origins are normalized and validated`() {
        val config =
            AdapterConfig.fromEnvironment(
                required + ("ADAPTER_APLUS_ORIGINS" to " https://Plus.Example , http://plus.example:8000 "),
            )

        assertEquals(setOf("https://plus.example:443", "http://plus.example:8000"), config.aplusOrigins)
        listOf("", "plus.example", "https://plus.example/api", "https://plus.example?x=1").forEach { candidate ->
            assertFailsWith<IllegalArgumentException>(candidate) {
                AdapterConfig.fromEnvironment(required + ("ADAPTER_APLUS_ORIGINS" to candidate))
            }
        }
    }

    @Test
    fun `every required variable is enforced`() {
        required.keys.forEach { name ->
            assertFailsWith<IllegalArgumentException>(name) { AdapterConfig.fromEnvironment(required - name) }
        }
    }

    @Test
    fun `a short registration secret is refused`() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                AdapterConfig.fromEnvironment(required + ("ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET" to "short"))
            }

        assertTrue(error.message.orEmpty().contains("32 UTF-8 bytes"))
    }

    @Test
    fun `the backend URL must be an HTTP origin`() {
        assertFailsWith<IllegalArgumentException> {
            AdapterConfig.fromEnvironment(required + ("ADAPTER_BACKEND_URL" to "ftp://backend"))
        }
        assertFailsWith<IllegalArgumentException> {
            AdapterConfig.fromEnvironment(required + ("ADAPTER_BACKEND_URL" to "http://backend:8088?token=x"))
        }
    }

    @Test
    fun `limits are validated`() {
        assertFailsWith<IllegalArgumentException> {
            AdapterConfig.fromEnvironment(required + ("ADAPTER_MAX_ARCHIVE_BYTES" to "16"))
        }
        assertFailsWith<IllegalArgumentException> {
            AdapterConfig.fromEnvironment(required + ("ADAPTER_CAPABILITY_LIFETIME_DAYS" to "0"))
        }
    }

    @Test
    fun `overrides are applied`() {
        val config =
            AdapterConfig.fromEnvironment(
                required +
                    mapOf(
                        "ADAPTER_MAX_ARCHIVE_BYTES" to "1048576",
                        "ADAPTER_CAPABILITY_LIFETIME_DAYS" to "7",
                        "ADAPTER_APLUS_UID" to "aplus-staging",
                        "ADAPTER_AUDIENCE" to "hanami-adapter",
                    ),
            )

        assertEquals(1_048_576, config.maxArchiveBytes)
        assertEquals(7L * 86_400_000, config.capabilityLifetimeMillis)
        assertEquals("aplus-staging", config.aplusUid)
        assertEquals("hanami-adapter", config.audience)
    }

    @Test
    fun `an invalid public key is refused with a pointer to the variable`() {
        val error =
            assertFailsWith<IllegalArgumentException> {
                AdapterConfig.fromEnvironment(required + ("ADAPTER_APLUS_PUBLIC_KEY" to "-----BEGIN RSA PUBLIC KEY-----"))
            }

        assertTrue(error.message.orEmpty().startsWith("ADAPTER_APLUS_PUBLIC_KEY"))
    }

    @Test
    fun `the secret never appears in the rendered configuration`() {
        val config = AdapterConfig.fromEnvironment(required)

        assertTrue(config.toString().contains(REDACTED))
        assertTrue(!config.toString().contains(REGISTRATION_SECRET))
    }
}
