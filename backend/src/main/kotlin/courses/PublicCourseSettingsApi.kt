package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.ForbiddenException
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.http.parseStrongNumericEtag
import fi.aalto.cs.hanami.http.positiveLongParameterOrNull
import fi.aalto.cs.hanami.http.requireToken
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.Responses
import io.ktor.openapi.jsonSchema
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi

private val preconditionRequired = HttpStatusCode(428, "Precondition Required")

fun Route.publicCourseSettingsApiRoutes(
    sessions: SessionService,
    settings: CourseSettingsService,
) {
    route("/courses/{courseId}/settings") {
        @OptIn(ExperimentalKtorApi::class)
        get {
            val courseId =
                call.positiveLongParameterOrNull("courseId")
                    ?: return@get call.respondApiV1Error(HttpStatusCode.BadRequest, "invalid_path", "Invalid course id")
            call.requireTeacherWithoutCourseDisclosure(sessions, courseId)
            val entry = settings.get(courseId)
            call.response.headers.append(HttpHeaders.ETag, "\"${entry.revision}\"")
            call.respond(entry.publicSettings())
        }.describe {
            operationId = "getCourseSettings"
            tag("courses")
            parameters {
                path("courseId") {
                    schema = jsonSchema<Long>()
                }
            }
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Current course settings"
                    schema = jsonSchema<CourseSettingsDocumentV1>()
                    headers {
                        header(HttpHeaders.ETag) {
                            required = true
                            schema = jsonSchema<String>()
                        }
                    }
                }
                publicApiErrorResponses(includeWriteErrors = false)
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        put {
            val courseId =
                call.positiveLongParameterOrNull("courseId")
                    ?: return@put call.respondApiV1Error(HttpStatusCode.BadRequest, "invalid_path", "Invalid course id")
            val token = call.requireTeacherWithoutCourseDisclosure(sessions, courseId)
            val current = settings.get(courseId)
            val ifMatch = call.request.headers[HttpHeaders.IfMatch]
            val expectedRevision = parseStrongNumericEtag(ifMatch)
            if (ifMatch == null) {
                return@put call.respondApiV1Error(preconditionRequired, "precondition_required", "If-Match is required")
            }
            if (expectedRevision == null) {
                return@put call.respondApiV1Error(
                    HttpStatusCode.BadRequest,
                    "invalid_revision",
                    "If-Match must contain one strong numeric ETag",
                )
            }
            if (expectedRevision != current.revision) {
                return@put call.respondRevisionConflict()
            }
            val update = call.receiveSettingsUpdate() ?: return@put
            if (update.slug != current.slug) {
                return@put call.respondApiV1Error(
                    HttpStatusCode.BadRequest,
                    "validation_failed",
                    "Request validation failed",
                    listOf(ApiIssueV1("$.slug", "immutable_field", "Course slug cannot be changed")),
                )
            }
            val replaced =
                try {
                    settings.replaceValidated(
                        courseId,
                        token,
                        expectedRevision,
                        update.configuration(current),
                    )
                } catch (error: CourseConfigurationValidationException) {
                    return@put call.respondApiV1Error(
                        HttpStatusCode.BadRequest,
                        "validation_failed",
                        "Request validation failed",
                        listOf(ApiIssueV1(error.path, "invalid_value", error.message ?: "Invalid course settings")),
                    )
                } catch (error: CourseGraderValidationException) {
                    return@put call.respondApiV1Error(
                        HttpStatusCode.BadRequest,
                        "validation_failed",
                        "Request validation failed",
                        listOf(ApiIssueV1("$.graders", "invalid_value", error.message ?: "Invalid grader")),
                    )
                } catch (_: RevisionConflictException) {
                    return@put call.respondRevisionConflict()
                }
            call.response.headers.append(HttpHeaders.ETag, "\"${replaced.revision}\"")
            call.respond(replaced.publicSettings())
        }.describe {
            operationId = "replaceCourseSettings"
            tag("courses")
            parameters {
                path("courseId") {
                    schema = jsonSchema<Long>()
                }
                header(HttpHeaders.IfMatch) {
                    required = true
                    schema = jsonSchema<String>()
                }
            }
            requestBody {
                required = true
                schema = jsonSchema<CourseSettingsUpdateV1>()
            }
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Updated course settings"
                    schema = jsonSchema<CourseSettingsDocumentV1>()
                    headers {
                        header(HttpHeaders.ETag) {
                            required = true
                            schema = jsonSchema<String>()
                        }
                    }
                }
                publicApiErrorResponses(includeWriteErrors = true)
            }
        }
    }
}

private fun Responses.Builder.publicApiErrorResponses(includeWriteErrors: Boolean) {
    val statuses =
        buildList {
            add(HttpStatusCode.BadRequest)
            add(HttpStatusCode.Unauthorized)
            add(HttpStatusCode.Forbidden)
            add(HttpStatusCode.NotFound)
            add(HttpStatusCode.BadGateway)
            add(HttpStatusCode.InternalServerError)
            if (includeWriteErrors) {
                add(HttpStatusCode.Conflict)
                add(HttpStatusCode.PreconditionFailed)
                add(HttpStatusCode.PayloadTooLarge)
                add(HttpStatusCode.UnsupportedMediaType)
                add(preconditionRequired)
            }
        }
    statuses.forEach { status ->
        response(status.value) {
            description = status.description
            schema = jsonSchema<ApiErrorEnvelopeV1>()
        }
    }
}

private suspend fun ApplicationCall.respondRevisionConflict() =
    respondApiV1Error(
        HttpStatusCode.PreconditionFailed,
        "revision_conflict",
        "Course settings changed since they were read",
    )

private suspend fun ApplicationCall.requireTeacherWithoutCourseDisclosure(
    sessions: SessionService,
    courseId: Long,
): String {
    val token = requireToken()
    val role = sessions.identify(token).roleFor(courseId)
    if (role < Role.TEACHER) throw ForbiddenException(courseId, role)
    return token
}
