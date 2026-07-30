package fi.aalto.cs.hanami.submissions

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.exerciseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.http.submissionIdParameter
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.JsonSchema
import io.ktor.openapi.JsonType
import io.ktor.openapi.jsonSchema
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

internal fun Route.submissionRoutes(
    authorizer: CourseAuthorizer,
    submissionContent: SubmissionContentService,
) {
    get("/submissions/{submissionId}/content") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val exerciseId = call.exerciseIdParameter()
        when (
            val result =
                submissionContent.staffContent(
                    request,
                    exerciseId,
                    call.submissionIdParameter(),
                )
        ) {
            is SubmissionContentAccess.Found -> call.respond(result.content)
            SubmissionContentAccess.NotFound -> call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            SubmissionContentAccess.Forbidden -> error("staff submission access cannot be forbidden")
        }
    }

    @OptIn(ExperimentalKtorApi::class)
    get("/submissions/{submissionId}/archive") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        when (
            val result =
                submissionContent.staffArchive(
                    request,
                    call.exerciseIdParameter(),
                    call.submissionIdParameter(),
                )
        ) {
            is SubmissionArchiveAccess.Found -> {
                val archive = result.archive
                call.response.header(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Attachment
                        .withParameter(ContentDisposition.Parameters.FileName, archive.filename)
                        .toString(),
                )
                call.respondOutputStream(ContentType.Application.Zip) { archive.writeTo(this) }
            }

            SubmissionArchiveAccess.NotFound -> {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            }
        }
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Submission archive"
                ContentType.Application.Zip {
                    schema = JsonSchema(type = JsonType.STRING, format = "binary")
                }
                headers {
                    header(HttpHeaders.ContentDisposition) {
                        required = true
                        schema = jsonSchema<String>()
                    }
                }
            }
        }
    }
}

internal fun Route.studentSubmissionRoutes(
    authorizer: CourseAuthorizer,
    submissionContent: SubmissionContentService,
) {
    get("/my/submissions/{submissionId}") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
        when (val result = submissionContent.studentContent(request, call.submissionIdParameter())) {
            is SubmissionContentAccess.Found -> call.respond(result.content)
            SubmissionContentAccess.Forbidden -> call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
            SubmissionContentAccess.NotFound -> call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        }
    }
}
