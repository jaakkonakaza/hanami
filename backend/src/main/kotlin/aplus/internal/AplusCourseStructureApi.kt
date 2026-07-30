package fi.aalto.cs.hanami.aplus.internal

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.model.TruthyBooleanSerializer
import io.ktor.resources.Resource
import kotlinx.serialization.Serializable

internal object AplusCourseStructureApi {
    @Resource("exercises")
    class Exercises(
        @Suppress("unused")
        val parent: AplusCoursesApi.Course,
        val page: Long = 1,
    ) {
        suspend fun get(
            aplus: AplusClient,
            token: String,
            maxResults: Int,
        ): List<CourseModule> = aplus.getPagedResults(this, token, maxResults)

        @Serializable
        data class CourseModule(
            val id: Long,
            val displayName: String,
            val exercises: List<Exercise>,
        )

        @Serializable
        data class Exercise(
            val id: Long,
            val displayName: String,
            val maxPoints: Int,
            @Serializable(with = TruthyBooleanSerializer::class)
            val hasSubmittableFiles: Boolean,
        )
    }
}
