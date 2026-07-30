package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Role
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class CoursesResponse(
    val aplusUrl: String,
    val courses: List<Entry>,
    val nextCursor: String? = null,
) {
    @Serializable
    data class Entry(
        val id: Long,
        val slug: String,
        val name: String,
        val languages: List<String>,
        val highlightLanguages: List<String>,
        val role: Role,
        val available: Boolean,
    )
}

@Serializable
data class CourseResponse(
    val aplusUrl: String,
    val course: CoursesResponse.Entry,
)

@Serializable
data class AllCoursesResponse(
    val aplusUrl: String,
    val courses: List<Entry>,
    val nextCursor: String? = null,
) {
    @Serializable
    data class Entry(
        val id: Long,
        val slug: String,
        val name: String,
        val languages: List<String>,
        val ltiLoginUrl: String?,
    )
}

@Serializable
data class PublicCourseResponse(
    val aplusUrl: String,
    val course: AllCoursesResponse.Entry,
)

@Serializable
data class StudentsResponse(
    val students: List<StudentView>,
    val total: Int,
    val nextCursor: String? = null,
    val fetchedAtMillis: Long,
    val freshness: DataFreshness,
    val refreshing: Boolean,
    @Transient val cacheDisposition: String = "miss",
)
