package fi.aalto.cs.hanami.grading

const val MAX_PUBLICATION_GRADING_DATA_BYTES =
    MAX_ASSESSMENT_BYTES +
        MAX_RUBRIC_TITLE_CHARS * 4 +
        512

/** Marks an error that proves A+ rejected the grade before accepting it. */
interface DefiniteGradePublicationRejection

data class GradePublication(
    val publicationId: String,
    val exerciseId: Long,
    val submitterIds: List<Long>,
    val points: Int,
    val feedbackHtml: String,
    val gradingData: String,
)

data class GradeConfirmation(
    val submissionId: Long,
    val status: String,
    val points: Int,
)

/**
 * Publishes grades to A+ and checks whether a specific publication was accepted.
 *
 * A failure that does not implement [DefiniteGradePublicationRejection] may be ambiguous. Callers
 * may use a positive [confirmation] to record a delivered publication. A missing match cannot
 * prove that a write never arrived. Grade listings may be incomplete or omit publication identity.
 */
interface GradePublisher {
    /**
     * Posts [grade] using [token].
     *
     * A normal return means A+ acknowledged the request. It does not replace durable confirmation
     * when a previous attempt ended with an ambiguous error.
     */
    suspend fun publish(
        token: String,
        grade: GradePublication,
    )

    /** Returns the matching A+ submission when the publication ID and points both agree. */
    suspend fun confirmation(
        token: String,
        grade: GradePublication,
    ): GradeConfirmation?
}
