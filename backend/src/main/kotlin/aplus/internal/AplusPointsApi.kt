package fi.aalto.cs.hanami.aplus.internal

import fi.aalto.cs.hanami.aplus.AplusClient
import io.ktor.resources.Resource
import kotlinx.serialization.Serializable

internal object AplusPointsApi {
    @Resource("points/{user}")
    class Points(
        @Suppress("unused")
        val parent: AplusCoursesApi.Course,
        val user: String = "me",
    ) {
        suspend fun getProgress(
            aplus: AplusClient,
            token: String,
        ): ProgressBody = aplus.getBody(this, token)

        @Serializable
        data class ProgressBody(
            val modules: List<Module>,
        )

        suspend fun getSummary(
            aplus: AplusClient,
            token: String,
        ): SummaryBody = aplus.getBody(this, token)

        @Serializable
        data class SummaryBody(
            val points: Int,
            val maxPoints: Int,
            val pointsByDifficulty: Map<String, Int>,
            val maxPointsByDifficulty: Map<String, Int>,
        )

        @Serializable
        data class Module(
            val id: Long,
            val maxPoints: Int,
            val points: Int,
            val exercises: List<Exercise>,
        )

        @Serializable
        data class Exercise(
            val bestSubmission: String?,
            val submissionsWithPoints: List<SubmissionWithPoints>,
            val id: Long,
            val maxPoints: Int,
            val points: Int,
        )

        @Serializable
        data class SubmissionWithPoints(
            val id: Long,
            val submissionTime: String,
            val grade: Int,
        )
    }
}
