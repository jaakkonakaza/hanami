package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall

internal fun ApplicationCall.gradingQueueQuery(): GradingQueueQuery {
    val query = request.queryParameters
    validateGradingQueueParameterShape(query)
    val parsedAssignee = parseGradingQueueAssignee(query["assignee"])
    return GradingQueueQuery(
        limit = parseGradingQueueLimit(query["limit"]),
        cursor = query["cursor"],
        search = parseGradingQueueSearch(query["search"]),
        assignee = parsedAssignee.filter,
        assigneeUserId = parsedAssignee.userId,
        status = parseGradingQueueStatus(query["status"]),
        sort = parseGradingQueueSort(query["sort"]),
        direction = parseGradingQueueDirection(query["direction"]),
        anchorStudentId = parseGradingQueueAnchor(query["anchorStudentId"]),
        scope = parseGradingQueueScope(query["scope"]),
    )
}

private val gradingQueueParameters =
    setOf(
        "limit",
        "cursor",
        "search",
        "assignee",
        "status",
        "sort",
        "direction",
        "anchorStudentId",
        "scope",
    )

private fun validateGradingQueueParameterShape(query: Parameters) {
    validateInput(query.names().all(gradingQueueParameters::contains)) {
        "unsupported grading queue query parameter"
    }
    gradingQueueParameters.forEach { name ->
        validateInput(query.getAll(name).orEmpty().size <= 1) {
            "grading queue query parameters must not be repeated"
        }
    }
}

private fun parseGradingQueueLimit(rawLimit: String?): Int {
    val limit = rawLimit?.toIntOrNull() ?: DEFAULT_GRADING_PAGE_SIZE
    validateInput(rawLimit == null || rawLimit.toIntOrNull() != null) {
        "invalid grading page limit"
    }
    validateGradingPageLimit(limit)
    return limit
}

private fun parseGradingQueueSearch(rawSearch: String?): String {
    val search = rawSearch.orEmpty().trim()
    validateInput(search.length <= MAX_GRADING_SEARCH_CHARS) {
        "grading queue search must not exceed $MAX_GRADING_SEARCH_CHARS characters"
    }
    return search
}

private data class ParsedGradingQueueAssignee(
    val filter: GradingQueueAssigneeFilter,
    val userId: Long?,
)

private fun parseGradingQueueAssignee(raw: String?): ParsedGradingQueueAssignee {
    val rawAssignee = raw ?: "all"
    val assigneeUserId =
        rawAssignee
            .takeUnless { it == "all" || it == "unassigned" }
            ?.toLongOrNull()
    validateInput(
        rawAssignee == "all" ||
            rawAssignee == "unassigned" ||
            assigneeUserId?.isJavaScriptSafePositiveInteger() == true,
    ) {
        "invalid grading queue assignee"
    }
    val filter =
        when (rawAssignee) {
            "all" -> GradingQueueAssigneeFilter.ALL
            "unassigned" -> GradingQueueAssigneeFilter.UNASSIGNED
            else -> GradingQueueAssigneeFilter.USER
        }
    return ParsedGradingQueueAssignee(filter, assigneeUserId)
}

private fun parseGradingQueueStatus(raw: String?): GradingQueueStatusFilter =
    when (raw ?: "ALL") {
        "ALL" -> GradingQueueStatusFilter.ALL
        "NOT_STARTED" -> GradingQueueStatusFilter.NOT_STARTED
        "DRAFT" -> GradingQueueStatusFilter.DRAFT
        "READY" -> GradingQueueStatusFilter.READY
        "SENT" -> GradingQueueStatusFilter.SENT
        else -> invalidGradingQueueParameter("invalid grading queue status")
    }

private fun parseGradingQueueSort(raw: String?): GradingQueueSort =
    when (raw ?: "students") {
        "students" -> GradingQueueSort.STUDENTS
        "submission" -> GradingQueueSort.SUBMISSION
        "points" -> GradingQueueSort.POINTS
        "assignee" -> GradingQueueSort.ASSIGNEE
        "status" -> GradingQueueSort.STATUS
        "student-id" -> GradingQueueSort.STUDENT_ID
        else -> invalidGradingQueueParameter("invalid grading queue sort")
    }

private fun parseGradingQueueDirection(raw: String?): GradingQueueSortDirection =
    when (raw ?: "asc") {
        "asc" -> GradingQueueSortDirection.ASC
        "desc" -> GradingQueueSortDirection.DESC
        else -> invalidGradingQueueParameter("invalid grading queue sort direction")
    }

private fun parseGradingQueueAnchor(rawAnchor: String?): Long? {
    val anchorStudentId = rawAnchor?.toLongOrNull()
    validateInput(rawAnchor == null || anchorStudentId?.isJavaScriptSafePositiveInteger() == true) {
        "invalid grading queue anchor"
    }
    return anchorStudentId
}

private fun parseGradingQueueScope(raw: String?): GradingQueueScope =
    when (raw ?: "all") {
        "all" -> GradingQueueScope.ALL
        "workspace" -> GradingQueueScope.WORKSPACE
        else -> invalidGradingQueueParameter("invalid grading queue scope")
    }

private fun invalidGradingQueueParameter(message: String): Nothing {
    validateInput(false) { message }
    error("unreachable")
}
