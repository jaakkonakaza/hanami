package fi.aalto.cs.hanami.app

import fi.aalto.cs.hanami.auth.FrontendSessionSettings
import fi.aalto.cs.hanami.codequestions.CodeQuestionSettings
import fi.aalto.cs.hanami.feedback.SmtpSettings
import fi.aalto.cs.hanami.manualgrading.ManualGradingSettings
import fi.aalto.cs.hanami.persistence.DatabaseSettings
import jakarta.mail.internet.InternetAddress
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

data class BackendConfig(
    val aplus: AplusSettings,
    val database: DatabaseSettings,
    val cache: CacheSettings,
    val smtp: SmtpSettings?,
    val templates: TemplateSettings,
    val manualGrading: ManualGradingSettings?,
    val outboundResources: OutboundResourceSettings,
    val frontendSessions: FrontendSessionSettings,
    val codeQuestions: CodeQuestionSettings = CodeQuestionSettings(),
) {
    data class AplusSettings(
        val baseUrl: URI,
        val webUrl: URI,
        val connectTimeoutMillis: Long,
        val socketTimeoutMillis: Long,
        val requestTimeoutMillis: Long,
        val maxRedirects: Int,
        val maxErrorBodyBytes: Int,
        val maxResponseBodyBytes: Int,
        val maxPaginationBodyBytes: Long,
        val exerciseFormConcurrency: Int,
        val ltiMenuLabel: String,
    )

    data class CacheSettings(
        val authFreshMillis: Long,
        val authMaxAgeMillis: Long,
        val authNegativeTtlMillis: Long,
        val authMaxEntries: Int,
        val authMaxBytes: Long,
        val snapshotFreshMillis: Long,
        val snapshotMaxAgeMillis: Long,
        val snapshotMaxBytes: Long,
        val rosterFreshMillis: Long,
        val rosterMaxAgeMillis: Long,
        val rosterMaxBytes: Long,
        val studentDisplayMaxBytes: Long,
        val progressFreshMillis: Long,
        val progressMaxAgeMillis: Long,
        val progressMaxBytes: Long,
        val metadataFreshMillis: Long,
        val metadataMaxAgeMillis: Long,
        val metadataMaxBytesPerKind: Long,
        val courseMaxEntriesPerKind: Int,
        val availabilityFreshMillis: Long,
        val availabilityMaxAgeMillis: Long,
        val availabilityFailureTtlMillis: Long,
        val availabilityMaxEntries: Int,
        val submissionFileBytes: Long,
        val submissionFileEntryBytes: Long,
        val submissionFileTtlMillis: Long,
        val activeGradingFreshMillis: Long,
        val activeGradingMaxAgeMillis: Long,
        val gradingSubmissionMaxCount: Int,
        val submissionLoadMaxActive: Int,
        val submissionLoadMaxQueued: Int,
        val submissionDownloadConcurrency: Int,
    )

    data class TemplateSettings(
        val catalogFreshMillis: Long,
        val catalogMaxAgeMillis: Long,
        val catalogFailureMaxEntries: Int,
        val downloadTimeoutMillis: Long,
        val failureTtlMillis: Long,
    )

    data class OutboundResourceSettings(
        val allowPrivateCourseConfigUrls: Boolean,
    )

    companion object {
        private val weakDatabasePasswords =
            setOf("", "hanami", "postgres", "password", "changeme", "change-me", "admin", "root", PUBLISHED_DEV_DATABASE_PASSWORD)

        fun fromEnvironment(environment: Map<String, String> = System.getenv()): BackendConfig {
            val env = EnvironmentReader(environment)
            val allowPublishedDevSecrets = env.boolean("ALLOW_PUBLISHED_DEV_SECRETS", false)
            return BackendConfig(
                aplus = parseAplus(env),
                database = parseDatabase(env, allowPublishedDevSecrets),
                cache = cacheSettings(),
                smtp = parseSmtp(env),
                templates = templateSettings(),
                manualGrading = parseManualGrading(env, allowPublishedDevSecrets),
                outboundResources = parseOutboundResources(env),
                frontendSessions = parseFrontendSessions(env, allowPublishedDevSecrets),
                codeQuestions = parseCodeQuestions(env),
            )
        }

        private fun parseCodeQuestions(env: EnvironmentReader): CodeQuestionSettings =
            CodeQuestionSettings(
                maxActiveFileBytesPerCourse =
                    env.long(
                        "CODE_QUESTION_COURSE_FILE_BYTES",
                        5L * 1024 * 1024 * 1024,
                        2L * 1024 * 1024..1L * 1024 * 1024 * 1024 * 1024,
                    ),
                maxActiveQuestionBytesPerCourse = 512L * 1024 * 1024,
                maxActiveRequestsPerCourse = 50_000,
                maxUploadedBytesPerStudentHour = 20L * 1024 * 1024,
                maxUploadsPerStudentHour = 30,
                cleanupIntervalMillis = 300_000L,
                cleanupBatchSize = 1_000,
                cleanupBatchBytes = 64L * 1024 * 1024,
            )

        private fun parseAplus(env: EnvironmentReader): AplusSettings {
            val aplusBase = env.httpUri("APLUS_BASE_URL", "https://plus.cs.aalto.fi/api/v2/")
            require(aplusBase.userInfo == null && aplusBase.query == null && aplusBase.fragment == null) {
                "APLUS_BASE_URL must not contain user info, a query, or a fragment"
            }
            require(aplusBase.path.endsWith('/')) { "APLUS_BASE_URL must end with /" }
            val defaultWebUrl = URI(aplusBase.scheme, null, aplusBase.host, aplusBase.port, null, null, null)
            val configuredWebUrl = env.httpUri("APLUS_URL", defaultWebUrl.toString())
            require(
                configuredWebUrl.userInfo == null &&
                    configuredWebUrl.query == null &&
                    configuredWebUrl.fragment == null &&
                    (configuredWebUrl.path.isNullOrEmpty() || configuredWebUrl.path == "/"),
            ) { "APLUS_URL must be an HTTP(S) origin" }
            val webUrl =
                URI(
                    configuredWebUrl.scheme,
                    null,
                    configuredWebUrl.host,
                    configuredWebUrl.port,
                    null,
                    null,
                    null,
                )
            return AplusSettings(
                baseUrl = aplusBase,
                webUrl = webUrl,
                connectTimeoutMillis = 5_000L,
                socketTimeoutMillis = 60_000L,
                requestTimeoutMillis = 120_000L,
                maxRedirects = 3,
                maxErrorBodyBytes = 4_096,
                maxResponseBodyBytes = 25 * 1024 * 1024,
                maxPaginationBodyBytes = 100L * 1024 * 1024,
                exerciseFormConcurrency = 16,
                ltiMenuLabel = "Hanami",
            )
        }

        private fun parseDatabase(
            env: EnvironmentReader,
            allowPublishedDevSecrets: Boolean,
        ): DatabaseSettings {
            val databaseUrl = env.optional("POSTGRES_URL")
            val allowInMemoryDatabase = env.boolean("ALLOW_IN_MEMORY_DATABASE", false)
            require(databaseUrl != null || allowInMemoryDatabase) {
                "POSTGRES_URL is required unless ALLOW_IN_MEMORY_DATABASE=true"
            }
            require(databaseUrl == null || !allowInMemoryDatabase) {
                "ALLOW_IN_MEMORY_DATABASE must be unset when POSTGRES_URL is configured"
            }
            val databasePassword = env.value("POSTGRES_PASSWORD", "")
            if (databaseUrl != null) {
                val deniedPasswords =
                    if (allowPublishedDevSecrets) {
                        weakDatabasePasswords - PUBLISHED_DEV_DATABASE_PASSWORD
                    } else {
                        weakDatabasePasswords
                    }
                require(
                    databasePassword.toByteArray().size >= 16 &&
                        databasePassword.trim().lowercase() !in deniedPasswords,
                ) {
                    "POSTGRES_PASSWORD must contain at least 16 UTF-8 bytes and must not be a well-known password"
                }
            }
            return DatabaseSettings(
                jdbcUrl = databaseUrl,
                user = env.value("POSTGRES_USER", ""),
                password = databasePassword,
                poolSize = env.int("POSTGRES_POOL_SIZE", 10, 1..100),
                allowInMemory = allowInMemoryDatabase,
            )
        }

        /** Fixed sizing for internal caches; the fresh and maximum ages keep fresh <= max by construction. */
        private fun cacheSettings(): CacheSettings =
            CacheSettings(
                authFreshMillis = 300_000L,
                authMaxAgeMillis = 900_000L,
                authNegativeTtlMillis = 30_000L,
                authMaxEntries = 10_000,
                authMaxBytes = 64L * 1024 * 1024,
                snapshotFreshMillis = 21_600_000L,
                snapshotMaxAgeMillis = 86_400_000L,
                snapshotMaxBytes = 64L * 1024 * 1024,
                rosterFreshMillis = 900_000L,
                rosterMaxAgeMillis = 3_600_000L,
                rosterMaxBytes = 256L * 1024 * 1024,
                studentDisplayMaxBytes = 32L * 1024 * 1024,
                progressFreshMillis = 60_000L,
                progressMaxAgeMillis = 300_000L,
                progressMaxBytes = 128L * 1024 * 1024,
                metadataFreshMillis = 3_600_000L,
                metadataMaxAgeMillis = 86_400_000L,
                metadataMaxBytesPerKind = 64L * 1024 * 1024,
                courseMaxEntriesPerKind = 10_000,
                availabilityFreshMillis = 900_000L,
                availabilityMaxAgeMillis = 3_600_000L,
                availabilityFailureTtlMillis = 15_000L,
                availabilityMaxEntries = 10_000,
                submissionFileBytes = 256L * 1024 * 1024,
                submissionFileEntryBytes = 2L * 1024 * 1024,
                submissionFileTtlMillis = 86_400_000L,
                activeGradingFreshMillis = 10_000L,
                activeGradingMaxAgeMillis = 30_000L,
                gradingSubmissionMaxCount = 10_000,
                submissionLoadMaxActive = 8,
                submissionLoadMaxQueued = 32,
                submissionDownloadConcurrency = 4,
            )

        private fun parseSmtp(env: EnvironmentReader): SmtpSettings? {
            val smtpHost = env.optional("SMTP_HOST")
            val smtpUser = env.optional("SMTP_USER")
            val smtpPassword = env.optional("SMTP_PASSWORD")
            val smtpConfigured =
                env.containsAnyValue("SMTP_PORT", "SMTP_FROM", "SMTP_USER", "SMTP_PASSWORD", "SMTP_STARTTLS")
            require(smtpHost != null || !smtpConfigured) { "SMTP_HOST is required when SMTP settings are configured" }
            require((smtpUser == null) == (smtpPassword == null)) {
                "SMTP_USER and SMTP_PASSWORD must be configured together"
            }
            val startTls = env.boolean("SMTP_STARTTLS", false)
            val allowInsecureAuth = env.boolean("ALLOW_INSECURE_SMTP_AUTH", false)
            require(smtpUser == null || startTls || allowInsecureAuth) {
                "SMTP_STARTTLS=true is required when SMTP credentials are configured unless ALLOW_INSECURE_SMTP_AUTH=true"
            }
            return smtpHost?.let {
                SmtpSettings(
                    host = it,
                    port = env.int("SMTP_PORT", 25, 1..65_535),
                    from = (env.optional("SMTP_FROM") ?: "hanami@localhost").also(::requireMailAddress),
                    user = smtpUser,
                    password = smtpPassword,
                    startTls = startTls,
                )
            }
        }

        private fun templateSettings(): TemplateSettings =
            TemplateSettings(
                catalogFreshMillis = 21_600_000L,
                catalogMaxAgeMillis = 86_400_000L,
                catalogFailureMaxEntries = 10_000,
                downloadTimeoutMillis = 30_000L,
                failureTtlMillis = 300_000L,
            )

        private fun parseOutboundResources(env: EnvironmentReader): OutboundResourceSettings =
            OutboundResourceSettings(
                allowPrivateCourseConfigUrls = env.boolean("ALLOW_PRIVATE_COURSE_CONFIG_URL", false),
            )
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

private const val PUBLISHED_DEV_DATABASE_PASSWORD = "test-course-database-password"

private val publishedDevSecrets =
    setOf(
        "test-course-frontend-service-secret",
        "test-course-capability-registration-secret",
        "test-course-capability-encryption-key",
    )

private fun requireUnpublishedSecret(
    name: String,
    value: String,
    allowPublishedDevSecrets: Boolean,
) {
    require(allowPublishedDevSecrets || value !in publishedDevSecrets) {
        "$name must not use a published development value unless ALLOW_PUBLISHED_DEV_SECRETS=true"
    }
}

private fun parseManualGrading(
    env: EnvironmentReader,
    allowPublishedDevSecrets: Boolean,
): ManualGradingSettings? {
    val registrationSecret = env.optional("MANUAL_GRADING_REGISTRATION_SECRET")
    val encryptionKey = env.optional("MANUAL_GRADING_ENCRYPTION_KEY")
    require((registrationSecret == null) == (encryptionKey == null)) {
        "MANUAL_GRADING_REGISTRATION_SECRET and MANUAL_GRADING_ENCRYPTION_KEY must be configured together"
    }
    return registrationSecret?.let { secret ->
        require(secret.toByteArray().size >= 32) {
            "MANUAL_GRADING_REGISTRATION_SECRET must contain at least 32 UTF-8 bytes"
        }
        requireUnpublishedSecret("MANUAL_GRADING_REGISTRATION_SECRET", secret, allowPublishedDevSecrets)
        val key = requireNotNull(encryptionKey)
        require(key.toByteArray().size >= 32) {
            "MANUAL_GRADING_ENCRYPTION_KEY must contain at least 32 UTF-8 bytes"
        }
        requireUnpublishedSecret("MANUAL_GRADING_ENCRYPTION_KEY", key, allowPublishedDevSecrets)
        val retiredKeys =
            env
                .optional("MANUAL_GRADING_PREVIOUS_ENCRYPTION_KEYS")
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                .orEmpty()
        require(retiredKeys.all { it.toByteArray().size >= 32 }) {
            "MANUAL_GRADING_PREVIOUS_ENCRYPTION_KEYS entries must contain at least 32 UTF-8 bytes"
        }
        val encryptionKeys = listOf(key) + retiredKeys
        require(encryptionKeys.distinct().size == encryptionKeys.size) {
            "MANUAL_GRADING_ENCRYPTION_KEY and MANUAL_GRADING_PREVIOUS_ENCRYPTION_KEYS must be distinct"
        }
        require(encryptionKeys.none { MessageDigest.isEqual(secret.toByteArray(), it.toByteArray()) }) {
            "MANUAL_GRADING_REGISTRATION_SECRET must be distinct from every manual grading encryption key"
        }
        val origins =
            requireNotNull(env.optional("MANUAL_GRADING_CALLBACK_ORIGINS")) {
                "MANUAL_GRADING_CALLBACK_ORIGINS is required when manual grading is enabled"
            }.split(',')
                .map(String::trim)
                .filter(String::isNotEmpty)
                .mapTo(linkedSetOf(), ::requireOrigin)
        require(origins.isNotEmpty()) { "MANUAL_GRADING_CALLBACK_ORIGINS must not be empty" }
        ManualGradingSettings(
            registrationSecret = secret,
            encryptionKeys = encryptionKeys,
            callbackOrigins = origins,
            connectTimeoutMillis = 5_000L,
            requestTimeoutMillis = 30_000L,
            socketTimeoutMillis = 30_000L,
            maxErrorBodyBytes = 4_096,
            completedRetentionMillis =
                env.long("MANUAL_GRADING_COMPLETED_RETENTION_DAYS", 90L, 1L..3650L) * MILLIS_PER_DAY,
            capabilityLifetimeMillis =
                env.long("MANUAL_GRADING_CAPABILITY_LIFETIME_DAYS", 180L, 1L..365L) * MILLIS_PER_DAY,
        )
    }
}

private fun parseFrontendSessions(
    env: EnvironmentReader,
    allowPublishedDevSecrets: Boolean,
): FrontendSessionSettings {
    val activeKeyVersion = requireFrontendSessionKeyVersion(env.value("FRONTEND_SESSION_KEY_VERSION", "v1"))
    val encryptionKeys = linkedMapOf(activeKeyVersion to decodeFrontendSessionKey("FRONTEND_SESSION_ENCRYPTION_KEY", env.required("FRONTEND_SESSION_ENCRYPTION_KEY")))
    env
        .optional("FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS")
        ?.split(',')
        ?.map(String::trim)
        ?.also { entries ->
            require(entries.none(String::isEmpty)) {
                "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS must not contain empty entries"
            }
        }?.forEach { entry ->
            val separator = entry.indexOf('=')
            require(separator > 0 && separator < entry.lastIndex) {
                "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS must contain version=base64 entries"
            }
            val version = requireFrontendSessionKeyVersion(entry.substring(0, separator).trim())
            require(version !in encryptionKeys) { "Frontend session encryption key versions must be unique" }
            encryptionKeys[version] =
                decodeFrontendSessionKey(
                    "FRONTEND_SESSION_PREVIOUS_ENCRYPTION_KEYS",
                    entry.substring(separator + 1).trim(),
                )
        }
    require(allowPublishedDevSecrets || encryptionKeys.values.none { key -> key.all { it == 0.toByte() } }) {
        "Frontend session encryption keys must not be all zero bytes unless ALLOW_PUBLISHED_DEV_SECRETS=true"
    }
    val serviceSecret = env.required("FRONTEND_SERVICE_SECRET")
    require(serviceSecret.toByteArray().size >= 32) {
        "FRONTEND_SERVICE_SECRET must contain at least 32 UTF-8 bytes"
    }
    requireUnpublishedSecret("FRONTEND_SERVICE_SECRET", serviceSecret, allowPublishedDevSecrets)
    require(serviceSecret.all { it.code in 0x21..0x7e }) {
        "FRONTEND_SERVICE_SECRET must contain only visible ASCII characters"
    }
    val serviceSecretBytes = serviceSecret.toByteArray()
    val decodedServiceSecret = runCatching { Base64.getDecoder().decode(serviceSecret) }.getOrNull()
    require(
        encryptionKeys.values.none { key ->
            MessageDigest.isEqual(serviceSecretBytes, key) ||
                MessageDigest.isEqual(serviceSecretBytes, Base64.getEncoder().encode(key)) ||
                (decodedServiceSecret != null && MessageDigest.isEqual(decodedServiceSecret, key))
        },
    ) { "FRONTEND_SERVICE_SECRET must be distinct from every frontend session encryption key" }
    val studentIdleTimeout = env.int("FRONTEND_SESSION_STUDENT_IDLE_DAYS", 7, 1..30) * MILLIS_PER_DAY
    val studentAbsoluteTimeout = env.int("FRONTEND_SESSION_STUDENT_ABSOLUTE_DAYS", 90, 7..365) * MILLIS_PER_DAY
    val staffIdleTimeout = env.int("FRONTEND_SESSION_STAFF_IDLE_DAYS", 1, 1..7) * MILLIS_PER_DAY
    val staffAbsoluteTimeout = env.int("FRONTEND_SESSION_STAFF_ABSOLUTE_DAYS", 30, 1..90) * MILLIS_PER_DAY
    require(studentIdleTimeout <= studentAbsoluteTimeout) {
        "FRONTEND_SESSION_STUDENT_IDLE_DAYS must not exceed FRONTEND_SESSION_STUDENT_ABSOLUTE_DAYS"
    }
    require(staffIdleTimeout <= staffAbsoluteTimeout) {
        "FRONTEND_SESSION_STAFF_IDLE_DAYS must not exceed FRONTEND_SESSION_STAFF_ABSOLUTE_DAYS"
    }
    require(staffIdleTimeout <= studentIdleTimeout) {
        "FRONTEND_SESSION_STAFF_IDLE_DAYS must not exceed FRONTEND_SESSION_STUDENT_IDLE_DAYS"
    }
    require(staffAbsoluteTimeout <= studentAbsoluteTimeout) {
        "FRONTEND_SESSION_STAFF_ABSOLUTE_DAYS must not exceed FRONTEND_SESSION_STUDENT_ABSOLUTE_DAYS"
    }
    return FrontendSessionSettings(
        activeEncryptionKeyVersion = activeKeyVersion,
        encryptionKeys = encryptionKeys,
        serviceSecret = serviceSecret,
        studentIdleTimeoutMillis = studentIdleTimeout,
        studentAbsoluteTimeoutMillis = studentAbsoluteTimeout,
        staffIdleTimeoutMillis = staffIdleTimeout,
        staffAbsoluteTimeoutMillis = staffAbsoluteTimeout,
        lastUseWriteIntervalMillis = 3_600_000L,
        cleanupIntervalMillis = 300_000L,
        cleanupBatchSize = 500,
        maxActiveSessionsPerUser = 20,
        creationEnabled = env.boolean("FRONTEND_SESSION_CREATION_ENABLED", true),
    )
}

private fun requireFrontendSessionKeyVersion(value: String): String =
    value.also {
        require(it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}"))) {
            "Frontend session encryption key versions must contain 1 to 64 safe characters"
        }
    }

private fun decodeFrontendSessionKey(
    name: String,
    value: String,
): ByteArray {
    val key =
        runCatching { Base64.getDecoder().decode(value) }
            .getOrElse { throw IllegalArgumentException("$name must contain valid base64", it) }
    require(key.size == 32) { "$name keys must decode to exactly 32 bytes" }
    return key
}

private fun requireMailAddress(value: String) {
    val parsed =
        runCatching {
            InternetAddress.parse(value, true)
        }.getOrNull()
    require(
        value.length <= 320 &&
            '@' in value &&
            !value.any(Char::isWhitespace) &&
            parsed?.size == 1 &&
            parsed.single().address == value &&
            parsed.single().personal == null,
    ) {
        "SMTP_FROM must be a valid mail address"
    }
}

private fun requireOrigin(raw: String): URI {
    val uri =
        runCatching { URI(raw) }
            .getOrElse {
                throw IllegalArgumentException("MANUAL_GRADING_CALLBACK_ORIGINS must be a valid URL", it)
            }
    require(uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) {
        "MANUAL_GRADING_CALLBACK_ORIGINS must contain HTTP(S) origins"
    }
    require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.path.isNullOrEmpty()) {
        "MANUAL_GRADING_CALLBACK_ORIGINS must contain origins without user info or paths"
    }
    require(uri.port == -1 || uri.port in 1..65_535) {
        "MANUAL_GRADING_CALLBACK_ORIGINS must contain valid ports"
    }
    require(uri.query == null && uri.fragment == null) {
        "MANUAL_GRADING_CALLBACK_ORIGINS must not contain queries or fragments"
    }
    return uri
}

private class EnvironmentReader(
    private val values: Map<String, String>,
) {
    fun containsAnyValue(vararg names: String): Boolean = names.any { optional(it) != null }

    fun optional(name: String): String? = values[name]?.trim()?.takeIf(String::isNotEmpty)

    fun required(name: String): String = optional(name) ?: throw IllegalArgumentException("$name is required")

    fun value(
        name: String,
        default: String,
    ): String = values[name]?.trim() ?: default

    fun boolean(
        name: String,
        default: Boolean,
    ): Boolean =
        optional(name)?.let {
            when (it.lowercase()) {
                "true" -> true
                "false" -> false
                else -> throw IllegalArgumentException("$name must be true or false")
            }
        } ?: default

    fun int(
        name: String,
        default: Int,
        range: IntRange,
    ): Int {
        val raw = optional(name)
        val parsed = raw?.toIntOrNull()
        require(raw == null || parsed != null) { "$name must be an integer" }
        val value = parsed ?: default
        require(value in range) { "$name must be between ${range.first} and ${range.last}" }
        return value
    }

    fun long(
        name: String,
        default: Long,
        range: LongRange,
    ): Long {
        val raw = optional(name)
        val parsed = raw?.toLongOrNull()
        require(raw == null || parsed != null) { "$name must be an integer" }
        val value = parsed ?: default
        require(value in range) { "$name must be between ${range.first} and ${range.last}" }
        return value
    }

    fun seconds(
        name: String,
        default: Int,
        range: IntRange,
    ): Long = int(name, default, range) * 1_000L

    fun httpUri(
        name: String,
        default: String,
    ): URI {
        val uri = runCatching { URI(optional(name) ?: default) }.getOrElse { throw IllegalArgumentException("$name must be a valid URL", it) }
        require(uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) { "$name must use HTTP or HTTPS" }
        require(!uri.host.isNullOrBlank()) { "$name must have a host" }
        require(uri.port == -1 || uri.port in 1..65_535) { "$name must have a valid port" }
        return uri
    }
}
