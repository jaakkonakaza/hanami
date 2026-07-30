package fi.aalto.cs.hanami.courses

data class ExternalCourse(
    val id: Long?,
    val name: String?,
    val code: String?,
    val instanceName: String?,
    val htmlUrl: String,
    val endingTime: String,
    val imageUrl: String?,
)

data class ExternalCourseTag(
    val slug: String,
    val name: String,
    val description: String,
    val color: String,
    val fontWhite: Boolean,
)

/**
 * Supplies course structure and progress data from A+ in Hanami-owned models.
 *
 * URLs returned through these models must be absolute HTTP or HTTPS URLs accepted by the
 * configured A+ and outbound-resource policies.
 */
interface CourseSource {
    /** Base browser URL for links that open the configured A+ instance. */
    val webUrl: String

    /** Returns the course metadata visible to [token]. */
    suspend fun course(
        courseId: Long,
        token: String,
    ): ExternalCourse

    /** Returns the course tags visible to [token]. */
    suspend fun tags(
        courseId: Long,
        token: String,
    ): List<ExternalCourseTag>

    /** Returns the configured Hanami LTI login URL found on [courseHtmlUrl], if present. */
    suspend fun discoverLtiLoginUrl(courseHtmlUrl: String): String?

    /** Returns enrolled students using the grader and tag rules in [entry]. */
    suspend fun students(
        entry: CourseEntry,
        token: String,
    ): List<StudentView>

    /** Returns at most the requested students without enumerating the full course roster. */
    suspend fun studentsByIds(
        entry: CourseEntry,
        studentIds: Set<Long>,
        token: String,
    ): List<StudentView>

    /** Returns the complete points data used to resolve submission links for one student. */
    suspend fun studentPoints(
        courseId: Long,
        studentId: String,
        token: String,
    ): CoursePoints

    /** Returns the compact points summary used by staff course views. */
    suspend fun studentPointsSummary(
        courseId: Long,
        studentId: String,
        token: String,
    ): StudentPointsSummary

    /** Builds localized structure from shared, language-independent form metadata. */
    suspend fun courseStructure(
        entry: CourseEntry,
        lang: String,
        token: String,
    ): CourseStructure

    /** Combines cached points with an existing localized [structure]. */
    fun studentBestSnapshot(
        entry: CourseEntry,
        lang: String,
        studentId: String,
        structure: CourseStructure,
        points: CoursePoints,
    ): StudentBestSnapshot

    /** Clears raw course data cached by the adapter. */
    fun invalidateCourse(courseId: Long)
}
