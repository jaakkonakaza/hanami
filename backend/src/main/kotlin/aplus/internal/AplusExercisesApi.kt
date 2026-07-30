package fi.aalto.cs.hanami.aplus.internal

import fi.aalto.cs.hanami.aplus.AplusClient
import io.ktor.resources.Resource
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private const val MAX_EXERCISE_SUMMARY_BODY_BYTES = 64 * 1024
private const val MAX_CONFIRMATION_CANDIDATES = 100

internal object AplusExercisesApi {
    @Resource("/exercises/{id}")
    class Exercise(
        val id: Long,
    ) {
        suspend fun get(
            aplus: AplusClient,
            token: String,
        ): Body = aplus.getBody(this, token)

        suspend fun getSummary(
            aplus: AplusClient,
            token: String,
        ): SummaryBody = aplus.getBody(this, token, MAX_EXERCISE_SUMMARY_BODY_BYTES)

        @Serializable
        data class Body(
            val displayName: String = "",
            val maxPoints: Int = 0,
            val exerciseInfo: ExerciseInfo? = null,
        )

        @Serializable
        data class SummaryBody(
            val displayName: String,
            val maxPoints: Int,
        )

        @Resource("submissions")
        class Submissions(
            @Suppress("unused")
            val parent: Exercise,
            val page: Long = 1,
        ) {
            @Resource("{userId}")
            class ByUser(
                @Suppress("unused")
                val parent: Submissions,
                val userId: Long,
                val page: Long = 1,
                val ordering: String = "-id",
                /**
                 * The A+ deployment default page size may exceed [MAX_CONFIRMATION_CANDIDATES],
                 * so the request pins the size to keep the first page within the validated cap.
                 */
                @SerialName("page_size")
                val pageSize: Int = MAX_CONFIRMATION_CANDIDATES,
            ) {
                suspend fun firstPage(
                    aplus: AplusClient,
                    token: String,
                ): List<Brief> = aplus.getFirstPageResults(this, token, MAX_CONFIRMATION_CANDIDATES)
            }

            suspend fun postGrade(
                aplus: AplusClient,
                token: String,
                grade: GradePayload,
            ) {
                aplus.postJson(this, token, grade)
            }

            @Serializable
            data class Brief(
                val id: Long,
                val grade: Int = 0,
            )

            /**
             * A+ renders `assistant_feedback` to the submitter, so Hanami never sends that field.
             */
            @Serializable
            data class GradePayload(
                val studentsByUserId: List<Long>,
                val points: Int,
                val feedback: String,
                val gradingData: String? = null,
            )
        }

        @Serializable
        data class ExerciseInfo(
            val formSpec: List<FormSpec>? = null,
            val formI18n: Map<String, Map<String, String>>? = null,
        )

        @Serializable
        data class FormSpec(
            val type: String,
            val required: Boolean? = null,
            val title: String,
            val key: String,
        )
    }
}
