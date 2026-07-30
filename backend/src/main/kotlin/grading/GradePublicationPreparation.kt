package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.content.sanitizeFeedbackHtml
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.submissions.SubmissionSource
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.util.HexFormat

internal sealed interface PublicationPreparation {
    data class Ready(
        val publication: GradePublication,
        val gradingData: JsonObject,
        val points: Int,
        val maxPoints: Int,
        val members: List<Long>,
        val manualExercise: Boolean,
        val resumed: Boolean,
        val resumablePublishedSend: Boolean,
    ) : PublicationPreparation

    data object ExerciseMaximumChanged : PublicationPreparation

    data object SubmissionChanged : PublicationPreparation
}

internal class GradePublicationPreparer(
    private val gradePublisher: GradePublisher,
    private val submissionSource: SubmissionSource,
    private val manualGrading: ManualGradingService?,
) {
    suspend fun prepare(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        row: AssessmentRow,
        rubric: Rubric,
        command: SendAssessmentCommand,
    ): PublicationPreparation {
        val entry = request.entry
        val exercise = submissionSource.exercise(exerciseId, request.token)
        if (exercise.maxPoints <= 0 || rubric.maxTotal != exercise.maxPoints) {
            return PublicationPreparation.ExerciseMaximumChanged
        }
        val members =
            row.assessment.submissionId?.let { submissionId ->
                val submission = submissionSource.submission(submissionId, request.token)
                require(submission.exerciseId == exerciseId) { "assessment submission belongs to another exercise" }
                require(row.studentId in submission.submitterIds) {
                    "assessment student is not a submission member"
                }
                if (submission.submitterIds.toSet() != row.assessment.memberIds.toSet()) {
                    return PublicationPreparation.SubmissionChanged
                }
                submission.submitterIds
            } ?: listOf(row.studentId)
        val points = publicationPoints(rubric, row.assessment)
        val feedbackHtml = sanitizeInputFeedback(command.feedbackHtml)
        val manualExercise = exerciseId in entry.manualGradingExercises
        val publicationId =
            publicationId(
                PublicationIdentity(
                    courseId = entry.id,
                    exerciseId = exerciseId,
                    studentId = row.studentId,
                    revision = row.revision,
                    points = points,
                    feedbackHtml = feedbackHtml,
                    assessment = Assessment.encode(row.assessment),
                    rubricTitle = rubric.title,
                ),
            )
        val baseGradingData =
            buildJsonObject {
                put(
                    "hanami",
                    Json.encodeToJsonElement(
                        PublishedAssessmentView.serializer(),
                        publishedAssessmentView(row),
                    ),
                )
                put("rubricTitle", rubric.title)
            }
        val gradingData =
            if (manualExercise) {
                baseGradingData
            } else {
                JsonObject(baseGradingData + ("publicationId" to JsonPrimitive(publicationId)))
            }
        val publication =
            GradePublication(
                publicationId = publicationId,
                exerciseId = exerciseId,
                submitterIds = members,
                points = points,
                feedbackHtml = feedbackHtml,
                gradingData = gradingData.toString(),
            )
        val resumableManualSend =
            manualExercise && row.sending &&
                row.assessment.submissionId?.let { submissionId ->
                    manualGrading?.isPending(entry.id, exerciseId, submissionId)
                } == true
        val resumablePublishedSend =
            !manualExercise && row.sending &&
                gradePublisher.confirmed(request.token, publication, points)
        return PublicationPreparation.Ready(
            publication = publication,
            gradingData = gradingData,
            points = points,
            maxPoints = exercise.maxPoints,
            members = members,
            manualExercise = manualExercise,
            resumed = resumableManualSend || resumablePublishedSend,
            resumablePublishedSend = resumablePublishedSend,
        )
    }
}

private fun publicationPoints(
    rubric: Rubric,
    assessment: Assessment,
): Int {
    val score = scoreRubric(rubric, assessment)
    require(score.complete) { "assessment must be complete before publication" }
    return requireNotNull(score.total)
}

private fun sanitizeInputFeedback(html: String): String =
    try {
        sanitizeFeedbackHtml(html)
    } catch (error: IllegalArgumentException) {
        throw InputValidationException(error.message ?: "invalid feedbackHtml", error)
    }

internal suspend fun GradePublisher.confirmed(
    token: String,
    publication: GradePublication,
    points: Int,
): Boolean =
    try {
        confirmation(token, publication)?.let {
            it.status == "ready" && it.points == points
        } == true
    } catch (error: CancellationException) {
        throw error
    } catch (error: InvalidTokenException) {
        throw error
    } catch (_: java.io.IOException) {
        false
    }

private data class PublicationIdentity(
    val courseId: Long,
    val exerciseId: Long,
    val studentId: Long,
    val revision: String,
    val points: Int,
    val feedbackHtml: String,
    val assessment: String,
    val rubricTitle: String,
)

private fun publicationId(identity: PublicationIdentity): String {
    val value =
        buildJsonObject {
            put("courseId", identity.courseId)
            put("exerciseId", identity.exerciseId)
            put("studentId", identity.studentId)
            put("revision", identity.revision)
            put("points", identity.points)
            put("feedbackHtml", identity.feedbackHtml)
            put("assessment", identity.assessment)
            put("rubricTitle", identity.rubricTitle)
        }.toString()
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))
}
