package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.StudentDisplayLookupException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

internal class FeedbackDocumentService(
    private val documents: DocumentStore,
    private val courses: CourseService,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    private val logger = LoggerFactory.getLogger(FeedbackDocumentService::class.java)

    suspend fun listPage(
        request: AuthorizedCourseRequest,
        options: StaffDocumentListOptions,
    ): StaffDocumentPage {
        val page =
            withContext(databaseDispatcher) {
                val courseId = request.entry.id
                documents.listStaffPage(
                    StaffDocumentPageQuery(
                        courseId = courseId,
                        ownerUserId =
                            request.identity.userId.takeIf {
                                request.identity.roleFor(courseId) < Role.TEACHER
                            },
                        studentId = options.studentId,
                        hasContent = options.hasContent,
                        sort = options.sort,
                        direction = options.direction,
                        limit = options.limit,
                        cursor = options.cursor,
                    ),
                )
            }
        val studentIds = page.items.mapTo(linkedSetOf()) { it.studentId }
        val students =
            try {
                courses.resolveStudentDisplay(request, studentIds)
            } catch (error: StudentDisplayLookupException) {
                logger.warn("Could not complete feedback document enrichment with A+ student data", error.cause)
                error.resolved
            }
        return StaffDocumentPage(
            items =
                page.items.map { summary ->
                    StaffDocumentSummary(
                        id = summary.id,
                        studentId = summary.studentId,
                        student = students[summary.studentId]?.toStaffDocumentStudent(),
                        title = summary.title,
                        commentCount = summary.commentCount,
                        sharedWithStudent = summary.sharedWithStudent,
                        updatedAtMillis = summary.updatedAtMillis,
                    )
                },
            nextCursor = page.nextCursor,
        )
    }

    suspend fun findVisibleStaff(
        courseId: Long,
        documentId: String,
        identity: Identity,
    ): DocumentRecord? =
        withContext(databaseDispatcher) {
            val record = documents.find(courseId, documentId) ?: return@withContext null
            val role = identity.roleFor(courseId)
            record.takeIf {
                role >= Role.TEACHER ||
                    (role == Role.ASSISTANT && record.authorUserId == identity.userId)
            }
        }

    suspend fun findSharedForStudent(
        courseId: Long,
        studentId: Long,
        documentId: String,
    ): DocumentRecord? =
        withContext(databaseDispatcher) {
            documents.find(courseId, documentId)?.takeIf { record ->
                record.studentId == studentId && DocumentSummaryExtractor.isShared(record.content)
            }
        }

    suspend fun findOwned(
        courseId: Long,
        studentId: Long,
        documentId: String,
        identity: Identity,
    ): DocumentRecord? =
        withContext(databaseDispatcher) {
            documents.find(courseId, documentId)?.takeIf { record ->
                record.studentId == studentId && identity.mayAccess(courseId, record)
            }
        }

    suspend fun create(
        request: AuthorizedCourseRequest,
        studentId: Long,
        content: String,
    ): CreateDocumentOutcome {
        val draft =
            runCatching { StoredDocumentValidator.validate(content, studentId) }
                .getOrElse { return CreateDocumentOutcome.Invalid(it.message) }
        if (courses.verifyCurrentEnrollment(request, studentId) == null) {
            return CreateDocumentOutcome.StudentMissing
        }
        return withContext(databaseDispatcher) {
            val authorUserId = request.identity.userId
            val stamped =
                runCatching { DocumentAuthorStamping.stamp(draft, null, authorUserId) }
                    .getOrElse { return@withContext CreateDocumentOutcome.Invalid(it.message) }
            when (
                val outcome =
                    documents.create(
                        request.entry.id,
                        studentId,
                        authorUserId,
                        stamped,
                        request.entry.revision,
                    )
            ) {
                is DocumentCreateStoreOutcome.Created -> CreateDocumentOutcome.Created(outcome.record)
                DocumentCreateStoreOutcome.StaleCourse -> CreateDocumentOutcome.StaleCourse
            }
        }
    }

    suspend fun update(
        request: AuthorizedCourseRequest,
        studentId: Long,
        documentId: String,
        content: String,
        expectedUpdatedAtMillis: Long,
    ): UpdateDocumentOutcome =
        withContext(databaseDispatcher) {
            val courseId = request.entry.id
            val current = documents.find(courseId, documentId)
            val mayAccess =
                current != null &&
                    current.studentId == studentId &&
                    request.identity.mayAccess(courseId, current)
            if (!mayAccess) {
                return@withContext if (documents.isCourseRevisionCurrent(courseId, request.entry.revision)) {
                    UpdateDocumentOutcome.Missing
                } else {
                    UpdateDocumentOutcome.StaleCourse
                }
            }
            val draft =
                runCatching { StoredDocumentValidator.validate(content, studentId) }
                    .getOrElse { return@withContext UpdateDocumentOutcome.Invalid(it.message) }
            val stamped =
                runCatching {
                    DocumentAuthorStamping.stamp(
                        draft,
                        current.content,
                        request.identity.userId,
                    )
                }.getOrElse { return@withContext UpdateDocumentOutcome.Invalid(it.message) }
            when (
                val outcome =
                    documents.update(
                        DocumentUpdateRequest(
                            courseId = courseId,
                            studentId = studentId,
                            documentId = documentId,
                            content = stamped,
                            expectedUpdatedAtMillis = expectedUpdatedAtMillis,
                            expectedCourseRevision = request.entry.revision,
                            allowedAuthorUserId =
                                request.identity.userId.takeIf {
                                    request.identity.roleFor(courseId) < Role.TEACHER
                                },
                        ),
                    )
            ) {
                is DocumentUpdateStoreOutcome.Updated -> {
                    UpdateDocumentOutcome.Updated(outcome.revision)
                }

                DocumentUpdateStoreOutcome.NotUpdated -> {
                    UpdateDocumentOutcome.RevisionConflict
                }

                DocumentUpdateStoreOutcome.StaleCourse -> {
                    UpdateDocumentOutcome.StaleCourse
                }
            }
        }

    suspend fun delete(
        request: AuthorizedCourseRequest,
        studentId: Long,
        documentId: String,
        expectedUpdatedAtMillis: Long,
    ): DeleteDocumentOutcome =
        withContext(databaseDispatcher) {
            val courseId = request.entry.id
            val current = documents.find(courseId, documentId)
            val mayAccess =
                current != null &&
                    current.studentId == studentId &&
                    request.identity.mayAccess(courseId, current)
            if (!mayAccess) {
                return@withContext if (documents.isCourseRevisionCurrent(courseId, request.entry.revision)) {
                    DeleteDocumentOutcome.Missing
                } else {
                    DeleteDocumentOutcome.StaleCourse
                }
            }
            when (
                documents.delete(
                    courseId,
                    studentId,
                    documentId,
                    expectedUpdatedAtMillis,
                    request.entry.revision,
                    allowedAuthorUserId =
                        request.identity.userId.takeIf {
                            request.identity.roleFor(courseId) < Role.TEACHER
                        },
                )
            ) {
                DocumentDeleteStoreOutcome.Deleted -> DeleteDocumentOutcome.Deleted
                DocumentDeleteStoreOutcome.NotDeleted -> DeleteDocumentOutcome.RevisionConflict
                DocumentDeleteStoreOutcome.StaleCourse -> DeleteDocumentOutcome.StaleCourse
            }
        }

    suspend fun sharedDocuments(
        courseId: Long,
        studentId: Long,
        cursor: String?,
    ): StudentDocumentPage =
        withContext(databaseDispatcher) {
            documents.listSharedPage(courseId, studentId, StudentDocumentCursor.parse(cursor))
        }
}

internal fun Identity.mayAccess(
    courseId: Long,
    record: DocumentRecord,
): Boolean = roleFor(courseId) >= Role.TEACHER || record.authorUserId == userId
