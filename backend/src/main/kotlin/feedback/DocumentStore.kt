package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.feedback.persistence.DocumentsTable
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.ids.isUniqueViolation
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

internal sealed interface DocumentCreateStoreOutcome {
    data class Created(
        val record: DocumentRecord,
    ) : DocumentCreateStoreOutcome

    data object StaleCourse : DocumentCreateStoreOutcome
}

internal sealed interface DocumentUpdateStoreOutcome {
    data class Updated(
        val revision: Long,
    ) : DocumentUpdateStoreOutcome

    data object NotUpdated : DocumentUpdateStoreOutcome

    data object StaleCourse : DocumentUpdateStoreOutcome
}

internal data class DocumentUpdateRequest(
    val courseId: Long,
    val studentId: Long,
    val documentId: String,
    val content: String,
    val expectedUpdatedAtMillis: Long,
    val expectedCourseRevision: Long,
    val allowedAuthorUserId: Long? = null,
)

internal sealed interface DocumentDeleteStoreOutcome {
    data object Deleted : DocumentDeleteStoreOutcome

    data object NotDeleted : DocumentDeleteStoreOutcome

    data object StaleCourse : DocumentDeleteStoreOutcome
}

internal class DocumentStore(
    private val db: Database,
    private val newDocumentId: () -> String = HanamiIds::generate,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun find(
        courseId: Long,
        documentId: String,
    ): DocumentRecord? =
        transaction(db) {
            DocumentsTable
                .selectAll()
                .where { (DocumentsTable.courseId eq courseId) and (DocumentsTable.id eq documentId) }
                .firstOrNull()
                ?.let {
                    DocumentRecord(
                        id = it[DocumentsTable.id],
                        studentId = it[DocumentsTable.studentId],
                        authorUserId = it[DocumentsTable.authorUserId],
                        content = it[DocumentsTable.content],
                        updatedAtMillis = it[DocumentsTable.updatedAtMillis],
                    )
                }
        }

    fun isCourseRevisionCurrent(
        courseId: Long,
        expectedCourseRevision: Long,
    ): Boolean =
        transaction(db) {
            CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)
        }

    fun create(
        courseId: Long,
        studentId: Long,
        authorUserId: Long,
        content: String,
        expectedCourseRevision: Long,
    ): DocumentCreateStoreOutcome {
        repeat(HanamiIds.CREATE_ATTEMPTS) { _ ->
            val id = newDocumentId().also { generatedId -> check(HanamiIds.isValid(generatedId)) { "generated an invalid Hanami id" } }
            val updatedAtMillis = currentDocumentRevision()
            val summary = DocumentSummaryExtractor.summarize(id, content)
            try {
                val outcome =
                    transaction(db) {
                        if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                            return@transaction DocumentCreateStoreOutcome.StaleCourse
                        }
                        DocumentsTable.insert {
                            it[DocumentsTable.id] = id
                            it[DocumentsTable.courseId] = courseId
                            it[DocumentsTable.studentId] = studentId
                            it[DocumentsTable.authorUserId] = authorUserId
                            it.setDocumentContent(content, summary, updatedAtMillis)
                        }
                        DocumentCreateStoreOutcome.Created(
                            DocumentRecord(id, studentId, authorUserId, content, updatedAtMillis),
                        )
                    }
                if (outcome is DocumentCreateStoreOutcome.StaleCourse) return outcome
                return outcome
            } catch (error: ExposedSQLException) {
                if (!error.isUniqueViolation()) throw error
            }
        }
        error("could not allocate a unique document id in ${HanamiIds.CREATE_ATTEMPTS} attempts")
    }

    fun update(request: DocumentUpdateRequest): DocumentUpdateStoreOutcome =
        transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(request.courseId, request.expectedCourseRevision)) {
                return@transaction DocumentUpdateStoreOutcome.StaleCourse
            }
            val summary = DocumentSummaryExtractor.summarize(request.documentId, request.content)
            val updatedAtMillis = nextDocumentRevision(request.expectedUpdatedAtMillis)
            val updated =
                DocumentsTable.update({
                    scoped(request.courseId, request.studentId) and
                        (DocumentsTable.id eq request.documentId) and
                        (DocumentsTable.updatedAtMillis eq request.expectedUpdatedAtMillis) and
                        (request.allowedAuthorUserId?.let { DocumentsTable.authorUserId eq it } ?: Op.TRUE)
                }) {
                    it.setDocumentContent(request.content, summary, updatedAtMillis)
                } == 1
            if (updated) {
                DocumentUpdateStoreOutcome.Updated(updatedAtMillis)
            } else {
                DocumentUpdateStoreOutcome.NotUpdated
            }
        }

    /** Withdraws an unsent share only in the same course generation and document revision. */
    fun updateAfterFailedDelivery(
        courseId: Long,
        studentId: Long,
        documentId: String,
        content: String,
        expectedUpdatedAtMillis: Long,
        expectedCourseRevision: Long,
    ): Long? =
        transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                return@transaction null
            }
            val summary = DocumentSummaryExtractor.summarize(documentId, content)
            val updatedAtMillis = nextDocumentRevision(expectedUpdatedAtMillis)
            updatedAtMillis.takeIf { _ ->
                DocumentsTable.update({
                    scoped(courseId, studentId) and
                        (DocumentsTable.id eq documentId) and
                        (DocumentsTable.updatedAtMillis eq expectedUpdatedAtMillis)
                }) {
                    it.setDocumentContent(content, summary, updatedAtMillis)
                } == 1
            }
        }

    fun delete(
        courseId: Long,
        studentId: Long,
        documentId: String,
        expectedUpdatedAtMillis: Long,
        expectedCourseRevision: Long,
        allowedAuthorUserId: Long? = null,
    ): DocumentDeleteStoreOutcome =
        transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                return@transaction DocumentDeleteStoreOutcome.StaleCourse
            }
            if (
                DocumentsTable.deleteWhere {
                    scoped(courseId, studentId) and
                        (DocumentsTable.id eq documentId) and
                        (DocumentsTable.updatedAtMillis eq expectedUpdatedAtMillis) and
                        (allowedAuthorUserId?.let { DocumentsTable.authorUserId eq it } ?: Op.TRUE)
                } > 0
            ) {
                DocumentDeleteStoreOutcome.Deleted
            } else {
                DocumentDeleteStoreOutcome.NotDeleted
            }
        }

    fun listStaffPage(query: StaffDocumentPageQuery): StoredStaffDocumentPage {
        val cursor = StaffDocumentCursorCodec.decode(query)
        return transaction(db) {
            val filters =
                (DocumentsTable.courseId eq query.courseId) and
                    (query.ownerUserId?.let { DocumentsTable.authorUserId eq it } ?: Op.TRUE) and
                    (query.studentId?.let { DocumentsTable.studentId eq it } ?: Op.TRUE) and
                    (query.hasContent?.let { DocumentsTable.hasContent eq it } ?: Op.TRUE) and
                    staffCursorCondition(cursor, query)
            val statement =
                DocumentsTable
                    .select(
                        DocumentsTable.id,
                        DocumentsTable.studentId,
                        DocumentsTable.title,
                        DocumentsTable.commentCount,
                        DocumentsTable.sharedWithStudent,
                        DocumentsTable.updatedAtMillis,
                    ).where { filters }
            val order =
                if (query.direction == StaffDocumentDirection.ASC) {
                    SortOrder.ASC
                } else {
                    SortOrder.DESC
                }
            when (query.sort) {
                StaffDocumentSort.MODIFIED -> {
                    statement.orderBy(
                        DocumentsTable.updatedAtMillis to order,
                        DocumentsTable.id to order,
                    )
                }

                StaffDocumentSort.TITLE -> {
                    statement.orderBy(
                        DocumentsTable.title to order,
                        DocumentsTable.id to order,
                    )
                }

                StaffDocumentSort.COMMENTS -> {
                    statement.orderBy(
                        DocumentsTable.commentCount to order,
                        DocumentsTable.id to order,
                    )
                }
            }
            val rows = statement.limit(query.limit + 1).toList()
            val page = rows.take(query.limit)
            StoredStaffDocumentPage(
                items = page.map(::decodeStaffSummary),
                nextCursor =
                    page
                        .lastOrNull()
                        ?.takeIf { rows.size > query.limit }
                        ?.let { row ->
                            StaffDocumentCursorCodec.encode(
                                staffCursorValue(row, query.sort),
                                row[DocumentsTable.id],
                                query,
                            )
                        },
            )
        }
    }

    fun listSharedPage(
        courseId: Long,
        studentId: Long,
        after: StudentDocumentCursor?,
    ): StudentDocumentPage =
        transaction(db) {
            val cursorCondition =
                after?.let { cursor ->
                    (DocumentsTable.updatedAtMillis less cursor.updatedAtMillis) or
                        (
                            (DocumentsTable.updatedAtMillis eq cursor.updatedAtMillis) and
                                (DocumentsTable.id less cursor.id)
                        )
                } ?: Op.TRUE
            val rows =
                DocumentsTable
                    .select(
                        DocumentsTable.id,
                        DocumentsTable.title,
                        DocumentsTable.studentCommentCount,
                        DocumentsTable.updatedAtMillis,
                    ).where {
                        scoped(courseId, studentId) and
                            (DocumentsTable.sharedWithStudent eq true) and
                            cursorCondition
                    }.orderBy(
                        DocumentsTable.updatedAtMillis to SortOrder.DESC,
                        DocumentsTable.id to SortOrder.DESC,
                    ).limit(STUDENT_DOCUMENT_PAGE_SIZE + 1)
                    .map { row ->
                        StudentDocumentSummary(
                            id = row[DocumentsTable.id],
                            title = row[DocumentsTable.title],
                            commentCount = row[DocumentsTable.studentCommentCount],
                            updatedAtMillis = row[DocumentsTable.updatedAtMillis],
                        )
                    }
            StudentDocumentPage(
                items = rows.take(STUDENT_DOCUMENT_PAGE_SIZE),
                nextCursor =
                    rows
                        .getOrNull(STUDENT_DOCUMENT_PAGE_SIZE - 1)
                        ?.let { StudentDocumentCursor(it.updatedAtMillis, it.id).encode() }
                        .takeIf { rows.size > STUDENT_DOCUMENT_PAGE_SIZE },
            )
        }

    private fun scoped(
        courseId: Long,
        studentId: Long,
    ): Op<Boolean> = (DocumentsTable.courseId eq courseId) and (DocumentsTable.studentId eq studentId)

    private fun decodeStaffSummary(row: ResultRow) =
        StoredStaffDocumentSummary(
            id = row[DocumentsTable.id],
            studentId = row[DocumentsTable.studentId],
            title = row[DocumentsTable.title],
            commentCount = row[DocumentsTable.commentCount],
            sharedWithStudent = row[DocumentsTable.sharedWithStudent],
            updatedAtMillis = row[DocumentsTable.updatedAtMillis],
        )

    private fun staffCursorCondition(
        cursor: StaffDocumentCursor?,
        query: StaffDocumentPageQuery,
    ): Op<Boolean> {
        cursor ?: return Op.TRUE
        val primary =
            when (query.sort) {
                StaffDocumentSort.MODIFIED -> {
                    val value = requireNotNull(cursor.value.toLongOrNull())
                    if (query.direction == StaffDocumentDirection.ASC) {
                        DocumentsTable.updatedAtMillis greater value
                    } else {
                        DocumentsTable.updatedAtMillis less value
                    }
                }

                StaffDocumentSort.TITLE -> {
                    if (query.direction == StaffDocumentDirection.ASC) {
                        DocumentsTable.title greater cursor.value
                    } else {
                        DocumentsTable.title less cursor.value
                    }
                }

                StaffDocumentSort.COMMENTS -> {
                    val value = requireNotNull(cursor.value.toIntOrNull())
                    if (query.direction == StaffDocumentDirection.ASC) {
                        DocumentsTable.commentCount greater value
                    } else {
                        DocumentsTable.commentCount less value
                    }
                }
            }
        val equalPrimary =
            when (query.sort) {
                StaffDocumentSort.MODIFIED -> DocumentsTable.updatedAtMillis eq requireNotNull(cursor.value.toLongOrNull())
                StaffDocumentSort.TITLE -> DocumentsTable.title eq cursor.value
                StaffDocumentSort.COMMENTS -> DocumentsTable.commentCount eq requireNotNull(cursor.value.toIntOrNull())
            }
        val idAfter =
            if (query.direction == StaffDocumentDirection.ASC) {
                DocumentsTable.id greater cursor.id
            } else {
                DocumentsTable.id less cursor.id
            }
        return primary or (equalPrimary and idAfter)
    }

    private fun staffCursorValue(
        row: ResultRow,
        sort: StaffDocumentSort,
    ): String =
        when (sort) {
            StaffDocumentSort.MODIFIED -> row[DocumentsTable.updatedAtMillis].toString()
            StaffDocumentSort.TITLE -> row[DocumentsTable.title]
            StaffDocumentSort.COMMENTS -> row[DocumentsTable.commentCount].toString()
        }

    private fun currentDocumentRevision(): Long =
        nowMillis().also { revision ->
            check(revision in 0..JAVASCRIPT_MAX_SAFE_INTEGER) {
                "document revision is outside the JavaScript-safe integer range"
            }
        }

    private fun nextDocumentRevision(previous: Long): Long {
        check(previous in 0 until JAVASCRIPT_MAX_SAFE_INTEGER) {
            "document revision cannot be advanced"
        }
        return maxOf(currentDocumentRevision(), previous + 1)
    }

    private fun UpdateBuilder<*>.setDocumentContent(
        content: String,
        summary: StoredDocumentSummary,
        updatedAtMillis: Long,
    ) {
        this[DocumentsTable.content] = content
        this[DocumentsTable.title] = summary.title
        this[DocumentsTable.commentCount] = summary.commentCount
        this[DocumentsTable.studentCommentCount] = summary.studentCommentCount
        this[DocumentsTable.hasContent] = summary.hasContent
        this[DocumentsTable.sharedWithStudent] = summary.sharedWithStudent
        this[DocumentsTable.updatedAtMillis] = updatedAtMillis
    }
}
