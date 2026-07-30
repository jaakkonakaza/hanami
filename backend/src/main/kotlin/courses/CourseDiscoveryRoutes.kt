package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.encoding.encodeInternalJsonResponse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.frontendIdentityOrNull
import fi.aalto.cs.hanami.http.requireToken
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

@OptIn(ExperimentalKtorApi::class)
internal fun Route.courseDiscoveryRoutes(
    sessions: SessionService,
    courseSettings: CourseSettingsService,
) {
    get("/courses") {
        val token = call.requireToken()
        val identity = call.frontendIdentityOrNull() ?: sessions.identify(token)
        val query = call.courseDiscoveryQuery()
        val response =
            courseSettings.visibleCourses(
                identity = identity,
                token = token,
                afterCourseId = query.afterCourseId,
                limit = query.limit,
                search = query.search,
            )
        call.respondText(encodeInternalJsonResponse(CoursesResponse.serializer(), response), ContentType.Application.Json)
    }.describe {
        courseDiscoveryParameters()
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Bounded visible course page"
                schema = jsonSchema<CoursesResponse>()
            }
        }
    }

    get("/courses/{courseId}/catalog") {
        val token = call.requireToken()
        val identity = call.frontendIdentityOrNull() ?: sessions.identify(token)
        val course =
            courseSettings.visibleCourse(identity, token, call.courseIdParameter())
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respondText(encodeInternalJsonResponse(CourseResponse.serializer(), course), ContentType.Application.Json)
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Visible course details"
                schema = jsonSchema<CourseResponse>()
            }
        }
    }

    get("/courses/by-slug/{slug}") {
        val token = call.requireToken()
        val identity = call.frontendIdentityOrNull() ?: sessions.identify(token)
        val course =
            courseSettings.visibleCourseBySlug(identity, token, call.validCourseSlug())
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respondText(encodeInternalJsonResponse(CourseResponse.serializer(), course), ContentType.Application.Json)
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Visible course details"
                schema = jsonSchema<CourseResponse>()
            }
        }
    }
}

@OptIn(ExperimentalKtorApi::class)
internal fun Route.publicCourseDiscoveryRoute(
    courseSettings: CourseSettingsService,
) {
    get("/courses/all") {
        val query = call.courseDiscoveryQuery()
        val response =
            courseSettings.publicCourses(
                afterCourseId = query.afterCourseId,
                limit = query.limit,
                search = query.search,
            )
        call.respondText(encodeInternalJsonResponse(AllCoursesResponse.serializer(), response), ContentType.Application.Json)
    }.describe {
        courseDiscoveryParameters()
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Bounded public course page"
                schema = jsonSchema<AllCoursesResponse>()
            }
        }
    }

    get("/courses/all/{slug}") {
        val course =
            courseSettings.publicCourseBySlug(call.validCourseSlug())
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respondText(encodeInternalJsonResponse(PublicCourseResponse.serializer(), course), ContentType.Application.Json)
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Public course details"
                schema = jsonSchema<PublicCourseResponse>()
            }
        }
    }
}

@OptIn(ExperimentalKtorApi::class)
internal fun io.ktor.openapi.Operation.Builder.courseDiscoveryParameters() {
    parameters {
        query("cursor") {
            required = false
            schema = jsonSchema<String>()
        }
        query("limit") {
            required = false
            schema = jsonSchema<Int>()
        }
        query("q") {
            required = false
            schema = jsonSchema<String>()
        }
    }
}

private fun io.ktor.server.application.ApplicationCall.validCourseSlug(): String {
    val slug = requireNotNull(parameters["slug"])
    validateInput(
        slug.length <= 100 &&
            CourseConfigurationValidator.SLUG_PATTERN.matches(slug),
    ) {
        "invalid course slug"
    }
    return slug
}
