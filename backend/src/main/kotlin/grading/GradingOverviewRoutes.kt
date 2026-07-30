package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.ErrorBody
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.*
import io.ktor.openapi.jsonSchema
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

internal fun Route.gradingOverviewRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    @OptIn(ExperimentalKtorApi::class)
    get("/grading/overview") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
        when (val outcome = grading.gradingOverview(request.entry.id)) {
            is GradingOverviewReadOutcome.Snapshot -> {
                call.respond(outcome.value)
            }

            is GradingOverviewReadOutcome.TooLarge -> {
                call.respondSafeError(
                    HttpStatusCode.UnprocessableEntity,
                    "grading_overview_too_large",
                    "grading overview ${outcome.dimension} exceed the supported limit of ${outcome.limit}",
                )
            }
        }
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Complete bounded grading overview"
                schema = jsonSchema<GradingOverviewSnapshot>()
            }
            response(HttpStatusCode.UnprocessableEntity.value) {
                description = "The complete overview exceeds a supported aggregate dimension"
                schema = jsonSchema<ErrorBody>()
            }
        }
    }

    @OptIn(ExperimentalKtorApi::class)
    get("/grading/assignments") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val page = call.gradingPageParameters(setOf("assignee", "search", "status"))
        val assignee = call.request.queryParameters["assignee"] ?: "me"
        validateInput(assignee == "me" || assignee == "all") { "assignee must be me or all" }
        if (assignee == "all" && request.role < Role.TEACHER) {
            return@get call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
        }
        val search =
            call.request.queryParameters["search"]
                .orEmpty()
                .trim()
        validateInput(search.length <= MAX_GRADING_SEARCH_CHARS) {
            "assignment search must not exceed $MAX_GRADING_SEARCH_CHARS characters"
        }
        val status =
            when (call.request.queryParameters["status"] ?: "ALL") {
                "ALL" -> AssignmentOverviewStatusFilter.ALL
                "NOT_STARTED" -> AssignmentOverviewStatusFilter.NOT_STARTED
                "DRAFT" -> AssignmentOverviewStatusFilter.DRAFT
                "READY" -> AssignmentOverviewStatusFilter.READY
                "SENT" -> AssignmentOverviewStatusFilter.SENT
                else -> null
            }
        validateInput(status != null) { "invalid assignment status" }
        when (
            val outcome =
                grading.assignmentOverview(
                    request,
                    AssignmentOverviewQuery(
                        includeAllAssignees = assignee == "all",
                        limit = page.limit,
                        cursor = page.cursor,
                        search = search,
                        status = requireNotNull(status),
                    ),
                )
        ) {
            is AssignmentOverviewReadOutcome.Page -> {
                call.respond(outcome.value)
            }

            is AssignmentOverviewReadOutcome.TooLarge -> {
                call.respondSafeError(
                    HttpStatusCode.PayloadTooLarge,
                    "assignment_overview_too_large",
                    "assignment overview exceeds the supported limit of ${outcome.limit}",
                )
            }
        }
    }.describe {
        parameters {
            query("assignee") {
                required = false
                schema = jsonSchema<String>()
            }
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
            query("status") {
                required = false
                schema = jsonSchema<String>()
            }
        }
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Bounded assignment overview page"
                schema = jsonSchema<AssignmentOverviewPage>()
            }
            response(HttpStatusCode.PayloadTooLarge.value) {
                description = "The assignment overview exceeds the supported bounded query size"
                schema = jsonSchema<ErrorBody>()
            }
        }
    }
}
