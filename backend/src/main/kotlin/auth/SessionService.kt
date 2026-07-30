package fi.aalto.cs.hanami.auth

/** Resolves the A+ identity associated with an authenticated token. */
class SessionService internal constructor(
    private val tokens: TokenService,
) {
    suspend fun identify(token: String): Identity = tokens.identify(token)
}
