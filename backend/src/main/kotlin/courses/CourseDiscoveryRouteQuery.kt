package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.server.application.ApplicationCall

internal data class CourseDiscoveryQuery(
    val afterCourseId: Long?,
    val limit: Int,
    val search: String?,
)

private val courseDiscoveryParameterNames = setOf("cursor", "limit", "q")

internal fun ApplicationCall.courseDiscoveryQuery(): CourseDiscoveryQuery {
    val query = request.queryParameters
    validateInput(query.names().all(courseDiscoveryParameterNames::contains)) {
        "unsupported course discovery query parameter"
    }
    courseDiscoveryParameterNames.forEach { name ->
        validateInput(query.getAll(name).orEmpty().size <= 1) {
            "course discovery query parameters must not be repeated"
        }
    }
    val cursor =
        query["cursor"]?.let { raw ->
            raw.toLongOrNull()?.takeIf(Long::isJavaScriptSafePositiveInteger)
                ?: throw InputValidationException("cursor is invalid")
        }
    val limit =
        query["limit"]?.let { raw ->
            raw.toIntOrNull() ?: throw InputValidationException("limit must be an integer")
        } ?: DEFAULT_COURSE_PAGE_SIZE
    validateInput(limit in 1..MAX_COURSE_PAGE_SIZE) {
        "limit must be between 1 and $MAX_COURSE_PAGE_SIZE"
    }
    val search =
        query["q"]
            ?.trim()
            ?.takeIf(String::isNotEmpty)
    validateInput(search == null || search.length <= MAX_COURSE_SEARCH_CHARS) {
        "q is too long"
    }
    return CourseDiscoveryQuery(cursor, limit, search)
}
