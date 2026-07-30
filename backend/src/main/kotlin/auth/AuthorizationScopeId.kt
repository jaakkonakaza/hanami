package fi.aalto.cs.hanami.auth

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

@JvmInline
internal value class AuthorizationScopeId private constructor(
    val value: String,
) {
    companion object {
        fun fromToken(token: String): AuthorizationScopeId =
            AuthorizationScopeId(
                HexFormat.of().formatHex(
                    MessageDigest
                        .getInstance("SHA-256")
                        .digest(token.toByteArray(StandardCharsets.UTF_8)),
                ),
            )
    }
}
