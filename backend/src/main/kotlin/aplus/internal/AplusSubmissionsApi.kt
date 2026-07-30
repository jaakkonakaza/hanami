package fi.aalto.cs.hanami.aplus.internal

import fi.aalto.cs.hanami.aplus.AplusClient
import io.ktor.resources.Resource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

private const val MAX_SUBMISSION_DETAIL_BODY_BYTES = 4 * 1024 * 1024
private const val MAX_SUBMISSION_CONFIRMATION_BODY_BYTES = 4 * 1024 * 1024

internal object AplusSubmissionsApi {
    @Resource("/submissions/{id}")
    class Submission(
        val id: Long,
    ) {
        suspend fun getDetail(
            aplus: AplusClient,
            token: String,
        ): DetailBody = aplus.getBody(this, token, MAX_SUBMISSION_DETAIL_BODY_BYTES)

        suspend fun getConfirmation(
            aplus: AplusClient,
            token: String,
        ): ConfirmationBody = aplus.getBody(this, token, MAX_SUBMISSION_CONFIRMATION_BODY_BYTES)

        @Serializable
        data class DetailBody(
            val id: Long,
            val feedback: String? = null,
            val htmlUrl: String,
            val status: String,
            val grade: Int,
            val latePenaltyApplied: Double?,
            val exercise: SubmissionExercise,
            val files: List<SubmissionFile>,
            val submitters: List<Submitter> = emptyList(),
            val submissionTime: String? = null,
            val grader: Grader? = null,
        )

        @Serializable
        data class ConfirmationBody(
            val id: Long,
            val status: String,
            val grade: Int,
            val exercise: SubmissionExercise,
            val gradingData: JsonElement? = null,
        )

        @Serializable data class Submitter(
            val id: Long,
        )

        @Serializable data class Grader(
            val id: Long,
        )

        @Serializable data class SubmissionExercise(
            val id: Long,
            val maxPoints: Int,
        )

        @Serializable
        data class SubmissionFile(
            val id: Long,
            val url: String,
            val filename: String,
            val paramName: String,
        )
    }
}
