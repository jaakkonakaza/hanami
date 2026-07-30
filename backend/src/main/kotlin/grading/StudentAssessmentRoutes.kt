package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

internal fun Route.studentAssessmentRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    @OptIn(ExperimentalKtorApi::class)
    get("/my/assessments") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
        call.respond(
            grading.studentAssessments(
                request.entry.id,
                request.identity.userId,
                call.request.queryParameters["cursor"],
            ),
        )
    }.describe {
        parameters {
            query("cursor") {
                required = false
                schema = jsonSchema<String>()
            }
        }
    }

    get("/my/assessments/{assessmentRef}") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
        val assessment =
            grading.studentAssessment(
                request.entry.id,
                request.identity.userId,
                call.parameters["assessmentRef"],
            ) ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respond(assessment)
    }
}
