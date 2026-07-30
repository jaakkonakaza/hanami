package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.manualgrading.ManualGradingService
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.submissions.SubmissionRecord
import fi.aalto.cs.hanami.validation.FileAnnotationLocationInvariant
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal class AssessmentEditingService(
    private val assessments: AssessmentStore,
    private val rubrics: RubricStore,
    private val submissions: SubmissionContentService,
    private val manualGrading: ManualGradingService?,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun access(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentAccessOutcome {
        val row = get(request.entry.id, exerciseId, studentId) ?: return AssessmentAccessOutcome.Missing
        return if (request.role < Role.TEACHER && row.graderUserId != request.identity.userId) {
            AssessmentAccessOutcome.AnotherGrader
        } else {
            AssessmentAccessOutcome.Found(row)
        }
    }

    suspend fun save(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        studentId: Long,
        command: SaveAssessmentCommand,
    ): AssessmentSaveOutcome {
        validateInput(command.status != AssessmentStatus.SENT) { "status sent is set by sending" }
        val existing = get(request.entry.id, exerciseId, studentId)
        conflict(request, exerciseId, existing)?.let { return it }
        val requestedAssessment = command.draft.toAssessment()
        val annotationFiles = requestedAssessment.validateAnnotationFileKeys(exerciseId)
        val assessment =
            requestedAssessment.submissionId?.let { submissionId ->
                val loaded = submissions.gradingDetail(request, exerciseId, submissionId)
                validateInput(loaded != null) {
                    "assessment submission belongs to another exercise"
                }
                val submission = requireNotNull(loaded)
                validateInput(studentId in submission.submitterIds) {
                    "assessment student is not a submission member"
                }
                submission.validateAnnotationFileOwnership(annotationFiles)
                requestedAssessment.copy(memberIds = submission.submitterIds)
            } ?: requestedAssessment.copy(memberIds = listOf(studentId))
        val versionedRubric =
            withContext(databaseDispatcher) {
                rubrics.get(request.entry.id, exerciseId)
            }
        validateInput(versionedRubric != null) { "assessment requires a rubric" }
        val currentRubric = requireNotNull(versionedRubric)
        validateInput(
            assessment.feedbackLanguage == null ||
                assessment.feedbackLanguage in request.entry.languages,
        ) {
            "assessment feedbackLanguage must be configured for the course"
        }
        val currentStructure = currentRubric.rubric.structureFingerprint()
        if (hasRubricConflict(request, command, existing, currentRubric.revision, currentStructure)) {
            return AssessmentSaveOutcome.StaleRubric
        }
        val validated =
            assessment
                .validatedFor(currentRubric.rubric, command.status == AssessmentStatus.READY)
                .copy(
                    rubricRevision = currentRubric.revision,
                    rubricStructureHash = currentStructure,
                    rubricSnapshot = currentRubric.rubric,
                )
        val stamped =
            validated
                .withStampedAuthors(existing?.assessment, request.identity.userId)
        val putOutcome =
            put(
                AssessmentWriteRequest(
                    courseId = request.entry.id,
                    exerciseId = exerciseId,
                    studentId = studentId,
                    assessment = stamped,
                    status = command.status,
                    creatorUserId = request.identity.userId,
                    overwriteExisting = request.role >= Role.TEACHER,
                    expectedRevision = command.expectedRevision,
                    expectedRubricRevision = currentRubric.revision,
                    expectedCourseRevision = request.entry.revision,
                ),
            )
        when (putOutcome) {
            is AssessmentPutOutcome.Saved -> {
                return AssessmentSaveOutcome.Saved(putOutcome.revision, currentRubric.revision)
            }

            AssessmentPutOutcome.StaleRubric -> {
                return AssessmentSaveOutcome.StaleRubric
            }

            AssessmentPutOutcome.StaleCourse -> {
                return AssessmentSaveOutcome.StaleCourse
            }

            AssessmentPutOutcome.Conflict -> {}
        }
        val current = get(request.entry.id, exerciseId, studentId)
        return when {
            current?.status == AssessmentStatus.SENT -> AssessmentSaveOutcome.AlreadySent
            current?.sending == true -> AssessmentSaveOutcome.Sending
            current?.revision != command.expectedRevision -> AssessmentSaveOutcome.Stale
            else -> AssessmentSaveOutcome.AnotherGrader
        }
    }

    private fun Assessment.validateAnnotationFileKeys(
        exerciseId: Long,
    ): List<FileAnnotationLocationInvariant.ParsedFileKey> {
        val selectedSubmissionId = submissionId
        return fileAnnotations.keys.map { fileKey ->
            FileAnnotationLocationInvariant.parseFileKey(fileKey).also { parsed ->
                validateInput(parsed.exerciseId == exerciseId) {
                    "assessment annotation file belongs to another exercise"
                }
                validateInput(selectedSubmissionId != null && parsed.submissionId == selectedSubmissionId) {
                    "assessment annotation file belongs to another submission"
                }
            }
        }
    }

    private fun SubmissionRecord.validateAnnotationFileOwnership(
        annotationFiles: List<FileAnnotationLocationInvariant.ParsedFileKey>,
    ) {
        val filenames = files.mapTo(HashSet()) { it.filename }
        val hasUnexpandedArchive = filenames.any { it.endsWith(".zip", ignoreCase = true) }
        for (annotationFile in annotationFiles) {
            validateInput(hasUnexpandedArchive || annotationFile.filename in filenames) {
                "assessment annotation file is not part of the selected submission"
            }
        }
    }

    suspend fun ready(
        courseId: Long,
        exerciseId: Long,
        afterStudentId: Long?,
    ): ReadyAssessmentPage =
        withContext(databaseDispatcher) {
            assessments.listReadyPage(courseId, exerciseId, afterStudentId)
        }

    suspend fun deleteInternal(
        courseId: Long,
        exerciseId: Long,
        studentId: Long?,
    ): Int = withContext(databaseDispatcher) { assessments.deleteInternal(courseId, exerciseId, studentId) }

    private suspend fun get(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ): AssessmentRow? = withContext(databaseDispatcher) { assessments.get(courseId, exerciseId, studentId) }

    private suspend fun put(request: AssessmentWriteRequest): AssessmentPutOutcome =
        withContext(databaseDispatcher) {
            assessments.put(request)
        }

    private suspend fun conflict(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
        existing: AssessmentRow?,
    ): AssessmentSaveOutcome? =
        when {
            existing?.status == AssessmentStatus.SENT -> AssessmentSaveOutcome.AlreadySent

            existing?.sending == true -> AssessmentSaveOutcome.Sending

            existing?.assessment?.submissionId?.let { submissionId ->
                manualGrading?.isPending(request.entry.id, exerciseId, submissionId)
            } == true -> AssessmentSaveOutcome.Sending

            existing != null && request.role < Role.TEACHER &&
                existing.graderUserId != request.identity.userId -> AssessmentSaveOutcome.AnotherGrader

            else -> null
        }

    private fun hasRubricConflict(
        request: AuthorizedCourseRequest,
        command: SaveAssessmentCommand,
        existing: AssessmentRow?,
        currentRevision: Long,
        currentStructure: String,
    ): Boolean {
        val requestedRevision = command.draft.rubricRevision
        // A save may only stamp content from the rubric the editor explicitly rendered. Structural
        // compatibility is sufficient for publication of the stored snapshot, but not for silently
        // adopting newer phrase text or tone during an edit.
        if (requestedRevision != currentRevision) return true
        if (existing == null) return false

        val stored = existing.assessment
        val storedRevision = stored.rubricRevision
        if (storedRevision == currentRevision) return false
        if (stored.rubricStructureHash == currentStructure) return false
        return request.role < Role.TEACHER ||
            !command.acknowledgeRubricRevision
    }
}
