package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.grading.*
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.submissions.SubmissionSource
import kotlinx.coroutines.CoroutineDispatcher
import org.jetbrains.exposed.v1.jdbc.Database

internal fun AssessmentStore.put(
    courseId: Long,
    exerciseId: Long,
    studentId: Long,
    assessment: Assessment,
    status: AssessmentStatus,
    creatorUserId: Long,
    overwriteExisting: Boolean,
    expectedRevision: String?,
    expectedRubricRevision: Long = requireNotNull(assessment.rubricRevision),
    expectedCourseRevision: Long,
): AssessmentPutOutcome =
    put(
        AssessmentWriteRequest(
            courseId = courseId,
            exerciseId = exerciseId,
            studentId = studentId,
            assessment = assessment,
            status = status,
            creatorUserId = creatorUserId,
            overwriteExisting = overwriteExisting,
            expectedRevision = expectedRevision,
            expectedRubricRevision = expectedRubricRevision,
            expectedCourseRevision = expectedCourseRevision,
        ),
    )

internal fun AssessmentStore.claimForSend(
    courseId: Long,
    exerciseId: Long,
    studentId: Long,
    expectedRevision: String,
    owner: String,
    allowExpiredTakeover: Boolean,
    manualSubmissionId: Long?,
    expectedCourseRevision: Long,
): AssessmentSendClaimOutcome =
    claimForSend(
        AssessmentSendClaimRequest(
            courseId = courseId,
            exerciseId = exerciseId,
            studentId = studentId,
            expectedRevision = expectedRevision,
            owner = owner,
            allowExpiredTakeover = allowExpiredTakeover,
            manualSubmissionId = manualSubmissionId,
            expectedCourseRevision = expectedCourseRevision,
        ),
    )

internal fun testGradePublicationService(
    gradePublisher: GradePublisher,
    submissionSource: SubmissionSource,
    assessments: AssessmentStore,
    submissionContent: SubmissionContentService,
    manualGrading: ManualGradingService?,
    publicationRecorder: AssessmentPublicationRecorder,
    databaseDispatcher: CoroutineDispatcher,
    invalidateStudentProgress: (Long, Collection<Long>) -> Unit = { _, _ -> },
    awaitSendClaimHeartbeat: (suspend () -> Unit)? = null,
    onReconciliationRequired: () -> Unit = {},
): GradePublicationService {
    val defaultRuntime = GradePublicationRuntime(databaseDispatcher)
    return GradePublicationService(
        assessments = assessments,
        dependencies =
            GradePublicationDependencies(
                gradePublisher = gradePublisher,
                submissionSource = submissionSource,
                submissionContent = submissionContent,
                manualGrading = manualGrading,
                publicationRecorder = publicationRecorder,
            ),
        runtime =
            defaultRuntime.copy(
                invalidateStudentProgress = invalidateStudentProgress,
                awaitSendClaimHeartbeat =
                    awaitSendClaimHeartbeat ?: defaultRuntime.awaitSendClaimHeartbeat,
                onReconciliationRequired = onReconciliationRequired,
            ),
    )
}

open class GradingTestSupport {
    protected val rubric =
        Rubric(
            title = "Adventure",
            type = Rubric.Type.POINTS,
            aggregation = Rubric.Aggregation.SUM,
            categories =
                listOf(
                    Rubric.Category(
                        id = "Category0001",
                        title = mapOf("en" to "Basic requirements"),
                        maxPoints = 20,
                        phrases =
                            listOf(
                                Rubric.Phrase("Phrase000001", -2, mapOf("en" to "Missing quit command"), tone = "improve"),
                                Rubric.Phrase("Phrase000002", -5, mapOf("en" to "Game crashes on <bad> input"), tone = "improve"),
                                Rubric.Phrase("Phrase000003", null, mapOf("en" to "Delightful room descriptions"), tone = "good"),
                            ),
                    ),
                    Rubric.Category(
                        id = "Category0002",
                        title = mapOf("en" to "Code quality"),
                        maxPoints = 10,
                    ),
                ),
        )

    protected fun item(
        id: String,
        phraseId: String?,
        content: String = "x",
        tone: String = "note",
    ) = Assessment.GeneralItem(id = id, phraseId = phraseId, content = content, tone = tone)

    protected fun categoryPoints(
        category: Rubric.Category,
        assessment: Assessment,
        rubric: Rubric = this.rubric,
    ): Int =
        requireNotNull(categoryScore(rubric, category, assessment).points) {
            "category ${category.id} scored null points; assert on categoryScore directly to test incompleteness"
        }

    protected fun totalPoints(
        rubric: Rubric,
        assessment: Assessment,
    ): Int =
        requireNotNull(scoreRubric(rubric, assessment).total) {
            "rubric scored a null total; assert on scoreRubric directly to test incompleteness"
        }

    protected data class AnnotationFixture(
        val phraseId: String? = null,
        val content: String = "x",
        val startLine: Int = 4,
        val staffOnly: Boolean = false,
        val tone: String = "note",
    )

    protected fun annotation(
        id: String,
        categoryId: String?,
        fixture: AnnotationFixture = AnnotationFixture(),
    ) = FileAnnotation(
        id = if (HanamiIds.isValid(id)) id else id.padEnd(HanamiIds.LENGTH, '0').take(HanamiIds.LENGTH),
        region =
            AnnotationRegion(
                startLine = fixture.startLine,
                startColumn = 1,
                endLine = fixture.startLine,
                endColumn = 11,
            ),
        markdown = fixture.content,
        categoryId = categoryId,
        phraseId = fixture.phraseId,
        tone = fixture.tone,
        staffOnly = fixture.staffOnly,
    )
}

internal fun persistTestRubric(
    db: Database,
    rubric: Rubric =
        Rubric(
            title = "Test rubric",
            type = Rubric.Type.POINTS,
            aggregation = Rubric.Aggregation.SUM,
            categories = listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)),
        ),
    courseId: Long = 1,
    exerciseId: Long = 100,
): VersionedRubric {
    val courseRevision = CourseConfigurationRepository(db).get(courseId).revision
    val outcome =
        RubricStore(db).put(
            courseId,
            exerciseId,
            rubric,
            updatedByUserId = 10,
            expectedRevision = null,
            expectedCourseRevision = courseRevision,
        )
    val revision = (outcome as RubricWriteOutcome.Saved).revision
    return VersionedRubric(rubric, revision)
}

internal fun Assessment.versionedWith(versionedRubric: VersionedRubric): Assessment =
    copy(
        rubricRevision = versionedRubric.revision,
        rubricStructureHash = versionedRubric.rubric.structureFingerprint(),
        rubricSnapshot = versionedRubric.rubric,
    )

internal fun AssessmentPutOutcome.savedRevision(): String = (this as AssessmentPutOutcome.Saved).revision
