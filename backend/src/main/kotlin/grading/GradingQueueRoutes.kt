package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.ErrorBody
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.exerciseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.http.studentIdParameter
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

internal fun Route.gradingQueueRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    @OptIn(ExperimentalKtorApi::class)
    get("/queue") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val exerciseId = call.exerciseIdParameter()
        when (val outcome = grading.queue(request, exerciseId, call.gradingQueueQuery())) {
            is GradingQueueReadOutcome.Page -> {
                call.respond(outcome.value)
            }

            GradingQueueReadOutcome.MissingAnchor -> {
                call.respondSafeError(
                    HttpStatusCode.NotFound,
                    "queue_anchor_not_found",
                    "student is not in the grading queue",
                )
            }

            is GradingQueueReadOutcome.TooLarge -> {
                call.respondSafeError(
                    HttpStatusCode.PayloadTooLarge,
                    "grading_queue_too_large",
                    "grading queue contains ${outcome.count} entries; the supported limit is ${outcome.limit}",
                )
            }
        }
    }.describe {
        parameters {
            query("limit") {
                required = false
                schema = jsonSchema<Int>()
            }
            query("cursor") {
                required = false
                schema = jsonSchema<String>()
            }
            query("search") {
                required = false
                schema = jsonSchema<String>()
            }
            query("assignee") {
                required = false
                schema = jsonSchema<String>()
            }
            query("status") {
                required = false
                schema = jsonSchema<String>()
            }
            query("sort") {
                required = false
                schema = jsonSchema<String>()
            }
            query("direction") {
                required = false
                schema = jsonSchema<String>()
            }
            query("anchorStudentId") {
                required = false
                schema = jsonSchema<Long>()
            }
            query("scope") {
                required = false
                schema = jsonSchema<String>()
            }
        }
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Bounded grading queue page"
                schema = jsonSchema<GradingQueue>()
            }
            response(HttpStatusCode.PayloadTooLarge.value) {
                description = "The grading queue exceeds the supported bounded query size"
                schema = jsonSchema<ErrorBody>()
            }
        }
    }
    get("/queue/{studentId}") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val entry =
            grading.queueEntry(
                request,
                call.exerciseIdParameter(),
                call.studentIdParameter(),
            ) ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respond(entry)
    }
}
