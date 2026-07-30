package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.exerciseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.http.studentIdParameter
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.Serializable

internal fun Route.gradingAssignmentRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    route("/assignments") {
        @OptIn(ExperimentalKtorApi::class)
        get {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val page = call.gradingPageParameters()
            call.respond(
                grading.assignments(
                    request,
                    call.exerciseIdParameter(),
                    page.limit,
                    page.cursor,
                ),
            )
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
            }
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Bounded exercise assignment page"
                    schema = jsonSchema<GradingAssignmentPage>()
                }
            }
        }
        get("/{studentId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val assignment =
                grading.assignment(
                    request,
                    call.exerciseIdParameter(),
                    call.studentIdParameter(),
                ) ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            call.respond(assignment)
        }
        put {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
            val changes = call.receive<List<AssignmentPutEntry>>()
            when (grading.setAssignments(request, call.exerciseIdParameter(), changes)) {
                SetAssignmentsOutcome.Applied -> {
                    call.respond(HttpStatusCode.NoContent)
                }

                SetAssignmentsOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }
            }
        }
        post("/auto") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
            val exerciseId = call.exerciseIdParameter()
            val body = call.receive<AutoAssignBody>()
            when (val outcome = grading.autoAssign(request, exerciseId, body.replaceExisting)) {
                is AutoAssignOutcome.Assigned -> {
                    call.respond(AutoAssignResult(outcome.assignmentCount))
                }

                AutoAssignOutcome.MissingRubric -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found", "no rubric")
                }

                AutoAssignOutcome.Conflict -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_assignments")
                }

                AutoAssignOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }
            }
        }
    }
}

@Serializable
data class AutoAssignResult(
    val assignmentCount: Int,
)
