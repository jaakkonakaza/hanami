package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.server.application.ApplicationCall

internal data class GradingPageParameters(
    val limit: Int,
    val cursor: String?,
)

internal fun ApplicationCall.gradingPageParameters(
    additionalParameters: Set<String> = emptySet(),
): GradingPageParameters {
    val query = request.queryParameters
    val allowed = additionalParameters + setOf("limit", "cursor")
    validateInput(query.names().all(allowed::contains)) {
        "unsupported grading query parameter"
    }
    allowed.forEach { name ->
        validateInput(query.getAll(name).orEmpty().size <= 1) {
            "grading query parameters must not be repeated"
        }
    }
    val rawLimit = query["limit"]
    val limit = rawLimit?.toIntOrNull() ?: DEFAULT_GRADING_PAGE_SIZE
    validateInput(rawLimit == null || rawLimit.toIntOrNull() != null) {
        "invalid grading page limit"
    }
    validateGradingPageLimit(limit)
    return GradingPageParameters(limit, query["cursor"])
}
