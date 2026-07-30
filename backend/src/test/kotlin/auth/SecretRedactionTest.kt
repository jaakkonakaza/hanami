package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.feedback.SmtpSettings
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecretRedactionTest {
    @Test
    fun `frontend session settings never render their keys or service secret`() {
        val key = ByteArray(32) { 0x42 }
        val settings =
            FrontendSessionSettings(
                activeEncryptionKeyVersion = "v1",
                encryptionKeys = mapOf("v1" to key),
                serviceSecret = "super-secret-frontend-service-value",
                studentIdleTimeoutMillis = 1,
                studentAbsoluteTimeoutMillis = 2,
                staffIdleTimeoutMillis = 1,
                staffAbsoluteTimeoutMillis = 2,
                lastUseWriteIntervalMillis = 1,
                cleanupIntervalMillis = 1,
                cleanupBatchSize = 1,
                maxActiveSessionsPerUser = 1,
                creationEnabled = true,
            )

        val rendered = settings.toString()
        assertFalse("super-secret-frontend-service-value" in rendered, rendered)
        assertFalse(Base64.getEncoder().encodeToString(key) in rendered, rendered)
        assertFalse(key.toString() in rendered, "even the array identity stays out: $rendered")
        assertTrue("activeEncryptionKeyVersion=v1" in rendered, rendered)
    }

    @Test
    fun `resolved frontend sessions never render their token`() {
        val session =
            ResolvedFrontendSession(
                token = "aplus-access-token-value",
                identity =
                    Identity(
                        userId = 7,
                        username = "student",
                        fullName = null,
                        email = null,
                        teacherCourses = emptySet(),
                        assistantCourses = emptySet(),
                        staffCourses = emptySet(),
                        enrolledCourses = emptySet(),
                    ),
            )

        val rendered = session.toString()
        assertFalse("aplus-access-token-value" in rendered, rendered)
        assertTrue("username=student" in rendered, rendered)
    }

    @Test
    fun `smtp settings never render their credentials`() {
        val settings =
            SmtpSettings(
                host = "smtp.example",
                port = 587,
                from = "hanami@example.test",
                user = "smtp-account-user",
                password = "smtp-account-password",
                startTls = true,
            )

        val rendered = settings.toString()
        assertFalse("smtp-account-user" in rendered, rendered)
        assertFalse("smtp-account-password" in rendered, rendered)
        assertTrue("host=smtp.example" in rendered, rendered)
    }
}
