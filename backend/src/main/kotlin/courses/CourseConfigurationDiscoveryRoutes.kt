package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.encoding.encodeInternalJsonResponse
import fi.aalto.cs.hanami.http.authenticatedIdentity
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.requireToken
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.validation.InputValidationException
import io.ktor.http.*
import io.ktor.openapi.jsonSchema
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

@OptIn(ExperimentalKtorApi::class)
internal fun Route.courseConfigurationDiscoveryRoutes(
    sessions: SessionService,
    settings: CourseSettingsService,
) {
    route("/course-configurations") {
        get {
            val identity = call.authenticatedIdentity(sessions)
            if (identity.teacherCourses.isEmpty()) {
                return@get call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
            }
            val query = call.courseDiscoveryQuery()
            val response =
                settings.discoverConfigurations(
                    identity = identity,
                    afterCourseId = query.afterCourseId,
                    limit = query.limit,
                    search = query.search,
                )
            call.respondText(
                encodeInternalJsonResponse(
                    CourseConfigurationDiscoveryResponse.serializer(),
                    response,
                ),
                ContentType.Application.Json,
            )
        }.describe {
            courseDiscoveryParameters()
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Bounded course configuration discovery page"
                    schema = jsonSchema<CourseConfigurationDiscoveryResponse>()
                }
            }
        }

        get("/{courseId}/draft-context") {
            val courseId = call.courseIdParameter()
            val identity = call.authenticatedIdentity(sessions)
            if (courseId !in identity.teacherCourses) {
                return@get call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
            }
            val configured = settings.find(courseId)
            val context =
                if (configured != null) {
                    CourseDraftContext(
                        tags = configured.tags,
                        ltiLoginUrl = configured.ltiLoginUrl,
                        templateStatus = settings.templateStatus(courseId),
                    )
                } else {
                    val metadata = settings.upstreamMetadata(courseId, call.requireToken())
                    CourseDraftContext(
                        tags = metadata.tags.toCourseTags(),
                        ltiLoginUrl = metadata.ltiLoginUrl,
                        templateStatus = settings.templateStatus(courseId),
                    )
                }
            call.respondText(encodeInternalJsonResponse(CourseDraftContext.serializer(), context), ContentType.Application.Json)
        }.describe {
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Course configuration draft context"
                    schema = jsonSchema<CourseDraftContext>()
                }
            }
        }

        post("/{courseId}/grader-profile") {
            val courseId = call.courseIdParameter()
            val token = call.requireToken()
            val identity = call.authenticatedIdentity(sessions)
            if (courseId !in identity.teacherCourses) {
                return@post call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
            }
            val email = call.receive<EmailBody>().email
            call.respond(settings.configuredGraderByEmail(courseId, email, token))
        }

        post("/{courseId}/grader-profiles") {
            val courseId = call.courseIdParameter()
            val token = call.requireToken()
            val identity = call.authenticatedIdentity(sessions)
            if (courseId !in identity.teacherCourses) {
                return@post call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
            }
            call.respond(settings.configuredGraderProfiles(courseId, call.receive<GraderIdsBody>().userIds, token))
        }

        @OptIn(ExperimentalKtorApi::class)
        post {
            val token = call.requireToken()
            val identity = call.authenticatedIdentity(sessions)
            val rawBody = call.receive<JsonObject>()
            val body =
                try {
                    Json.decodeFromJsonElement<CourseConfigurationCreateBody>(rawBody)
                } catch (error: SerializationException) {
                    throw InputValidationException("course configuration request is invalid", error)
                }
            if (body.courseId !in identity.teacherCourses ||
                (body.copyFromCourseId != null && body.copyFromCourseId !in identity.teacherCourses)
            ) {
                return@post call.respondSafeError(HttpStatusCode.Forbidden, "forbidden")
            }
            if (settings.exists(body.courseId)) {
                return@post call.respondSafeError(HttpStatusCode.Conflict, "already_configured")
            }
            val created = settings.createCourse(identity, token, body, "courseConfigUrl" in rawBody)
            call.respond(HttpStatusCode.Created, created.versioned())
        }.describe {
            requestBody {
                required = true
                schema = jsonSchema<CourseConfigurationCreateBody>()
            }
        }
    }
}
