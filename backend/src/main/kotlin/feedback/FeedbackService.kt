package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.configuredView
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Coordinates authorized feedback documents, profile lookup, and email delivery.
 *
 * Document writes preserve revision checks and ownership rules. Email delivery resolves current
 * sender and student addresses before a document can be marked as shared.
 */
class FeedbackService internal constructor(
    documents: DocumentStore,
    mailer: Mailer,
    courses: CourseService,
    databaseDispatcher: CoroutineDispatcher,
    mailDispatcher: CoroutineDispatcher,
) : AutoCloseable {
    private val documentService = FeedbackDocumentService(documents, courses, databaseDispatcher)
    private val delivery = FeedbackDeliveryService(documents, mailer, courses, databaseDispatcher, mailDispatcher)

    fun staff(request: AuthorizedCourseRequest): List<FeedbackStaffMember> =
        request.entry.graders.map { grader ->
            val profile = grader.configuredView()
            FeedbackStaffMember(
                userId = profile.userId,
                username = profile.username,
                fullName = profile.fullName,
                role = profile.role,
                languages = grader.languages,
                feedbackTags = grader.feedbackTags,
                gradingTags = grader.gradingTags,
            )
        }

    internal suspend fun listDocuments(
        request: AuthorizedCourseRequest,
        options: StaffDocumentListOptions,
    ): StaffDocumentPage = documentService.listPage(request, options)

    suspend fun findVisibleStaff(
        courseId: Long,
        documentId: String,
        identity: Identity,
    ): DocumentRecord? = documentService.findVisibleStaff(courseId, documentId, identity)

    suspend fun findSharedForStudent(
        courseId: Long,
        studentId: Long,
        documentId: String,
    ): DocumentRecord? = documentService.findSharedForStudent(courseId, studentId, documentId)

    suspend fun findOwned(
        courseId: Long,
        studentId: Long,
        documentId: String,
        identity: Identity,
    ): DocumentRecord? = documentService.findOwned(courseId, studentId, documentId, identity)

    suspend fun create(
        request: AuthorizedCourseRequest,
        studentId: Long,
        content: String,
    ): CreateDocumentOutcome = documentService.create(request, studentId, content)

    suspend fun update(
        request: AuthorizedCourseRequest,
        studentId: Long,
        documentId: String,
        content: String,
        expectedUpdatedAtMillis: Long,
    ): UpdateDocumentOutcome = documentService.update(request, studentId, documentId, content, expectedUpdatedAtMillis)

    suspend fun delete(
        request: AuthorizedCourseRequest,
        studentId: Long,
        documentId: String,
        expectedUpdatedAtMillis: Long,
    ): DeleteDocumentOutcome = documentService.delete(request, studentId, documentId, expectedUpdatedAtMillis)

    suspend fun sendFeedback(
        request: AuthorizedCourseRequest,
        command: SendFeedbackCommand,
    ): SendFeedbackOutcome = delivery.send(request, command)

    suspend fun sharedDocuments(
        courseId: Long,
        studentId: Long,
        cursor: String?,
    ): StudentDocumentPage = documentService.sharedDocuments(courseId, studentId, cursor)

    override fun close() = delivery.close()
}
