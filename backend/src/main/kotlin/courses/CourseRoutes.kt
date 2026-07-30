package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.encoding.encodeInternalJsonResponse
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.http.studentIdParameter
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.*
import io.ktor.openapi.jsonSchema
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

private fun ApplicationCall.studentSearchLimit(): Int {
    val raw = request.queryParameters["limit"] ?: return DEFAULT_STUDENT_SEARCH_LIMIT
    val limit = raw.toIntOrNull() ?: throw InputValidationException("limit must be an integer")
    validateInput(limit in 1..MAX_STUDENT_SEARCH_PAGE_SIZE) {
        "limit must be between 1 and $MAX_STUDENT_SEARCH_PAGE_SIZE"
    }
    return limit
}

private const val DEFAULT_STUDENT_SEARCH_LIMIT = 50
internal const val MAX_STUDENT_SEARCH_PAGE_SIZE = 50
internal const val MAX_STUDENT_SEARCH_QUERY_CHARS = 100
internal const val MAX_STUDENT_SEARCH_TAGS = CourseConfigurationValidator.MAX_TAGS

private fun ApplicationCall.studentSearchCursor(): Long? =
    request.queryParameters["cursor"]?.let { raw ->
        raw.toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
            ?: throw InputValidationException("cursor is invalid")
    }

private fun ApplicationCall.studentSearchTags(): Set<String> {
    val values =
        request.queryParameters
            .getAll("tag")
            .orEmpty()
    validateInput(values.size <= MAX_STUDENT_SEARCH_TAGS) {
        "tag may be repeated at most $MAX_STUDENT_SEARCH_TAGS times"
    }
    val tags = values.map(String::trim)
    validateInput(tags.all(CourseConfigurationValidator.TAG_SLUG::matches)) {
        "tag must be a valid course tag slug"
    }
    validateInput(tags.distinct().size == tags.size) {
        "tag values must be unique"
    }
    return tags
        .toSet()
}

private fun ApplicationCall.cacheStatus(
    disposition: String,
    freshness: DataFreshness,
) {
    val value =
        when {
            freshness == DataFreshness.STALE || disposition == "stale" -> "Hanami; hit; fwd=stale"
            disposition == "miss" -> "Hanami; fwd=uri-miss"
            else -> "Hanami; hit"
        }
    response.headers.append("Cache-Status", value)
}

@OptIn(ExperimentalKtorApi::class)
internal fun Route.courseRoutes(
    authorizer: CourseAuthorizer,
    courses: CourseService,
) {
    get("/students") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val q =
            call.request.queryParameters["q"]
                ?.trim()
                .orEmpty()
        validateInput(q.length <= MAX_STUDENT_SEARCH_QUERY_CHARS) {
            "q may contain at most $MAX_STUDENT_SEARCH_QUERY_CHARS characters"
        }
        val limit = call.studentSearchLimit()
        val tags = call.studentSearchTags()
        val cursor = call.studentSearchCursor()
        val visibleTags = courses.visibleTags(request).mapTo(mutableSetOf(), CourseTag::slug)
        validateInput(visibleTags.containsAll(tags)) {
            "tag filter contains an unavailable tag"
        }

        val response = courses.searchStudents(request, q, tags, cursor, limit)
        call.cacheStatus(response.cacheDisposition, response.freshness)
        call.respondText(encodeInternalJsonResponse(StudentsResponse.serializer(), response), ContentType.Application.Json)
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Bounded student search results"
                schema = jsonSchema<StudentsResponse>()
            }
        }
    }

    get("/students/{studentId}") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val studentId = call.studentIdParameter()
        val student =
            courses.student(request, studentId)
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respondText(encodeInternalJsonResponse(StudentView.serializer(), student), ContentType.Application.Json)
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Student details"
                schema = jsonSchema<StudentView>()
            }
        }
    }

    get("/students/{studentId}/points") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val studentId = call.studentIdParameter().toString()
        call.respond(courses.studentPointsSummary(request, studentId))
    }

    get("/usertags") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        call.respond(courses.visibleTags(request))
    }

    get("/{lang}/snapshot") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val lang = request.entry.clampLang(call.parameters["lang"])
        val snapshot = courses.snapshot(request, lang)
        call.cacheStatus(snapshot.cacheDisposition, snapshot.freshness)
        call.respond(snapshot)
    }

    get("/{lang}/students/{studentId}/best") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val lang = request.entry.clampLang(call.parameters["lang"])
        val studentId = call.studentIdParameter().toString()
        val snapshot = courses.studentBest(request, lang, studentId)
        call.cacheStatus(snapshot.cacheDisposition, snapshot.freshness)
        call.respond(snapshot)
    }
}
