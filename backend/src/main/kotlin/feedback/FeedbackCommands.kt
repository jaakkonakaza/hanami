package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.auth.Role
import kotlinx.serialization.Serializable

data class SentFeedbackEmail(
    val recipients: List<String>,
    val updatedAtMillis: Long,
)

/**
 * Describes one feedback email and the document revision it may publish.
 *
 * [expectedUpdatedAtMillis] must equal the stored document revision. That revision is marked as
 * shared with the student before the email leaves, so only the first of
 * several concurrent sends mails anything.
 */
data class SendFeedbackCommand(
    val studentId: Long,
    val documentId: String,
    val expectedUpdatedAtMillis: Long,
    val subject: String,
    val html: String,
)

@Serializable
data class FeedbackStaffMember(
    val userId: Long,
    val username: String,
    val fullName: String?,
    val role: Role,
    val languages: List<String>,
    val feedbackTags: List<String>,
    val gradingTags: List<String>,
)

/** Result of validating, stamping, and storing a new feedback document. */
sealed interface CreateDocumentOutcome {
    data class Created(
        val record: DocumentRecord,
    ) : CreateDocumentOutcome

    data class Invalid(
        val detail: String?,
    ) : CreateDocumentOutcome

    data object StudentMissing : CreateDocumentOutcome

    data object StaleCourse : CreateDocumentOutcome
}

/** Result of an ownership-checked optimistic document update. */
sealed interface UpdateDocumentOutcome {
    data class Updated(
        val revision: Long,
    ) : UpdateDocumentOutcome

    data class Invalid(
        val detail: String?,
    ) : UpdateDocumentOutcome

    data object Missing : UpdateDocumentOutcome

    data object RevisionConflict : UpdateDocumentOutcome

    data object StaleCourse : UpdateDocumentOutcome
}

/** Result of an ownership- and course-revision-fenced document deletion. */
sealed interface DeleteDocumentOutcome {
    data object Deleted : DeleteDocumentOutcome

    data object Missing : DeleteDocumentOutcome

    data object RevisionConflict : DeleteDocumentOutcome

    data object StaleCourse : DeleteDocumentOutcome
}

/**
 * Result of resolving recipients, claiming the document revision, and sending feedback.
 *
 * [Sent] means the mailer accepted the message. The returned revision is the shared revision the
 * student can already read; [RevisionConflict] means nothing was mailed.
 */
sealed interface SendFeedbackOutcome {
    data class Sent(
        val email: SentFeedbackEmail,
    ) : SendFeedbackOutcome

    data object SenderEmailMissing : SendFeedbackOutcome

    data object StudentEmailMissing : SendFeedbackOutcome

    data object DocumentMissing : SendFeedbackOutcome

    data object RevisionConflict : SendFeedbackOutcome

    data object StaleCourse : SendFeedbackOutcome
}
