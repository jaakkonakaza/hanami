package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.Connection

internal class CodeQuestionReadStore(
    private val database: Database,
    private val dispatcher: CoroutineDispatcher,
    private val nowMillis: () -> Long,
) {
    suspend fun listMine(
        courseId: Long,
        studentUserId: Long,
    ): List<CodeQuestionSummary> =
        withContext(dispatcher) {
            val now = nowMillis()
            transaction(database) {
                codeQuestionSummarySelect()
                    .where {
                        (CodeQuestionRequestsTable.courseId eq courseId) and
                            (CodeQuestionRequestsTable.studentUserId eq studentUserId) and
                            (CodeQuestionRequestsTable.expiresAtMillis greater now)
                    }.orderBy(CodeQuestionRequestsTable.createdAtMillis to SortOrder.DESC)
                    .map(::codeQuestionSummary)
            }
        }

    suspend fun listCourse(
        courseId: Long,
        cursor: String?,
        limit: Int,
        sort: CodeQuestionSort,
        search: String = "",
        matchingStudentUserIds: Set<Long> = emptySet(),
    ): CodeQuestionListResponse =
        withContext(dispatcher) {
            validateInput(limit in 1..CodeQuestionLimits.MAX_LIST_PAGE_SIZE) {
                "limit must be between 1 and ${CodeQuestionLimits.MAX_LIST_PAGE_SIZE}"
            }
            val normalizedSearch = search.trim().lowercase()
            val decoded = cursor?.let { CodeQuestionCursorCodec.decode(it, sort, normalizedSearch) }
            val now = nowMillis()
            transaction(database) {
                val rows =
                    codeQuestionSummarySelect()
                        .where {
                            (CodeQuestionRequestsTable.courseId eq courseId) and
                                (CodeQuestionRequestsTable.expiresAtMillis greater now) and
                                codeQuestionSearchCondition(normalizedSearch, matchingStudentUserIds) and
                                codeQuestionCursorCondition(decoded, sort)
                        }.orderBy(
                            codeQuestionSortExpression(sort) to codeQuestionSortOrder(sort),
                            CodeQuestionRequestsTable.id to codeQuestionSortOrder(sort),
                        ).limit(limit + 1)
                        .toList()
                val page = rows.take(limit)
                CodeQuestionListResponse(
                    items = page.map(::codeQuestionSummary),
                    nextCursor =
                        rows.getOrNull(limit)?.let {
                            CodeQuestionCursorCodec.encode(
                                codeQuestionCursorValue(page.last(), sort),
                                page.last()[CodeQuestionRequestsTable.id],
                                sort,
                                normalizedSearch,
                            )
                        },
                )
            }
        }

    suspend fun detail(
        courseId: Long,
        requestId: String,
        allowedStudentUserId: Long?,
    ): StoredCodeQuestionDetail? =
        withContext(dispatcher) {
            val now = nowMillis()
            transaction(
                db = database,
                transactionIsolation = Connection.TRANSACTION_REPEATABLE_READ,
            ) {
                val request =
                    activeCodeQuestionSummary(courseId, requestId, now)
                        ?.takeIf {
                            allowedStudentUserId == null ||
                                it[CodeQuestionRequestsTable.studentUserId] == allowedStudentUserId
                        } ?: return@transaction null
                val files = codeQuestionFileManifests(requestId)
                val questions =
                    CodeQuestionAnnotationsTable
                        .selectAll()
                        .where { CodeQuestionAnnotationsTable.requestId eq requestId }
                        .orderBy(CodeQuestionAnnotationsTable.position to SortOrder.ASC)
                        .map(::codeQuestionAnnotation)
                StoredCodeQuestionDetail(codeQuestionSummary(request), files, questions)
            }
        }

    suspend fun file(
        courseId: Long,
        requestId: String,
        fileId: String,
        allowedStudentUserId: Long?,
    ): StoredCodeQuestionFile? =
        withContext(dispatcher) {
            val now = nowMillis()
            transaction(database) {
                (CodeQuestionRequestsTable innerJoin CodeQuestionFilesTable)
                    .select(
                        CodeQuestionRequestsTable.id,
                        CodeQuestionFilesTable.id,
                        CodeQuestionFilesTable.path,
                        CodeQuestionFilesTable.content,
                    ).where {
                        (CodeQuestionRequestsTable.courseId eq courseId) and
                            (CodeQuestionRequestsTable.id eq requestId) and
                            (CodeQuestionRequestsTable.expiresAtMillis greater now) and
                            (
                                allowedStudentUserId?.let {
                                    CodeQuestionRequestsTable.studentUserId eq it
                                } ?: org.jetbrains.exposed.v1.core.Op.TRUE
                            ) and
                            (CodeQuestionFilesTable.id eq fileId)
                    }.firstOrNull()
                    ?.let {
                        StoredCodeQuestionFile(
                            id = it[CodeQuestionFilesTable.id],
                            path = it[CodeQuestionFilesTable.path],
                            content = it[CodeQuestionFilesTable.content],
                        )
                    }
            }
        }
}
