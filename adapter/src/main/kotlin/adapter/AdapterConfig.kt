package fi.aalto.cs.hanami.adapter

import java.net.URI
import java.security.interfaces.RSAPublicKey

/**
 * Runtime configuration of the A+ assess adapter.
 *
 * [registrationSecret] authenticates the adapter to the Hanami backend and never appears in logs,
 * error bodies, or exception messages. [aplusOrigins] pins every URL the adapter is willing to
 * fetch, and [aplusUid] with [audience] pin whose token it is willing to act on.
 */
data class AdapterConfig(
    val aplusPublicKey: RSAPublicKey,
    val aplusOrigins: Set<String>,
    val aplusUid: String,
    val audience: String?,
    val backendUrl: URI,
    val registrationSecret: String,
    val maxArchiveBytes: Long,
    val capabilityLifetimeMillis: Long,
    val connectTimeoutMillis: Long,
    val requestTimeoutMillis: Long,
    val socketTimeoutMillis: Long,
    val intakeBudgetMillis: Long,
) {
    override fun toString(): String =
        "AdapterConfig(aplusPublicKey=[configured], aplusOrigins=$aplusOrigins, aplusUid=$aplusUid, " +
            "audience=$audience, backendUrl=$backendUrl, registrationSecret=$REDACTED, " +
            "maxArchiveBytes=$maxArchiveBytes, capabilityLifetimeMillis=$capabilityLifetimeMillis, " +
            "connectTimeoutMillis=$connectTimeoutMillis, requestTimeoutMillis=$requestTimeoutMillis, " +
            "socketTimeoutMillis=$socketTimeoutMillis, intakeBudgetMillis=$intakeBudgetMillis)"

    companion object {
        const val MIN_REGISTRATION_SECRET_BYTES = 32
        const val DEFAULT_MAX_ARCHIVE_BYTES = 20L * 1024 * 1024
        const val DEFAULT_CAPABILITY_LIFETIME_DAYS = 180
        const val DEFAULT_APLUS_UID = "aplus"

        // A+ gives an exercise service EXERCISE_HTTP_TIMEOUT (15 s) to answer and does not retry a
        // read timeout, so the whole intake has to finish inside a budget below that.
        const val DEFAULT_INTAKE_BUDGET_SECONDS = 12

        fun fromEnvironment(environment: Map<String, String> = System.getenv()): AdapterConfig {
            val env = EnvironmentReader(environment)
            val secret = env.required("ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET")
            require(secret.toByteArray().size >= MIN_REGISTRATION_SECRET_BYTES) {
                "ADAPTER_MANUAL_GRADING_REGISTRATION_SECRET must contain at least " +
                    "$MIN_REGISTRATION_SECRET_BYTES UTF-8 bytes"
            }
            val backendUrl = env.httpUri("ADAPTER_BACKEND_URL")
            require(backendUrl.userInfo == null && backendUrl.query == null && backendUrl.fragment == null) {
                "ADAPTER_BACKEND_URL must not contain user info, a query, or a fragment"
            }
            return AdapterConfig(
                aplusPublicKey =
                    runCatching { rsaPublicKey(env.required("ADAPTER_APLUS_PUBLIC_KEY")) }
                        .getOrElse { error ->
                            throw IllegalArgumentException(
                                "ADAPTER_APLUS_PUBLIC_KEY must be a PEM RSA public key: ${error.message}",
                            )
                        },
                aplusOrigins = env.origins("ADAPTER_APLUS_ORIGINS"),
                aplusUid = env.optional("ADAPTER_APLUS_UID") ?: DEFAULT_APLUS_UID,
                audience = env.optional("ADAPTER_AUDIENCE"),
                backendUrl = backendUrl,
                registrationSecret = secret,
                maxArchiveBytes =
                    env.long(
                        "ADAPTER_MAX_ARCHIVE_BYTES",
                        DEFAULT_MAX_ARCHIVE_BYTES,
                        64L * 1024..1024L * 1024 * 1024,
                    ),
                capabilityLifetimeMillis =
                    env.int("ADAPTER_CAPABILITY_LIFETIME_DAYS", DEFAULT_CAPABILITY_LIFETIME_DAYS, 1..365) *
                        86_400_000L,
                connectTimeoutMillis = 5_000L,
                requestTimeoutMillis = 10_000L,
                socketTimeoutMillis = 10_000L,
                intakeBudgetMillis = DEFAULT_INTAKE_BUDGET_SECONDS * 1_000L,
            )
        }
    }
}

/**
 * Canonical `scheme://host:port` of a URL, with the scheme's default port made explicit.
 *
 * The adapter compares fetched URLs against the configured A+ origins the same way the backend
 * compares callback URLs against its own allowlist.
 */
fun URI.origin(): String {
    val normalizedScheme = scheme?.lowercase()
    require(normalizedScheme == "http" || normalizedScheme == "https") { "URL must use http or https" }
    require(!host.isNullOrBlank()) { "URL must have a host" }
    require(userInfo == null) { "URL must not contain user info" }
    require(port == -1 || port in 1..65_535) { "URL must have a valid port" }
    val effectivePort =
        when {
            port >= 0 -> port
            normalizedScheme == "https" -> 443
            else -> 80
        }
    return "$normalizedScheme://${host.lowercase()}:$effectivePort"
}

private class EnvironmentReader(
    private val values: Map<String, String>,
) {
    fun optional(name: String): String? = values[name]?.trim()?.takeIf(String::isNotEmpty)

    fun required(name: String): String = optional(name) ?: throw IllegalArgumentException("$name is required")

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

    fun origins(name: String): Set<String> {
        val entries =
            required(name)
                .split(',')
                .map(String::trim)
                .filter(String::isNotEmpty)
        require(entries.isNotEmpty()) { "$name must not be empty" }
        return entries.mapTo(linkedSetOf()) { entry ->
            val uri =
                runCatching { URI(entry) }
                    .getOrElse { throw IllegalArgumentException("$name must contain valid URLs", it) }
            require(uri.path.isNullOrEmpty() && uri.query == null && uri.fragment == null) {
                "$name must contain origins without a path, query, or fragment"
            }
            runCatching { uri.origin() }
                .getOrElse { error -> throw IllegalArgumentException("$name entry is invalid: ${error.message}") }
        }
    }

    fun httpUri(name: String): URI {
        val uri =
            runCatching { URI(required(name)) }
                .getOrElse { throw IllegalArgumentException("$name must be a valid URL", it) }
        require(uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) { "$name must use HTTP or HTTPS" }
        require(!uri.host.isNullOrBlank()) { "$name must have a host" }
        require(uri.port == -1 || uri.port in 1..65_535) { "$name must have a valid port" }
        return uri
    }
}
