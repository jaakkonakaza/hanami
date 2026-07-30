package fi.aalto.cs.hanami.grading

import kotlinx.serialization.Serializable

/**
 * Client-owned assessment fields.
 *
 * Persisted snapshots, member lists, derived ratings, structure hashes, and author stamps are
 * deliberately absent. The server derives them from current trusted state on every save.
 */
@Serializable
data class AssessmentDraft(
    val rubricRevision: Long? = null,
    val submissionId: Long? = null,
    val feedbackLanguage: String? = null,
    val selections: Map<String, AssessmentSelectionDraft> = emptyMap(),
    val fileAnnotations: Map<String, List<FileAnnotationDraft>> = emptyMap(),
    val sourceExcerpts: Map<String, SourceExcerpt> = emptyMap(),
    val generalFeedback: String = "",
    val staffNotes: String = "",
    val finalGrade: Int? = null,
) {
    fun toAssessment(): Assessment =
        Assessment(
            rubricRevision = rubricRevision,
            submissionId = submissionId,
            feedbackLanguage = feedbackLanguage,
            selections = selections.mapValues { (_, selection) -> selection.toAssessment() },
            fileAnnotations =
                fileAnnotations.mapValues { (_, annotations) ->
                    annotations.map(FileAnnotationDraft::toFileAnnotation)
                },
            sourceExcerpts = sourceExcerpts,
            generalFeedback = generalFeedback,
            staffNotes = staffNotes,
            finalGrade = finalGrade,
        )
}

@Serializable
data class AssessmentSelectionDraft(
    val items: List<AssessmentItemDraft> = emptyList(),
    val pointsOverride: Int? = null,
    val comment: String = "",
    val grade: Int? = null,
    val ratingId: String? = null,
    val reviewed: Boolean = false,
) {
    fun toAssessment(): Assessment.CategorySelection =
        Assessment.CategorySelection(
            items = items.map(AssessmentItemDraft::toAssessment),
            pointsOverride = pointsOverride,
            comment = comment,
            grade = grade,
            ratingId = ratingId,
            reviewed = reviewed,
        )
}

@Serializable
data class AssessmentItemDraft(
    val id: String,
    val phraseId: String? = null,
    val tone: String = "note",
    val content: String = "",
) {
    fun toAssessment(): Assessment.GeneralItem =
        Assessment.GeneralItem(
            id = id,
            phraseId = phraseId,
            tone = tone,
            content = content,
        )
}
