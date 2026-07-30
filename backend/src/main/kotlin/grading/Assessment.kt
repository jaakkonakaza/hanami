package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.FileAnnotationLocationInvariant
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Assessment(
    val rubricRevision: Long? = null,
    val rubricStructureHash: String? = null,
    val rubricSnapshot: Rubric? = null,
    val submissionId: Long? = null,
    val memberIds: List<Long> = emptyList(),
    val feedbackLanguage: String? = null,
    val selections: Map<String, CategorySelection> = emptyMap(),
    val fileAnnotations: Map<String, List<FileAnnotation>> = emptyMap(),
    val sourceExcerpts: Map<String, SourceExcerpt> = emptyMap(),
    val generalFeedback: String = "",
    val staffNotes: String = "",
    val finalGrade: Int? = null,
) {
    @Serializable
    data class CategorySelection(
        val items: List<GeneralItem> = emptyList(),
        val pointsOverride: Int? = null,
        val comment: String = "",
        val grade: Int? = null,
        val ratingId: String? = null,
        val rating: RatingSnapshot? = null,
        val reviewed: Boolean = false,
    )

    @Serializable
    data class RatingSnapshot(
        val title: Map<String, String>,
        val descriptor: Map<String, String>,
        val points: Int,
        val maxPoints: Int,
    )

    @Serializable
    data class GeneralItem(
        val id: String,
        val phraseId: String? = null,
        val tone: String = "note",
        val content: String = "",
        val authorUserId: Long? = null,
    )

    fun validate() {
        validateInput(finalGrade?.let { it in 0..MAX_GRADING_POINTS } != false) {
            "assessment finalGrade must be in 0..$MAX_GRADING_POINTS"
        }
        validateInput(
            feedbackLanguage == null || CourseConfigurationValidator.LANGUAGE_SLUG.matches(feedbackLanguage),
        ) {
            "assessment feedbackLanguage must be a language slug"
        }
        validateInput(selections.keys.all(HanamiIds::isValid)) {
            "assessment category ids must be generated Hanami ids"
        }
        selections.forEach { (categoryId, selection) ->
            validateInput(selection.pointsOverride?.let { it in 0..MAX_GRADING_POINTS } != false) {
                "assessment pointsOverride in $categoryId must be in 0..$MAX_GRADING_POINTS"
            }
            validateInput(selection.grade?.let { it in 0..MAX_GRADING_POINTS } != false) {
                "assessment grade in $categoryId must be in 0..$MAX_GRADING_POINTS"
            }
            selection.rating?.let { rating ->
                validateInput(rating.maxPoints in 1..MAX_GRADING_POINTS) {
                    "assessment rating maxPoints in $categoryId must be in 1..$MAX_GRADING_POINTS"
                }
                validateInput(rating.points in 0..rating.maxPoints) {
                    "assessment rating points in $categoryId must be in 0..${rating.maxPoints}"
                }
            }
        }
        val items = selections.values.flatMap(CategorySelection::items)
        validateInput(
            items.all { item -> HanamiIds.isValid(item.id) && item.phraseId?.let(HanamiIds::isValid) != false },
        ) {
            "assessment item and phrase ids must be generated Hanami ids"
        }
        validateInput(items.all { it.tone in Rubric.PHRASE_TONES }) {
            "assessment item tones must be supported"
        }
        validateInput(items.all { it.authorUserId?.isJavaScriptSafePositiveInteger() != false }) {
            "assessment item author user ids must be positive safe integers"
        }
        validateInput(items.map(GeneralItem::id).distinct().size == items.size) {
            "assessment item ids must be unique"
        }
        val annotationIds =
            fileAnnotations.flatMap { (fileKey, annotationsForFile) ->
                FileAnnotationLocationInvariant.validateFileKey(fileKey)
                annotationsForFile.map(FileAnnotation::validate)
            }
        val annotationIdSet = annotationIds.toSet()
        validateInput(annotationIdSet.size == annotationIds.size) {
            "assessment annotation ids must be unique"
        }
        validateInput(sourceExcerpts.keys.all(HanamiIds::isValid)) {
            "source excerpt keys must be generated annotation ids"
        }
        validateInput(sourceExcerpts.keys.all(annotationIdSet::contains)) {
            "source excerpts must reference assessment annotations"
        }
        val annotationsById =
            fileAnnotations.values
                .flatten()
                .associateBy(FileAnnotation::id)
        sourceExcerpts.forEach { (annotationId, excerpt) ->
            excerpt.validate()
            val annotation = requireNotNull(annotationsById[annotationId])
            validateInput(excerpt.covers(annotation.region)) {
                "source excerpt must contain its annotation region"
            }
        }
    }

    fun withStampedAuthors(
        previous: Assessment?,
        editorUserId: Long,
    ): Assessment {
        val knownAnnotations =
            previous
                ?.fileAnnotations
                ?.values
                ?.flatten()
                ?.associate { annotation -> annotation.id to annotation.authorUserId }
                .orEmpty()
        val knownItems =
            previous
                ?.selections
                ?.values
                ?.flatMap { it.items }
                ?.associate { it.id to it.authorUserId }
                .orEmpty()
        return copy(
            fileAnnotations =
                fileAnnotations.mapValues { (_, annotations) ->
                    annotations.map { annotation ->
                        annotation.withAuthor(
                            if (annotation.id in knownAnnotations) {
                                knownAnnotations[annotation.id]
                            } else {
                                editorUserId
                            },
                        )
                    }
                },
            selections =
                selections.mapValues { (_, selection) ->
                    selection.copy(
                        items =
                            selection.items.map { item ->
                                item.copy(
                                    authorUserId =
                                        if (item.id in knownItems) {
                                            knownItems[item.id]
                                        } else {
                                            editorUserId
                                        },
                                )
                            },
                    )
                },
        )
    }

    companion object {
        private val json = Json

        fun parse(raw: String): Assessment = json.decodeFromString(serializer(), raw).also(Assessment::validate)

        fun encode(assessment: Assessment): String {
            assessment.validate()
            return json.encodeToString(serializer(), assessment)
        }
    }
}
