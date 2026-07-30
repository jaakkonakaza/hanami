package fi.aalto.cs.hanami.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackendConfigTest {
    private val inMemoryEnvironment =
        mapOf(
            "ALLOW_IN_MEMORY_DATABASE" to "true",
            "FRONTEND_SESSION_ENCRYPTION_KEY" to "q83vASNFZ4mrze8BI0VniavN7wEjRWeJq83vASNFZ4k=",
            "FRONTEND_SERVICE_SECRET" to "test-frontend-service-secret-1234",
        )

    @Test
    fun `defaults are complete and manual grading is disabled`() {
        val config =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "APLUS_BASE_URL" to "",
                        "APLUS_URL" to "",
                    ),
            )

        assertEquals("https://plus.cs.aalto.fi/api/v2/", config.aplus.baseUrl.toString())
        assertEquals("https://plus.cs.aalto.fi", config.aplus.webUrl.toString())
        assertEquals(5_000, config.aplus.connectTimeoutMillis)
        assertEquals(60_000, config.aplus.socketTimeoutMillis)
        assertEquals(120_000, config.aplus.requestTimeoutMillis)
        assertEquals(25 * 1024 * 1024, config.aplus.maxResponseBodyBytes)
        assertEquals(100L * 1024 * 1024, config.aplus.maxPaginationBodyBytes)
        assertEquals(64L * 1024 * 1024, config.cache.authMaxBytes)
        assertEquals(64L * 1024 * 1024, config.cache.snapshotMaxBytes)
        assertEquals(256L * 1024 * 1024, config.cache.rosterMaxBytes)
        assertEquals(32L * 1024 * 1024, config.cache.studentDisplayMaxBytes)
        assertEquals(128L * 1024 * 1024, config.cache.progressMaxBytes)
        assertEquals(64L * 1024 * 1024, config.cache.metadataMaxBytesPerKind)
        assertEquals(10_000, config.cache.courseMaxEntriesPerKind)
        assertEquals(10_000, config.cache.availabilityMaxEntries)
        assertEquals(60_000, config.cache.progressFreshMillis)
        assertEquals(300_000, config.cache.progressMaxAgeMillis)
        assertEquals(8, config.cache.submissionLoadMaxActive)
        assertEquals(32, config.cache.submissionLoadMaxQueued)
        assertEquals(4, config.cache.submissionDownloadConcurrency)
        assertEquals(10_000, config.cache.gradingSubmissionMaxCount)
        assertEquals(10_000, config.templates.catalogFailureMaxEntries)
        assertEquals("v1", config.frontendSessions.activeEncryptionKeyVersion)
        assertEquals(7 * 86_400_000L, config.frontendSessions.studentIdleTimeoutMillis)
        assertEquals(90 * 86_400_000L, config.frontendSessions.studentAbsoluteTimeoutMillis)
        assertEquals(86_400_000L, config.frontendSessions.staffIdleTimeoutMillis)
        assertEquals(30 * 86_400_000L, config.frontendSessions.staffAbsoluteTimeoutMillis)
        assertEquals(1_000, config.codeQuestions.cleanupBatchSize)
        assertEquals(64L * 1024 * 1024, config.codeQuestions.cleanupBatchBytes)
        assertNull(config.manualGrading)
        assertNull(config.smtp)
        assertTrue(config.database.allowInMemory)
    }

    @Test
    fun `database mode must be selected explicitly`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment - "ALLOW_IN_MEMORY_DATABASE")
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                mapOf(
                    "POSTGRES_URL" to "jdbc:postgresql://db/hanami",
                    "POSTGRES_PASSWORD" to "strong-unique-database-password",
                    "ALLOW_IN_MEMORY_DATABASE" to "true",
                ) + frontendSecrets,
            )
        }

        val postgres =
            BackendConfig.fromEnvironment(
                mapOf(
                    "POSTGRES_URL" to "jdbc:postgresql://db/hanami",
                    "POSTGRES_PASSWORD" to "strong-unique-database-password",
                ) + frontendSecrets,
            )
        assertEquals(false, postgres.database.allowInMemory)
    }

    @Test
    fun `manual secrets must be paired and strong in UTF-8 bytes`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("MANUAL_GRADING_REGISTRATION_SECRET" to "x".repeat(32)))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "MANUAL_GRADING_REGISTRATION_SECRET" to "weak",
                        "MANUAL_GRADING_ENCRYPTION_KEY" to "x".repeat(32),
                    ),
            )
        }
        val config =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "MANUAL_GRADING_REGISTRATION_SECRET" to "x".repeat(32),
                        "MANUAL_GRADING_ENCRYPTION_KEY" to "y".repeat(32),
                        "MANUAL_GRADING_CALLBACK_ORIGINS" to "https://grader.example,http://plus:8000",
                    ),
            )
        assertEquals(2, config.manualGrading?.callbackOrigins?.size)
        assertEquals(listOf("y".repeat(32)), config.manualGrading?.encryptionKeys)
        assertEquals(180 * 86_400_000L, config.manualGrading?.capabilityLifetimeMillis)
    }

    @Test
    fun `retired encryption keys are ordered after the active key and validated the same way`() {
        val secrets =
            inMemoryEnvironment +
                mapOf(
                    "MANUAL_GRADING_REGISTRATION_SECRET" to "x".repeat(32),
                    "MANUAL_GRADING_ENCRYPTION_KEY" to "y".repeat(32),
                    "MANUAL_GRADING_CALLBACK_ORIGINS" to "https://grader.example",
                )
        val rejected =
            listOf(
                "z".repeat(31),
                "y".repeat(32),
                "x".repeat(32),
                "${"z".repeat(32)},${"z".repeat(32)}",
            )
        for (previous in rejected) {
            assertFailsWith<IllegalArgumentException>(previous) {
                BackendConfig.fromEnvironment(secrets + ("MANUAL_GRADING_PREVIOUS_ENCRYPTION_KEYS" to previous))
            }
        }

        val rotated =
            BackendConfig.fromEnvironment(
                secrets +
                    mapOf(
                        "MANUAL_GRADING_PREVIOUS_ENCRYPTION_KEYS" to "${"z".repeat(32)}, ${"w".repeat(40)}",
                        "MANUAL_GRADING_CAPABILITY_LIFETIME_DAYS" to "7",
                    ),
            )
        assertEquals(
            listOf("y".repeat(32), "z".repeat(32), "w".repeat(40)),
            rotated.manualGrading?.encryptionKeys,
        )
        assertEquals(7 * 86_400_000L, rotated.manualGrading?.capabilityLifetimeMillis)
    }

    @Test
    fun `invalid booleans numbers and partial smtp fail startup`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("SMTP_STARTTLS" to "yes"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("POSTGRES_POOL_SIZE" to "many"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("CODE_QUESTION_COURSE_FILE_BYTES" to "1024"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "SMTP_HOST" to "smtp.example",
                        "SMTP_USER" to "hanami",
                    ),
            )
        }
    }

    @Test
    fun `smtp credentials without starttls fail startup`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + smtpCredentials)
        }
    }

    @Test
    fun `smtp credentials pass with starttls or the insecure opt-in`() {
        val withStartTls =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment + smtpCredentials + ("SMTP_STARTTLS" to "true"),
            )
        assertEquals(true, withStartTls.smtp?.startTls)

        val optedIn =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment + smtpCredentials + ("ALLOW_INSECURE_SMTP_AUTH" to "true"),
            )
        assertEquals(false, optedIn.smtp?.startTls)
    }

    @Test
    fun `compose-shaped blank smtp settings keep email disabled`() {
        val composeSmtpEnvironment =
            mapOf(
                "SMTP_HOST" to "",
                "SMTP_PORT" to "",
                "SMTP_FROM" to "",
                "SMTP_USER" to "",
                "SMTP_PASSWORD" to "",
                "SMTP_STARTTLS" to "",
                "ALLOW_INSECURE_SMTP_AUTH" to "",
            )

        assertNull(BackendConfig.fromEnvironment(inMemoryEnvironment + composeSmtpEnvironment).smtp)

        val configured =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment + composeSmtpEnvironment + ("SMTP_HOST" to "smtp.example"),
            )
        assertEquals(25, configured.smtp?.port)
        assertEquals("hanami@localhost", configured.smtp?.from)
        assertEquals(false, configured.smtp?.startTls)
    }

    @Test
    fun `nonblank smtp companion setting still requires a host`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("SMTP_PORT" to "2525"))
        }
    }

    @Test
    fun `smtp sender must be one plain valid address`() {
        listOf(
            "not-an-address",
            "first@example.test,second@example.test",
            "Sender <sender@example.test>",
        ).forEach { sender ->
            assertFailsWith<IllegalArgumentException>(sender) {
                BackendConfig.fromEnvironment(
                    inMemoryEnvironment +
                        mapOf(
                            "SMTP_HOST" to "smtp.example",
                            "SMTP_FROM" to sender,
                        ),
                )
            }
        }
    }

    @Test
    fun `numeric environment values are read once`() {
        val environment =
            ReadCountingMap(
                inMemoryEnvironment +
                    mapOf(
                        "POSTGRES_POOL_SIZE" to "12",
                        "CODE_QUESTION_COURSE_FILE_BYTES" to "10485760",
                    ),
            )

        val config = BackendConfig.fromEnvironment(environment)

        assertEquals(12, config.database.poolSize)
        assertEquals(10_485_760L, config.codeQuestions.maxActiveFileBytesPerCourse)
        assertEquals(1, environment.readCount("POSTGRES_POOL_SIZE"))
        assertEquals(1, environment.readCount("CODE_QUESTION_COURSE_FILE_BYTES"))
    }

    @Test
    fun `urls and database credentials are validated`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("APLUS_BASE_URL" to "https://user:secret@plus.example/api/v2/"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("APLUS_BASE_URL" to "https://plus.example/api/v2"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("APLUS_URL" to "https://plus.example/course"))
        }

        val splitOrigin =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "APLUS_BASE_URL" to "http://plus:8000/api/v2/",
                        "APLUS_URL" to "http://localhost:8100/",
                    ),
            )
        assertEquals("http://localhost:8100", splitOrigin.aplus.webUrl.toString())
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                mapOf(
                    "POSTGRES_URL" to "jdbc:postgresql://db/hanami",
                    "POSTGRES_PASSWORD" to "postgres",
                ) + frontendSecrets,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                mapOf(
                    "POSTGRES_URL" to "jdbc:postgresql://db/hanami",
                    "POSTGRES_PASSWORD" to "short-password",
                ) + frontendSecrets,
            )
        }
    }

    @Test
    fun `callback allowlist entries must be origins`() {
        val secrets =
            inMemoryEnvironment +
                mapOf(
                    "MANUAL_GRADING_REGISTRATION_SECRET" to "x".repeat(32),
                    "MANUAL_GRADING_ENCRYPTION_KEY" to "y".repeat(32),
                )
        val invalidOrigins =
            listOf(
                "ftp://grader.example",
                "https://user@grader.example",
                "https://grader.example/path",
                "https://grader.example?q=x",
                "https://grader.example:99999",
            )
        for (origin in invalidOrigins) {
            assertFailsWith<IllegalArgumentException>(origin) {
                BackendConfig.fromEnvironment(secrets + ("MANUAL_GRADING_CALLBACK_ORIGINS" to origin))
            }
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(secrets)
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "MANUAL_GRADING_REGISTRATION_SECRET" to "x".repeat(32),
                        "MANUAL_GRADING_ENCRYPTION_KEY" to "x".repeat(32),
                    ),
            )
        }
    }

    @Test
    fun `frontend session secrets are required and bounded`() {
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(mapOf("ALLOW_IN_MEMORY_DATABASE" to "true"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("FRONTEND_SESSION_ENCRYPTION_KEY" to "eA=="))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("FRONTEND_SERVICE_SECRET" to "weak"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment + ("FRONTEND_SERVICE_SECRET" to ("x".repeat(16) + "\n" + "x".repeat(16))),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("FRONTEND_SERVICE_SECRET" to "界".repeat(16)))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    ("FRONTEND_SERVICE_SECRET" to inMemoryEnvironment.getValue("FRONTEND_SESSION_ENCRYPTION_KEY")),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    (
                        "FRONTEND_SERVICE_SECRET" to
                            inMemoryEnvironment.getValue("FRONTEND_SESSION_ENCRYPTION_KEY").trimEnd('=')
                    ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS" to
                            "v0=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
                        "FRONTEND_SERVICE_SECRET" to "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
                    ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(inMemoryEnvironment + ("FRONTEND_SESSION_STUDENT_IDLE_DAYS" to "31"))
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "FRONTEND_SESSION_STUDENT_IDLE_DAYS" to "1",
                        "FRONTEND_SESSION_STAFF_IDLE_DAYS" to "2",
                    ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    ("FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS" to "v0=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=,"),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    (
                        "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS" to
                            "v1=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=,v1=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI="
                    ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "FRONTEND_SESSION_STUDENT_ABSOLUTE_DAYS" to "7",
                        "FRONTEND_SESSION_STAFF_ABSOLUTE_DAYS" to "8",
                    ),
            )
        }
    }

    @Test
    fun `frontend session encryption keys support rotation`() {
        val config =
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    mapOf(
                        "FRONTEND_SESSION_KEY_VERSION" to "v2",
                        "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS" to
                            "v1=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
                    ),
            )

        assertEquals("v2", config.frontendSessions.activeEncryptionKeyVersion)
        assertEquals(setOf("v2", "v1"), config.frontendSessions.encryptionKeys.keys)
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    (
                        "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS" to
                            "v1=invalid"
                    ),
            )
        }
    }

    @Test
    fun `published development secrets fail startup unless explicitly allowed`() {
        val publishedDatabase =
            mapOf(
                "POSTGRES_URL" to "jdbc:postgresql://db/hanami",
                "POSTGRES_PASSWORD" to "test-course-database-password",
            ) + frontendSecrets
        assertFailsWith<IllegalArgumentException> { BackendConfig.fromEnvironment(publishedDatabase) }
        assertEquals(
            "test-course-database-password",
            BackendConfig
                .fromEnvironment(publishedDatabase + ("ALLOW_PUBLISHED_DEV_SECRETS" to "true"))
                .database.password,
        )

        val allZeroKey =
            inMemoryEnvironment + ("FRONTEND_SESSION_ENCRYPTION_KEY" to "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
        assertFailsWith<IllegalArgumentException> { BackendConfig.fromEnvironment(allZeroKey) }
        assertEquals(
            "v1",
            BackendConfig
                .fromEnvironment(allZeroKey + ("ALLOW_PUBLISHED_DEV_SECRETS" to "true"))
                .frontendSessions.activeEncryptionKeyVersion,
        )
        assertFailsWith<IllegalArgumentException> {
            BackendConfig.fromEnvironment(
                inMemoryEnvironment +
                    (
                        "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS" to
                            "v0=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
                    ),
            )
        }

        val publishedServiceSecret =
            inMemoryEnvironment + ("FRONTEND_SERVICE_SECRET" to "test-course-frontend-service-secret")
        assertFailsWith<IllegalArgumentException> { BackendConfig.fromEnvironment(publishedServiceSecret) }
        assertEquals(
            "test-course-frontend-service-secret",
            BackendConfig
                .fromEnvironment(publishedServiceSecret + ("ALLOW_PUBLISHED_DEV_SECRETS" to "true"))
                .frontendSessions.serviceSecret,
        )

        val publishedManualGrading =
            inMemoryEnvironment +
                mapOf(
                    "MANUAL_GRADING_REGISTRATION_SECRET" to "test-course-capability-registration-secret",
                    "MANUAL_GRADING_ENCRYPTION_KEY" to "x".repeat(32),
                    "MANUAL_GRADING_CALLBACK_ORIGINS" to "http://grader:8080",
                )
        assertFailsWith<IllegalArgumentException> { BackendConfig.fromEnvironment(publishedManualGrading) }
        val publishedManualKey =
            publishedManualGrading +
                mapOf(
                    "MANUAL_GRADING_REGISTRATION_SECRET" to "x".repeat(32),
                    "MANUAL_GRADING_ENCRYPTION_KEY" to "test-course-capability-encryption-key",
                )
        assertFailsWith<IllegalArgumentException> { BackendConfig.fromEnvironment(publishedManualKey) }
        assertEquals(
            listOf("test-course-capability-encryption-key"),
            BackendConfig
                .fromEnvironment(publishedManualKey + ("ALLOW_PUBLISHED_DEV_SECRETS" to "true"))
                .manualGrading
                ?.encryptionKeys,
        )
    }

    private val frontendSecrets = inMemoryEnvironment - "ALLOW_IN_MEMORY_DATABASE"

    private val smtpCredentials =
        mapOf(
            "SMTP_HOST" to "smtp.example",
            "SMTP_USER" to "hanami",
            "SMTP_PASSWORD" to "hanami-mail-password",
        )
}

private class ReadCountingMap(
    private val delegate: Map<String, String>,
) : Map<String, String> by delegate {
    private val reads = mutableMapOf<String, Int>()

    override operator fun get(key: String): String? {
        reads[key] = reads.getOrDefault(key, 0) + 1
        return delegate[key]
    }

    fun readCount(key: String): Int = reads.getOrDefault(key, 0)
}
