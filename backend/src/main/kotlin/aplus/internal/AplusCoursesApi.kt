package fi.aalto.cs.hanami.aplus.internal

import fi.aalto.cs.hanami.aplus.AplusClient
import io.ktor.resources.Resource
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

internal object AplusCoursesApi {
    @Resource("/courses/{id}")
    class Course(
        val id: Long,
    ) {
        suspend fun get(
            aplus: AplusClient,
            token: String,
        ): CourseBody = aplus.getBody(this, token)

        @Serializable
        data class CourseBody(
            val id: Long? = null,
            val name: String? = null,
            val code: String? = null,
            val instanceName: String? = null,
            val htmlUrl: String,
            val endingTime: String,
            val image: String?,
        )

        @Resource("students")
        class Students(
            @Suppress("unused")
            val parent: Course,
            val field: String? = null,
            val values: String? = null,
            val page: Long = 1,
        ) {
            suspend fun get(
                aplus: AplusClient,
                token: String,
                maxResults: Int? = null,
            ): List<Student> =
                if (maxResults == null) {
                    aplus.getPagedResults(this, token)
                } else {
                    aplus.getPagedResults(this, token, maxResults)
                }

            @Serializable
            data class Student(
                val id: Long,
                val username: String,
                val fullName: String?,
                val studentId: String?,
                val email: String,
                val tagSlugs: List<String>,
                val summaryHtml: String? = null,
            )
        }

        @Resource("usertags")
        class UserTags(
            @Suppress("unused")
            val parent: Course,
            val page: Long = 1,
        ) {
            suspend fun get(
                aplus: AplusClient,
                token: String,
                maxResults: Int,
            ): List<UserTag> = aplus.getPagedResults(this, token, maxResults)

            @Serializable
            data class UserTag(
                val slug: String,
                val name: String,
                val description: String,
                val color: String,
                val fontWhite: Boolean,
            )
        }

        @Resource("submissiondata")
        class SubmissionData(
            @Suppress("unused")
            val parent: Course,
            @SerialName("exercise_id") val exerciseId: Long,
            @Suppress("unused")
            val best: String = "no",
        ) {
            suspend fun get(
                aplus: AplusClient,
                token: String,
            ): List<Row> = aplus.getBody(this, token)

            @OptIn(ExperimentalSerializationApi::class)
            @Serializable
            data class Row(
                @JsonNames("SubmissionID") val submissionId: Long,
                @JsonNames("Time") val submittedAt: String? = null,
                @JsonNames("UserID") val submitterId: Long,
                @JsonNames("Grade") val grade: Int = 0,
                @JsonNames("GraderEmail") val graderEmail: String? = null,
                @JsonNames("Tags") val tags: String = "",
            )
        }
    }
}
