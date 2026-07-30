package fi.aalto.cs.hanami.auth

import kotlinx.serialization.Serializable

data class FrontendSessionSettings(
    val activeEncryptionKeyVersion: String,
    val encryptionKeys: Map<String, ByteArray>,
    val serviceSecret: String,
    val studentIdleTimeoutMillis: Long,
    val studentAbsoluteTimeoutMillis: Long,
    val staffIdleTimeoutMillis: Long,
    val staffAbsoluteTimeoutMillis: Long,
    val lastUseWriteIntervalMillis: Long,
    val cleanupIntervalMillis: Long,
    val cleanupBatchSize: Int,
    val maxActiveSessionsPerUser: Int,
    val creationEnabled: Boolean,
) {
    override fun toString(): String =
        "FrontendSessionSettings(" +
            "activeEncryptionKeyVersion=$activeEncryptionKeyVersion, " +
            "encryptionKeys=[redacted], " +
            "serviceSecret=[redacted], " +
            "studentIdleTimeoutMillis=$studentIdleTimeoutMillis, " +
            "studentAbsoluteTimeoutMillis=$studentAbsoluteTimeoutMillis, " +
            "staffIdleTimeoutMillis=$staffIdleTimeoutMillis, " +
            "staffAbsoluteTimeoutMillis=$staffAbsoluteTimeoutMillis, " +
            "lastUseWriteIntervalMillis=$lastUseWriteIntervalMillis, " +
            "cleanupIntervalMillis=$cleanupIntervalMillis, " +
            "cleanupBatchSize=$cleanupBatchSize, " +
            "maxActiveSessionsPerUser=$maxActiveSessionsPerUser, " +
            "creationEnabled=$creationEnabled)"
}

@Serializable
data class CreateFrontendSessionRequest(
    val token: String,
    val replacedSessionId: String? = null,
)

@Serializable
data class CreateFrontendSessionResponse(
    val sessionId: String,
    val expiresAtMillis: Long,
)

data class ResolvedFrontendSession(
    val token: String,
    val identity: Identity,
) {
    override fun toString(): String = "ResolvedFrontendSession(token=[redacted], identity=$identity)"
}

class MissingFrontendServiceCredentialException : RuntimeException("Missing frontend service credential")

class InvalidFrontendServiceCredentialException : RuntimeException("Invalid frontend service credential")

class InvalidFrontendSessionException(
    cause: Throwable? = null,
) : RuntimeException("Invalid frontend session", cause)

class FrontendSessionCreationDisabledException : RuntimeException("Frontend session creation is disabled")
