package fi.aalto.cs.hanami.auth

data class CourseReference(
    val id: Long,
    val name: String?,
    val code: String?,
    val instanceName: String?,
    val htmlUrl: String?,
)

data class UserProfile(
    val id: Long,
    val username: String,
    val fullName: String?,
    val email: String?,
    val enrolledCourseIds: Set<Long>,
    val staffCourseIds: Set<Long>,
    val teacherCourseIds: Set<Long>,
    val assistantCourseIds: Set<Long>,
) {
    /** Returns whether this profile has any staff role on [courseId]. */
    fun isStaffOn(courseId: Long): Boolean = courseId in teacherCourseIds || courseId in assistantCourseIds || courseId in staffCourseIds
}

/**
 * Resolves Hanami identities and exact A+ user profiles for an authenticated token.
 *
 * Profile lookup never falls back to a partial email match. Implementations must reject
 * missing, duplicate, or mismatched email results.
 */
interface IdentitySource {
    /** Returns the account and course roles represented by [token]. */
    suspend fun currentIdentity(token: String): Identity

    /** Returns the A+ profile identified by [userId] using the caller's [token]. */
    suspend fun profile(
        userId: Long,
        token: String,
    ): UserProfile

    /** Returns the single profile whose email equals [email], ignoring letter case. */
    suspend fun profileByExactEmail(
        email: String,
        token: String,
    ): UserProfile
}
