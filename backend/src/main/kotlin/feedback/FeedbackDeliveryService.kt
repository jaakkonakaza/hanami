package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import org.slf4j.Logger
import org.slf4j.LoggerFactory

private const val MAX_EMAIL_SUBJECT_CHARS = 200
private const val MAX_EMAIL_BODY_CHARS = 1_000_000

internal class FeedbackDeliveryService(
    private val documents: DocumentStore,
    private val mailer: Mailer,
    private val courses: CourseService,
    private val databaseDispatcher: CoroutineDispatcher,
    private val mailDispatcher: CoroutineDispatcher,
) : AutoCloseable {
    suspend fun send(
        request: AuthorizedCourseRequest,
        command: SendFeedbackCommand,
    ): SendFeedbackOutcome {
        validateInput(command.subject.isNotBlank()) { "subject must not be blank" }
        validateInput(command.subject.length <= MAX_EMAIL_SUBJECT_CHARS) { "subject is too long" }
        validateInput(command.subject.none { it == '\r' || it == '\n' }) { "subject must not contain line breaks" }
        validateInput(command.html.isNotBlank()) { "email body must not be blank" }
        validateInput(command.html.length <= MAX_EMAIL_BODY_CHARS) { "email body is too long" }
        validateInput(HanamiIds.isValid(command.documentId)) { "invalid document id" }
        val senderEmail =
            request.identity.email?.takeIf(String::isNotBlank)
                ?: return SendFeedbackOutcome.SenderEmailMissing
        val courseId = request.entry.id
        val document =
            withContext(databaseDispatcher) {
                documents.find(courseId, command.documentId)
            }
        if (document == null ||
            document.studentId != command.studentId ||
            !request.identity.mayAccess(courseId, document)
        ) {
            val current =
                withContext(databaseDispatcher) {
                    documents.isCourseRevisionCurrent(courseId, request.entry.revision)
                }
            return if (current) SendFeedbackOutcome.DocumentMissing else SendFeedbackOutcome.StaleCourse
        }
        if (document.updatedAtMillis != command.expectedUpdatedAtMillis) {
            return SendFeedbackOutcome.RevisionConflict
        }
        val studentEmail =
            courses
                .verifyCurrentEnrollment(request, command.studentId)
                ?.email
                ?.takeIf(String::isNotBlank)
                ?: return SendFeedbackOutcome.StudentEmailMissing
        return claimAndDeliver(request, command, document, studentEmail, senderEmail)
    }

    override fun close() = mailer.close()

    private suspend fun claimAndDeliver(
        request: AuthorizedCourseRequest,
        command: SendFeedbackCommand,
        document: DocumentRecord,
        studentEmail: String,
        senderEmail: String,
    ): SendFeedbackOutcome {
        val claim =
            when (val outcome = claimShare(request, document)) {
                is ShareClaimOutcome.Claimed -> outcome.claim
                ShareClaimOutcome.RevisionConflict -> return SendFeedbackOutcome.RevisionConflict
                ShareClaimOutcome.StaleCourse -> return SendFeedbackOutcome.StaleCourse
            }
        val recipients = listOf(studentEmail, senderEmail).distinct()
        deliver(recipients, command, senderEmail, claim)
        return SendFeedbackOutcome.Sent(SentFeedbackEmail(recipients, claim.revision))
    }

    /**
     * Claims the send by publishing the emailed revision before any mail leaves.
     *
     * The compare-and-set is also the sharing a successful send promises, so whoever loses it must
     * report a conflict instead of mailing the same revision again.
     */
    private suspend fun claimShare(
        request: AuthorizedCourseRequest,
        record: DocumentRecord,
    ): ShareClaimOutcome {
        val courseId = request.entry.id
        val shared = markShared(record.content)
        val outcome =
            withContext(databaseDispatcher) {
                documents.update(
                    DocumentUpdateRequest(
                        courseId = courseId,
                        studentId = record.studentId,
                        documentId = record.id,
                        content = shared,
                        expectedUpdatedAtMillis = record.updatedAtMillis,
                        expectedCourseRevision = request.entry.revision,
                        allowedAuthorUserId =
                            request.identity.userId.takeIf {
                                request.identity.roleFor(courseId) < Role.TEACHER
                            },
                    ),
                )
            }
        return when (outcome) {
            is DocumentUpdateStoreOutcome.Updated -> {
                ShareClaimOutcome.Claimed(
                    ShareClaim(
                        courseId = courseId,
                        courseRevision = request.entry.revision,
                        record = record,
                        revision = outcome.revision,
                    ),
                )
            }

            DocumentUpdateStoreOutcome.NotUpdated -> {
                ShareClaimOutcome.RevisionConflict
            }

            DocumentUpdateStoreOutcome.StaleCourse -> {
                ShareClaimOutcome.StaleCourse
            }
        }
    }

    private suspend fun deliver(
        recipients: List<String>,
        command: SendFeedbackCommand,
        senderEmail: String,
        claim: ShareClaim,
    ) {
        try {
            withContext(mailDispatcher) {
                mailer.send(recipients, command.subject, command.html, replyTo = senderEmail)
            }
        } catch (error: MailUnavailableException) {
            releaseShare(claim)
            throw error
        } catch (error: MailSendException) {
            logger.error(
                "Document {} stays shared because its feedback email may still have reached the student",
                claim.record.id,
                error,
            )
            throw error
        }
    }

    private suspend fun releaseShare(claim: ShareClaim) {
        val released =
            withContext(databaseDispatcher) {
                documents.updateAfterFailedDelivery(
                    claim.courseId,
                    claim.record.studentId,
                    claim.record.id,
                    claim.record.content,
                    claim.revision,
                    claim.courseRevision,
                )
            }
        if (released == null) {
            logger.warn("Document {} changed before an unsent feedback email could withdraw its share", claim.record.id)
        }
    }

    private data class ShareClaim(
        val courseId: Long,
        val courseRevision: Long,
        val record: DocumentRecord,
        val revision: Long,
    )

    private sealed interface ShareClaimOutcome {
        data class Claimed(
            val claim: ShareClaim,
        ) : ShareClaimOutcome

        data object RevisionConflict : ShareClaimOutcome

        data object StaleCourse : ShareClaimOutcome
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(FeedbackDeliveryService::class.java)
    }
}

internal fun markShared(content: String): String {
    val document =
        runCatching { Json.parseToJsonElement(content).jsonObject }
            .getOrElse { throw IllegalStateException("stored document is not valid JSON") }
    return buildJsonObject {
        for ((key, value) in document) if (key != "sharedWithStudent") put(key, value)
        put("sharedWithStudent", JsonPrimitive(true))
    }.toString()
}
