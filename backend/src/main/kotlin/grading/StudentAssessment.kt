package fi.aalto.cs.hanami.grading

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable

@Serializable
data class StudentAssessmentView(
    val exerciseId: Long,
    val rubricTitle: String,
    val feedbackLanguage: String,
    val totalPoints: Int,
    val unroundedTotal: Double,
    val maxPoints: Int,
    val type: Rubric.Type,
    val aggregation: Rubric.Aggregation,
    val overridden: Boolean,
    val sentAtMillis: Long?,
    val categories: List<CategoryView>,
    val generalFeedback: String,
    val fileAnnotations: Map<String, List<StudentAnnotationView>>,
    val sourceExcerpts: Map<String, SourceExcerpt>,
) {
    @Serializable
    data class CategoryView(
        val id: String,
        val title: Map<String, String>,
        val points: Int?,
        val maxPoints: Int,
        val rating: Assessment.RatingSnapshot? = null,
        val phraseTexts: Map<String, Map<String, String>>,
        val items: List<ItemView>,
        val comment: String,
    )

    @Serializable
    data class ItemView(
        val id: String,
        val content: String,
        val phraseId: String?,
        val tone: String,
    )
}

/**
 * Student-safe, self-contained feedback persisted in A+ grading data.
 *
 * This is an allowlist rather than a redacted [Assessment]: submission membership, optimistic
 * revisions, staff notes, grader identities, and the internal rubric snapshot cannot enter the
 * externally readable payload when new storage fields are added.
 */
@Serializable
data class PublishedAssessmentView(
    @EncodeDefault val schemaVersion: Int = 1,
    val rubricTitle: String,
    val feedbackLanguage: String,
    val totalPoints: Int,
    val unroundedTotal: Double,
    val maxPoints: Int,
    val type: Rubric.Type,
    val aggregation: Rubric.Aggregation,
    val overridden: Boolean,
    val categories: List<StudentAssessmentView.CategoryView>,
    val generalFeedback: String,
    val fileAnnotations: Map<String, List<StudentAnnotationView>>,
    val sourceExcerpts: Map<String, SourceExcerpt>,
)

fun studentAssessmentSummary(row: AssessmentRow): StudentAssessmentSummary {
    val assessment = row.assessment
    val publishedRubric = requireNotNull(assessment.rubricSnapshot)
    val score = scoreRubric(publishedRubric, assessment)
    val sentAtMillis = requireNotNull(row.sentAtMillis) { "sent assessment must have a publication time" }
    return StudentAssessmentSummary(
        assessmentRef = StudentAssessmentRef(sentAtMillis, row.exerciseId, row.studentId).encode(),
        exerciseId = row.exerciseId,
        rubricTitle = publishedRubric.title,
        totalPoints = requireNotNull(score.total) { "sent assessment must have a complete score" },
        maxPoints = score.maxPoints,
        sentAtMillis = sentAtMillis,
    )
}

/** Annotation returned to students. It omits staff-only data and grader identity. */
@Serializable
data class StudentAnnotationView(
    val id: String,
    val region: AnnotationRegion,
    val markdown: String,
    val tone: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val categoryId: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val phraseId: String? = null,
)

fun publishedAssessmentView(row: AssessmentRow): PublishedAssessmentView {
    val studentView = studentAssessmentView(row.exerciseId, row)
    return PublishedAssessmentView(
        rubricTitle = studentView.rubricTitle,
        feedbackLanguage = studentView.feedbackLanguage,
        totalPoints = studentView.totalPoints,
        unroundedTotal = studentView.unroundedTotal,
        maxPoints = studentView.maxPoints,
        type = studentView.type,
        aggregation = studentView.aggregation,
        overridden = studentView.overridden,
        categories = studentView.categories,
        generalFeedback = studentView.generalFeedback,
        fileAnnotations = studentView.fileAnnotations,
        sourceExcerpts = studentView.sourceExcerpts,
    )
}

fun studentAssessmentView(
    exerciseId: Long,
    row: AssessmentRow,
): StudentAssessmentView {
    val assessment = row.assessment
    val publishedRubric = requireNotNull(assessment.rubricSnapshot)
    val score = scoreRubric(publishedRubric, assessment)
    val categoryScores = score.categories.associateBy(CategoryScore::categoryId)
    val visibleFileAnnotations =
        assessment.fileAnnotations
            .mapValues { (_, annotations) ->
                annotations.filterNot(FileAnnotation::staffOnly).map(FileAnnotation::studentAnnotationView)
            }.filterValues { it.isNotEmpty() }
    val visibleAnnotationIds =
        visibleFileAnnotations.values
            .flatten()
            .mapTo(mutableSetOf(), StudentAnnotationView::id)
    return StudentAssessmentView(
        exerciseId = exerciseId,
        rubricTitle = publishedRubric.title,
        feedbackLanguage = requireNotNull(assessment.feedbackLanguage) { "sent assessment must have a feedback language" },
        totalPoints = requireNotNull(score.total) { "sent assessment must have a complete score" },
        unroundedTotal = requireNotNull(score.unroundedTotal) { "sent assessment must have a complete score" },
        maxPoints = score.maxPoints,
        type = publishedRubric.type,
        aggregation = publishedRubric.aggregation,
        overridden = score.overridden,
        sentAtMillis = row.sentAtMillis,
        categories =
            publishedRubric.categories.map { category ->
                val selection = assessment.selections[category.id]
                val phraseById = category.phrases.associateBy { it.id }
                val categoryScore = requireNotNull(categoryScores[category.id])
                val referencedPhraseIds =
                    selection
                        ?.items
                        .orEmpty()
                        .filter { it.content.isBlank() }
                        .mapNotNullTo(mutableSetOf()) { it.phraseId }
                StudentAssessmentView.CategoryView(
                    id = category.id,
                    title = category.title,
                    points = categoryScore.points,
                    maxPoints = categoryScore.maxPoints,
                    rating = selection?.rating,
                    phraseTexts =
                        referencedPhraseIds.associateWith { phraseId ->
                            requireNotNull(phraseById[phraseId]).text
                        },
                    items =
                        selection
                            ?.items
                            .orEmpty()
                            .map { item ->
                                StudentAssessmentView.ItemView(
                                    id = item.id,
                                    content = item.content,
                                    phraseId = item.phraseId,
                                    tone = item.tone,
                                )
                            },
                    comment = selection?.comment.orEmpty(),
                )
            },
        generalFeedback = assessment.generalFeedback,
        fileAnnotations = visibleFileAnnotations,
        sourceExcerpts = assessment.sourceExcerpts.filterKeys(visibleAnnotationIds::contains),
    )
}

internal fun FileAnnotation.studentAnnotationView(): StudentAnnotationView =
    StudentAnnotationView(
        id = id,
        region = region,
        markdown = markdown,
        tone = tone,
        categoryId = categoryId,
        phraseId = phraseId,
    )
