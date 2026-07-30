package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.submissions.CanonicalGradingSubmission
import fi.aalto.cs.hanami.submissions.GradingSubmissionSnapshot
import fi.aalto.cs.hanami.submissions.GradingSubmissionSummary
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal data class GradingQueueSeed(
    val studentId: Long,
    val memberIds: List<Long>,
    val submission: GradingSubmissionSummary?,
)

internal data class GradingQueueContext(
    val request: AuthorizedCourseRequest,
    val exerciseId: Long,
    val assessments: AssessmentStore,
    val assignments: GradingAssignmentStore,
    val courses: CourseService,
    val databaseDispatcher: CoroutineDispatcher,
)

internal data class GradingQueueSources(
    val students: Map<Long, StudentView>,
    val assessments: Map<Long, GradingQueueAssessment>,
    val assignments: Map<Long, GradingAssignment>,
)

internal data class GradingQueueAssessment(
    val status: AssessmentStatus,
    val points: Int?,
    val graderUserId: Long,
)

internal fun AssessmentRow.toGradingQueueAssessment(): GradingQueueAssessment =
    GradingQueueAssessment(
        status = status,
        points = scoreRubric(requireNotNull(assessment.rubricSnapshot), assessment).total,
        graderUserId = graderUserId,
    )

internal suspend fun buildGradingQueuePageFromSnapshot(
    context: GradingQueueContext,
    remote: GradingSubmissionSnapshot,
    limit: Int,
    cursor: String?,
): GradingQueueSlice {
    validateGradingPageLimit(limit)
    val binding =
        GradingPageBinding(
            scope = "grading-queue",
            courseId = context.request.entry.id,
            exerciseId = context.exerciseId,
            limit = limit,
        )
    val after = GradingCursorCodec.decode(cursor, binding)
    val seeds =
        if (remote.submissions.isEmpty()) {
            context.courses
                .studentsPage(context.request, after?.primary, limit + 1)
                .map { student -> GradingQueueSeed(student.id, listOf(student.id), submission = null) }
        } else {
            remote.queueIndex.page(after?.primary, limit + 1).map(CanonicalGradingSubmission::queueSeed)
        }
    val pageSeeds = seeds.take(limit)
    val page =
        enrichQueueSeeds(
            context,
            pageSeeds,
        )
    return GradingQueueSlice(
        entries = page,
        nextCursor =
            page
                .lastOrNull()
                ?.takeIf { seeds.size > limit }
                ?.let { GradingCursorCodec.encode(GradingPageCursor(it.studentId), binding) },
    )
}

internal suspend fun buildGradingQueueEntry(
    context: GradingQueueContext,
    submissionContent: SubmissionContentService,
    studentId: Long,
): GradingQueueEntry? {
    val remote = requireNotNull(submissionContent.gradingSubmissions(context.request, context.exerciseId))
    val seed =
        if (remote.submissions.isEmpty()) {
            context.courses
                .student(context.request, studentId)
                ?.let { GradingQueueSeed(it.id, listOf(it.id), submission = null) }
        } else {
            remote.queueIndex[studentId]?.queueSeed()
        } ?: return null
    return enrichQueueSeeds(
        context,
        listOf(seed),
    ).single()
}

internal fun CanonicalGradingSubmission.queueSeed() = GradingQueueSeed(studentId, memberIds, submission)

internal suspend fun enrichQueueSeeds(
    context: GradingQueueContext,
    seeds: List<GradingQueueSeed>,
): List<GradingQueueEntry> {
    if (seeds.isEmpty()) return emptyList()
    val primaryIds = seeds.mapTo(linkedSetOf(), GradingQueueSeed::studentId)
    val memberIds = seeds.flatMapTo(linkedSetOf(), GradingQueueSeed::memberIds)
    val sources =
        coroutineScope {
            val students =
                async {
                    memberIds
                        .chunked(MAX_GRADING_PAGE_SIZE)
                        .flatMap { context.courses.resolveStudentDisplay(context.request, it.toSet()).values }
                        .associateBy(StudentView::id)
                }
            val storedAssessments =
                async(context.databaseDispatcher) {
                    context.assessments
                        .getMany(context.request.entry.id, context.exerciseId, primaryIds)
                        .mapValues { (_, row) -> row.toGradingQueueAssessment() }
                }
            val storedAssignments =
                async(context.databaseDispatcher) {
                    context.assignments.getMany(context.request.entry.id, context.exerciseId, primaryIds)
                }
            GradingQueueSources(students.await(), storedAssessments.await(), storedAssignments.await())
        }
    return queueEntriesFromSources(
        context,
        seeds,
        sources,
    )
}

internal fun queueEntriesFromSources(
    context: GradingQueueContext,
    seeds: List<GradingQueueSeed>,
    sources: GradingQueueSources,
): List<GradingQueueEntry> {
    val entry = context.request.entry
    val claimedTagUniverse =
        entry.graders
            .flatMapTo(linkedSetOf()) { it.gradingTags }
    val gradingTagSlugs = entry.visibleTagSlugs.filter(claimedTagUniverse::contains)

    fun member(id: Long): GradingQueueEntry.Member {
        val student = sources.students[id]
        return GradingQueueEntry.Member(
            id = id,
            fullName = student?.fullName ?: student?.username,
        )
    }

    val gradingMode =
        if (context.exerciseId in entry.manualGradingExercises) GradingMode.MANUAL else GradingMode.AUTOMATIC
    return seeds.map { seed ->
        val assessment = sources.assessments[seed.studentId]
        val submission = seed.submission
        val participantTags =
            seed.memberIds
                .flatMapTo(linkedSetOf()) { memberId -> sources.students[memberId]?.tagSlugs.orEmpty() }
        GradingQueueEntry(
            studentId = seed.studentId,
            submissionId = submission?.id,
            submissionTime = submission?.submittedAt,
            autoGrade = submission?.grade?.takeIf { gradingMode == GradingMode.AUTOMATIC },
            submissionTags = submission?.tags.orEmpty(),
            languageTags = entry.languages.filter(participantTags::contains),
            claimedTagSlugs = gradingTagSlugs.filter(participantTags::contains),
            assessmentStatus = assessment?.status,
            assessmentPoints = assessment?.points,
            graderUserId = assessment?.graderUserId,
            members = seed.memberIds.map(::member),
            assigneeUserId = sources.assignments[seed.studentId]?.assigneeUserId,
            gradingMode = gradingMode,
        )
    }
}
