package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.aplus.internal.AplusUsersApi
import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.auth.IdentityLimits
import fi.aalto.cs.hanami.auth.IdentityValidationException
import fi.aalto.cs.hanami.auth.UserProfile
import fi.aalto.cs.hanami.auth.retainedWeightBytes
import fi.aalto.cs.hanami.auth.validated
import fi.aalto.cs.hanami.concurrency.CacheEventListener
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.StaleCachePolicy
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.StaleWhileRevalidateCache
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput

internal data class AplusProfileCacheSettings(
    val freshForMillis: Long = 60 * 60_000L,
    val maxAgeMillis: Long = 24 * 60 * 60_000L,
    val maxEntries: Int = 10_000,
    val maxBytes: Long = 64L * 1024 * 1024,
    val maxInFlight: Int = minOf(maxEntries, 64),
)

internal data class AplusProfileCacheRuntime(
    val clock: StaleCacheClock = StaleCacheClock(),
    val refreshQueue: StaleRefreshQueue? = null,
    val cacheEvents: (String) -> Unit = {},
)

internal class AplusUserProfiles(
    private val aplus: AplusClient,
    settings: AplusProfileCacheSettings = AplusProfileCacheSettings(),
    runtime: AplusProfileCacheRuntime = AplusProfileCacheRuntime(),
) : AutoCloseable {
    private data class CacheKey(
        val userId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private val profiles =
        StaleWhileRevalidateCache<CacheKey, UserProfile>(
            policy =
                StaleCachePolicy(
                    freshForMillis = settings.freshForMillis,
                    maxAgeMillis = settings.maxAgeMillis,
                    maxEntries = settings.maxEntries,
                    maxWeight = settings.maxBytes,
                    weigh = UserProfile::retainedWeightBytes,
                    foregroundConcurrency = settings.maxInFlight,
                ),
            runtime =
                StaleCacheRuntime(
                    clock = runtime.clock,
                    sharedRefreshQueue = runtime.refreshQueue,
                    events = CacheEventListener(runtime.cacheEvents),
                ),
            partitionOf = CacheKey::authorizationScope,
        )

    suspend fun get(
        userId: Long,
        token: String,
    ): UserProfile =
        profiles
            .get(CacheKey(userId, AuthorizationScopeId.fromToken(token))) {
                val raw = AplusUsersApi.Users.ById(id = userId).get(aplus, token)
                requireAplusProjection(raw.id == userId, "PROFILE_ID_MISMATCH")
                raw.projected()
            }.value

    suspend fun resolveExactEmail(
        email: String,
        token: String,
    ): UserProfile {
        val normalized = email.trim()
        validateInput(
            normalized.isNotEmpty() &&
                normalized.length <= IdentityLimits.MAX_EMAIL_CHARS &&
                normalized.none(Char::isISOControl),
        ) {
            "email must contain at most ${IdentityLimits.MAX_EMAIL_CHARS} characters"
        }
        val matches =
            AplusUsersApi
                .Users(search = normalized)
                .get(aplus, token, MAX_PROFILE_SEARCH_RESULTS)
                .onEach { candidate ->
                    requireAplusProjection(
                        candidate.id.isJavaScriptSafePositiveInteger() &&
                            candidate.email.isValidOptionalProfileText(IdentityLimits.MAX_EMAIL_CHARS),
                        "INVALID_PROFILE_SEARCH_RESULT",
                    )
                }.filter {
                    it.email?.equals(normalized, ignoreCase = true) == true
                }
        validateInput(matches.size == 1) { "email must resolve to exactly one A+ user" }
        return get(matches.single().id, token).also {
            // The by-id profile can be a cached copy from before an A+ email change, which is a
            // caller-visible input problem rather than an upstream failure.
            validateInput(it.email?.equals(normalized, ignoreCase = true) == true) {
                "email does not match the resolved A+ user profile, retry after the A+ email change has propagated"
            }
        }
    }

    fun clear() = profiles.clear()

    fun clearToken(token: String) {
        val scope = AuthorizationScopeId.fromToken(token)
        profiles.invalidatePartition(scope)
    }

    override fun close() = profiles.close()

    private companion object {
        const val MAX_PROFILE_SEARCH_RESULTS = 512
    }
}

private fun AplusUsersApi.Users.UserProfile.projected(): UserProfile {
    val projected =
        UserProfile(
            id = id,
            username = username,
            fullName = fullName,
            email = email,
            enrolledCourseIds = enrolledCourses.projectedCourseIds(),
            staffCourseIds = staffCourses.projectedCourseIds(),
            teacherCourseIds = teacherCourses.projectedCourseIds(),
            assistantCourseIds = assistantCourses.projectedCourseIds(),
        )
    return try {
        projected.validated()
    } catch (error: IdentityValidationException) {
        throw AplusProjectionException("INVALID_USER_PROFILE_${error.validationError.name}", error)
    }
}

private fun List<AplusUsersApi.Users.CourseIdRef>.projectedCourseIds(): Set<Long> {
    requireAplusProjection(size <= IdentityLimits.MAX_COURSES_PER_ROLE, "TOO_MANY_PROFILE_COURSES")
    val ids = map { it.id }
    requireAplusProjection(
        ids.all(Long::isJavaScriptSafePositiveInteger) && ids.distinct().size == ids.size,
        "INVALID_PROFILE_COURSE_IDS",
    )
    return ids.toSet()
}

private fun String?.isValidOptionalProfileText(maxChars: Int): Boolean = this == null || (length <= maxChars && none(Char::isISOControl))
