package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.Expression
import org.jetbrains.exposed.v1.core.LikePattern
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.jdbc.select

internal fun codeQuestionSummarySelect() =
    CodeQuestionRequestsTable.select(
        CodeQuestionRequestsTable.id,
        CodeQuestionRequestsTable.courseId,
        CodeQuestionRequestsTable.studentUserId,
        CodeQuestionRequestsTable.title,
        CodeQuestionRequestsTable.fileCount,
        CodeQuestionRequestsTable.questionCount,
        CodeQuestionRequestsTable.contentBytes,
        CodeQuestionRequestsTable.questionBytes,
        CodeQuestionRequestsTable.createdAtMillis,
        CodeQuestionRequestsTable.updatedAtMillis,
        CodeQuestionRequestsTable.expiresAtMillis,
    )

internal fun codeQuestionUsageSelect() =
    CodeQuestionRequestsTable.select(
        CodeQuestionRequestsTable.id,
        CodeQuestionRequestsTable.courseId,
        CodeQuestionRequestsTable.studentUserId,
        CodeQuestionRequestsTable.contentBytes,
        CodeQuestionRequestsTable.questionBytes,
        CodeQuestionRequestsTable.updatedAtMillis,
        CodeQuestionRequestsTable.expiresAtMillis,
    )

internal fun activeCodeQuestionSummary(
    courseId: Long,
    requestId: String,
    now: Long,
): ResultRow? =
    codeQuestionSummarySelect()
        .where {
            (CodeQuestionRequestsTable.courseId eq courseId) and
                (CodeQuestionRequestsTable.id eq requestId) and
                (CodeQuestionRequestsTable.expiresAtMillis greater now)
        }.firstOrNull()

internal fun codeQuestionSummary(row: ResultRow): CodeQuestionSummary =
    CodeQuestionSummary(
        id = row[CodeQuestionRequestsTable.id],
        studentUserId = row[CodeQuestionRequestsTable.studentUserId],
        studentUsername = null,
        studentName = null,
        participantPageUrl = null,
        title = row[CodeQuestionRequestsTable.title],
        fileCount = row[CodeQuestionRequestsTable.fileCount],
        questionCount = row[CodeQuestionRequestsTable.questionCount],
        contentBytes = row[CodeQuestionRequestsTable.contentBytes],
        createdAtMillis = row[CodeQuestionRequestsTable.createdAtMillis],
        updatedAtMillis = row[CodeQuestionRequestsTable.updatedAtMillis],
        expiresAtMillis = row[CodeQuestionRequestsTable.expiresAtMillis],
    )

internal fun codeQuestionAnnotation(row: ResultRow): CodeQuestionAnnotation =
    CodeQuestionAnnotation(
        id = row[CodeQuestionAnnotationsTable.id],
        fileId = row[CodeQuestionAnnotationsTable.fileId],
        region =
            CodeQuestionRegion(
                startLine = row[CodeQuestionAnnotationsTable.startLine],
                startColumn = row[CodeQuestionAnnotationsTable.startColumn],
                endLine = row[CodeQuestionAnnotationsTable.endLine],
                endColumn = row[CodeQuestionAnnotationsTable.endColumn],
            ),
        markdown = row[CodeQuestionAnnotationsTable.markdown],
    )

internal fun ownedActiveCodeQuestionForUpdate(
    courseId: Long,
    requestId: String,
    studentUserId: Long,
    now: Long,
): ResultRow? =
    codeQuestionSummarySelect()
        .where {
            (CodeQuestionRequestsTable.courseId eq courseId) and
                (CodeQuestionRequestsTable.id eq requestId) and
                (CodeQuestionRequestsTable.studentUserId eq studentUserId) and
                (CodeQuestionRequestsTable.expiresAtMillis greater now)
        }.forUpdate()
        .firstOrNull()

internal fun requireCodeQuestionRevision(
    request: ResultRow,
    expectedUpdatedAtMillis: Long,
) {
    if (request[CodeQuestionRequestsTable.updatedAtMillis] != expectedUpdatedAtMillis) {
        throw CodeQuestionRevisionConflictException()
    }
}

internal fun nextCodeQuestionRevision(
    now: Long,
    request: ResultRow,
): Long {
    val previous = request[CodeQuestionRequestsTable.updatedAtMillis]
    check(previous < JAVASCRIPT_MAX_SAFE_INTEGER) { "code question revision exhausted" }
    return maxOf(now, previous + 1).also { revision ->
        check(revision <= JAVASCRIPT_MAX_SAFE_INTEGER) { "code question revision exceeds the JSON integer range" }
    }
}

internal fun codeQuestionFileManifests(requestId: String): List<CodeQuestionFileManifest> =
    CodeQuestionFilesTable
        .select(
            CodeQuestionFilesTable.id,
            CodeQuestionFilesTable.path,
            CodeQuestionFilesTable.byteSize,
            CodeQuestionFilesTable.lineCount,
            CodeQuestionFilesTable.position,
        ).where { CodeQuestionFilesTable.requestId eq requestId }
        .orderBy(CodeQuestionFilesTable.position to SortOrder.ASC)
        .map {
            CodeQuestionFileManifest(
                id = it[CodeQuestionFilesTable.id],
                path = it[CodeQuestionFilesTable.path],
                byteSize = it[CodeQuestionFilesTable.byteSize],
                lineCount = it[CodeQuestionFilesTable.lineCount],
            )
        }

internal fun Query.lockForCleanup(): Query =
    if (currentDialect is PostgreSQLDialect) {
        forUpdate(
            ForUpdateOption.PostgreSQL.ForUpdate(
                ForUpdateOption.PostgreSQL.MODE.SKIP_LOCKED,
            ),
        )
    } else {
        forUpdate()
    }

internal fun codeQuestionSortExpression(sort: CodeQuestionSort): Expression<*> =
    when (sort.key) {
        CodeQuestionSortKey.QUESTION -> CodeQuestionRequestsTable.title
        CodeQuestionSortKey.FILES -> CodeQuestionRequestsTable.fileCount
        CodeQuestionSortKey.QUESTIONS -> CodeQuestionRequestsTable.questionCount
        CodeQuestionSortKey.EXPIRES -> CodeQuestionRequestsTable.expiresAtMillis
    }

internal fun codeQuestionSortOrder(sort: CodeQuestionSort): SortOrder = if (sort.direction == CodeQuestionSortDirection.ASC) SortOrder.ASC else SortOrder.DESC

private fun <T : Comparable<T>> cursorCondition(
    column: Column<T>,
    value: T,
    id: String,
    direction: CodeQuestionSortDirection,
): Op<Boolean> {
    val beyond = if (direction == CodeQuestionSortDirection.ASC) column greater value else column less value
    val idBeyond =
        if (direction == CodeQuestionSortDirection.ASC) {
            CodeQuestionRequestsTable.id greater id
        } else {
            CodeQuestionRequestsTable.id less id
        }
    return beyond or ((column eq value) and idBeyond)
}

internal fun codeQuestionCursorCondition(
    cursor: Pair<String, String>?,
    sort: CodeQuestionSort,
): Op<Boolean> {
    if (cursor == null) return Op.TRUE
    val (value, id) = cursor
    return when (sort.key) {
        CodeQuestionSortKey.QUESTION -> {
            cursorCondition(CodeQuestionRequestsTable.title, value, id, sort.direction)
        }

        CodeQuestionSortKey.FILES -> {
            cursorCondition(
                CodeQuestionRequestsTable.fileCount,
                value.toIntOrNull() ?: throw InputValidationException("invalid cursor"),
                id,
                sort.direction,
            )
        }

        CodeQuestionSortKey.QUESTIONS -> {
            cursorCondition(
                CodeQuestionRequestsTable.questionCount,
                value.toIntOrNull() ?: throw InputValidationException("invalid cursor"),
                id,
                sort.direction,
            )
        }

        CodeQuestionSortKey.EXPIRES -> {
            cursorCondition(
                CodeQuestionRequestsTable.expiresAtMillis,
                value.toLongOrNull() ?: throw InputValidationException("invalid cursor"),
                id,
                sort.direction,
            )
        }
    }
}

internal fun codeQuestionSearchCondition(
    search: String,
    matchingStudentUserIds: Set<Long>,
): Op<Boolean> {
    val normalized = search.trim().lowercase()
    if (normalized.isEmpty()) return Op.TRUE
    val pattern =
        LikePattern("%", '\\') +
            LikePattern.ofLiteral(normalized) +
            LikePattern("%", '\\')
    val titleMatches = CodeQuestionRequestsTable.title.lowerCase() like pattern
    return if (matchingStudentUserIds.isEmpty()) {
        titleMatches
    } else {
        titleMatches or (CodeQuestionRequestsTable.studentUserId inList matchingStudentUserIds)
    }
}

internal fun codeQuestionCursorValue(
    row: ResultRow,
    sort: CodeQuestionSort,
): String =
    when (sort.key) {
        CodeQuestionSortKey.QUESTION -> row[CodeQuestionRequestsTable.title]
        CodeQuestionSortKey.FILES -> row[CodeQuestionRequestsTable.fileCount].toString()
        CodeQuestionSortKey.QUESTIONS -> row[CodeQuestionRequestsTable.questionCount].toString()
        CodeQuestionSortKey.EXPIRES -> row[CodeQuestionRequestsTable.expiresAtMillis].toString()
    }
