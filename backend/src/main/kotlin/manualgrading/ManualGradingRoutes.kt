package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.serialization.Serializable

internal fun Route.manualGradingRoutes(admin: ManualGradingAdminService) {
    route("/internal/manual-grading/capabilities") {
        get {
            val secret = call.request.headers[REGISTRATION_SECRET_HEADER]
            val courseId = call.requiredQueryId("courseId") ?: return@get
            val exerciseId = (call.optionalQueryId("exerciseId") ?: return@get).value
            val cursor = call.request.queryParameters["cursor"]?.let(ManualGradingCursor::parse)
            val limit =
                call.request.queryParameters["limit"]?.let { raw ->
                    raw.toIntOrNull() ?: throw InputValidationException("limit must be an integer")
                } ?: DEFAULT_MANUAL_GRADING_PAGE_SIZE
            validateInput(limit in 1..MAX_MANUAL_GRADING_PAGE_SIZE) {
                "limit must be between 1 and $MAX_MANUAL_GRADING_PAGE_SIZE"
            }
            call.respond(admin.list(secret, courseId, exerciseId, cursor, limit))
        }
        delete {
            val secret = call.request.headers[REGISTRATION_SECRET_HEADER]
            val courseId = call.requiredQueryId("courseId") ?: return@delete
            val exerciseId = call.requiredQueryId("exerciseId") ?: return@delete
            call.respondDeletion(admin.delete(secret, courseId, exerciseId))
        }
        post {
            val secret = call.request.headers[REGISTRATION_SECRET_HEADER]
            call.respond(
                HttpStatusCode.Created,
                admin.register(secret, call.receive<ManualGradingCapabilityRegistration>()),
            )
        }
    }

    delete("/internal/manual-grading/assessments") {
        val secret = call.request.headers[REGISTRATION_SECRET_HEADER]
        val courseId = call.requiredQueryId("courseId") ?: return@delete
        val exerciseId = call.requiredQueryId("exerciseId") ?: return@delete
        val studentId = (call.optionalQueryId("studentId") ?: return@delete).value
        call.respond(ManualGradingDeletionResponse(admin.deleteAssessments(secret, courseId, exerciseId, studentId)))
    }

    delete("/internal/manual-grading/capabilities/{submissionId}") {
        val secret = call.request.headers[REGISTRATION_SECRET_HEADER]
        val courseId = call.requiredQueryId("courseId") ?: return@delete
        val exerciseId = call.requiredQueryId("exerciseId") ?: return@delete
        val submissionId =
            call.parameters["submissionId"]?.toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
                ?: return@delete call.respondSafeError(HttpStatusCode.BadRequest, "invalid_request", "submissionId")
        call.respondDeletion(admin.delete(secret, courseId, exerciseId, submissionId))
    }

    get("/internal/manual-grading/exercises/{exerciseId}/course") {
        val secret = call.request.headers[REGISTRATION_SECRET_HEADER]
        val exerciseId =
            call.parameters["exerciseId"]?.toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
                ?: return@get call.respondSafeError(HttpStatusCode.BadRequest, "invalid_request", "exerciseId")
        val course = admin.courseForExercise(secret, exerciseId)
        call.respond(
            ManualGradingCourseResponse(
                courseId = course.courseId,
                courseRevision = course.revision,
            ),
        )
    }
}

private const val REGISTRATION_SECRET_HEADER = "X-Hanami-Manual-Grading-Secret"

@Serializable
internal data class ManualGradingDeletionResponse(
    val deleted: Int,
)

private suspend fun io.ktor.server.application.ApplicationCall.respondDeletion(
    outcome: ManualGradingDeletionOutcome,
) {
    when (outcome) {
        is ManualGradingDeletionOutcome.Deleted -> {
            respond(ManualGradingDeletionResponse(outcome.count))
        }

        ManualGradingDeletionOutcome.PublicationInProgress -> {
            respondSafeError(
                HttpStatusCode.Conflict,
                "manual_grading_publication_in_progress",
            )
        }
    }
}

@Serializable
internal data class ManualGradingCourseResponse(
    val courseId: Long,
    val courseRevision: Long,
)

private suspend fun io.ktor.server.application.ApplicationCall.requiredQueryId(name: String): Long? {
    val value =
        request.queryParameters[name]
            ?.toLongOrNull()
            ?.takeIf(Long::isJavaScriptSafePositiveInteger)
    if (value == null) respondSafeError(HttpStatusCode.BadRequest, "invalid_request", name)
    return value
}

private suspend fun io.ktor.server.application.ApplicationCall.optionalQueryId(name: String): OptionalQueryId? {
    val raw = request.queryParameters[name] ?: return OptionalQueryId(null)
    val value = raw.toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
    if (value == null) {
        respondSafeError(HttpStatusCode.BadRequest, "invalid_request", name)
        return null
    }
    return OptionalQueryId(value)
}

@JvmInline
private value class OptionalQueryId(
    val value: Long?,
)
