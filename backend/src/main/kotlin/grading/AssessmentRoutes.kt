package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.exerciseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.http.studentIdParameter
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.Serializable

internal fun Route.assessmentRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    route("/assessments/{studentId}") {
        get {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            when (val outcome = grading.assessment(request, call.exerciseIdParameter(), call.studentIdParameter())) {
                AssessmentAccessOutcome.Missing -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found")
                }

                AssessmentAccessOutcome.AnotherGrader -> {
                    call.respondSafeError(HttpStatusCode.Forbidden, "forbidden", "another grader")
                }

                is AssessmentAccessOutcome.Found -> {
                    call.respond(outcome.assessment)
                }
            }
        }

        put {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val body = call.receive<AssessmentPutBody>()
            when (
                val outcome =
                    grading.saveAssessment(
                        request,
                        call.exerciseIdParameter(),
                        call.studentIdParameter(),
                        SaveAssessmentCommand(
                            body.assessment,
                            body.status,
                            body.expectedRevision,
                            body.acknowledgeRubricRevision,
                        ),
                    )
            ) {
                is AssessmentSaveOutcome.Saved -> {
                    call.response.header("X-Assessment-Revision", outcome.revision)
                    call.response.header("X-Assessment-Rubric-Revision", outcome.rubricRevision)
                    call.respond(HttpStatusCode.NoContent)
                }

                AssessmentSaveOutcome.AlreadySent -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "assessment_already_sent")
                }

                AssessmentSaveOutcome.Sending -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "assessment_sending")
                }

                AssessmentSaveOutcome.Stale -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_assessment")
                }

                AssessmentSaveOutcome.StaleRubric -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_rubric")
                }

                AssessmentSaveOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }

                AssessmentSaveOutcome.AnotherGrader -> {
                    call.respondSafeError(HttpStatusCode.Forbidden, "forbidden", "another grader")
                }
            }
        }

        post("/send") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
            val body = call.receive<FeedbackHtmlBody>()
            when (
                val outcome =
                    grading.send(
                        request,
                        call.exerciseIdParameter(),
                        call.studentIdParameter(),
                        SendAssessmentCommand(
                            body.feedbackHtml,
                            body.assessmentRevision,
                        ),
                    )
            ) {
                is AssessmentSendOutcome.Sent -> {
                    call.respond(outcome.result)
                }

                AssessmentSendOutcome.MissingRubric -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found", "no rubric")
                }

                AssessmentSendOutcome.StaleRubric -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_rubric")
                }

                AssessmentSendOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }

                AssessmentSendOutcome.ExerciseMaximumChanged -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "exercise_maximum_changed")
                }

                AssessmentSendOutcome.StaleSubmission -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_submission")
                }

                AssessmentSendOutcome.MissingAssessment -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found", "no assessment")
                }

                AssessmentSendOutcome.AlreadySent -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "assessment_already_sent")
                }

                AssessmentSendOutcome.Sending -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "assessment_sending")
                }

                AssessmentSendOutcome.MissingManualSubmission -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "manual_submission_required")
                }

                AssessmentSendOutcome.NotReady -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "assessment_not_ready")
                }

                AssessmentSendOutcome.IncompleteAssessment -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "assessment_incomplete")
                }

                AssessmentSendOutcome.StaleAssessment -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_assessment")
                }
            }
        }
    }

    @OptIn(ExperimentalKtorApi::class)
    get("/ready") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
        val afterStudentId =
            call.request.queryParameters["afterStudentId"]?.let { raw ->
                raw.toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
                    ?: throw fi.aalto.cs.hanami.validation.InputValidationException(
                        "afterStudentId must be a positive integer",
                    )
            }
        call.respond(grading.readyAssessments(request, call.exerciseIdParameter(), afterStudentId))
    }.describe {
        parameters {
            query("afterStudentId") {
                required = false
                schema = jsonSchema<Long>()
            }
        }
    }
}

@Serializable
data class AssessmentPutBody(
    val assessment: AssessmentDraft,
    val status: AssessmentStatus,
    val expectedRevision: String? = null,
    val acknowledgeRubricRevision: Boolean = false,
)

@Serializable
data class FeedbackHtmlBody(
    val feedbackHtml: String,
    val assessmentRevision: String,
)
