package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.encoding.InternalResponseTooLargeException
import fi.aalto.cs.hanami.encoding.MAX_INTERNAL_JSON_RESPONSE_BYTES
import fi.aalto.cs.hanami.encoding.internalJsonResponseBytes
import fi.aalto.cs.hanami.submissions.CanonicalGradingSubmission
import fi.aalto.cs.hanami.submissions.SubmissionContentService
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal suspend fun buildGradingQueueQuery(
    context: GradingQueueContext,
    submissionContent: SubmissionContentService,
    query: GradingQueueQuery,
): GradingQueueReadOutcome {
    val request = context.request
    val exerciseId = context.exerciseId
    val remote = requireNotNull(submissionContent.gradingSubmissions(request, exerciseId))
    val students = context.courses.students(request)
    val studentsById = students.associateBy(StudentView::id)
    val seeds =
        if (remote.submissions.isEmpty()) {
            students
                .sortedBy(StudentView::id)
                .map { student -> GradingQueueSeed(student.id, listOf(student.id), submission = null) }
        } else {
            remote.queueIndex.all().map(CanonicalGradingSubmission::queueSeed)
        }
    if (seeds.size > MAX_GRADING_QUERY_ENTRIES) {
        return GradingQueueReadOutcome.TooLarge(seeds.size, MAX_GRADING_QUERY_ENTRIES)
    }
    val primaryIds = seeds.mapTo(linkedSetOf(), GradingQueueSeed::studentId)
    val stored =
        coroutineScope {
            val storedAssessments =
                async(context.databaseDispatcher) {
                    context.assessments.getManyBatched(request.entry.id, exerciseId, primaryIds)
                }
            val storedAssignments =
                async(context.databaseDispatcher) {
                    context.assignments.getManyBatched(request.entry.id, exerciseId, primaryIds)
                }
            storedAssessments.await() to storedAssignments.await()
        }
    val allEntries =
        queueEntriesFromSources(
            context,
            seeds,
            GradingQueueSources(studentsById, stored.first, stored.second),
        )
    val scopedEntries =
        if (query.scope == GradingQueueScope.WORKSPACE && request.role < Role.TEACHER) {
            allEntries.filter { entry ->
                entry.studentId == query.anchorStudentId ||
                    entry.assigneeUserId == request.identity.userId ||
                    (
                        entry.assigneeUserId == null &&
                            (entry.graderUserId == null || entry.graderUserId == request.identity.userId)
                    )
            }
        } else {
            allEntries
        }
    val summary = scopedEntries.summary()
    val normalizedSearch = query.search.trim().lowercase()
    val filtered =
        scopedEntries
            .asSequence()
            .filter { entry ->
                normalizedSearch.isEmpty() ||
                    entry.searchValues().any { value -> normalizedSearch in value.lowercase() }
            }.filter { entry ->
                when (query.assignee) {
                    GradingQueueAssigneeFilter.ALL -> true
                    GradingQueueAssigneeFilter.UNASSIGNED -> entry.effectiveGraderUserId() == null
                    GradingQueueAssigneeFilter.USER -> entry.effectiveGraderUserId() == query.assigneeUserId
                }
            }.filter { entry ->
                when (query.status) {
                    GradingQueueStatusFilter.ALL -> true
                    GradingQueueStatusFilter.NOT_STARTED -> entry.assessmentStatus == null
                    GradingQueueStatusFilter.DRAFT -> entry.assessmentStatus == AssessmentStatus.DRAFT
                    GradingQueueStatusFilter.READY -> entry.assessmentStatus == AssessmentStatus.READY
                    GradingQueueStatusFilter.SENT -> entry.assessmentStatus == AssessmentStatus.SENT
                }
            }.sortedWith(queueComparator(query, request))
            .toList()
    val binding =
        GradingPageBinding(
            scope = "grading-queue-query",
            courseId = request.entry.id,
            exerciseId = exerciseId,
            filter = query.fingerprint(request),
            limit = query.limit,
        )
    val decodedStart = GradingCursorCodec.decode(query.cursor, binding)?.primary?.minus(1)
    val anchorIndex =
        query.anchorStudentId?.let { studentId ->
            filtered.indexOfFirst { it.studentId == studentId }.takeIf { it >= 0 }
                ?: return GradingQueueReadOutcome.MissingAnchor
        }
    val start =
        when {
            decodedStart != null -> decodedStart
            anchorIndex != null -> (anchorIndex / query.limit) * query.limit.toLong()
            else -> 0L
        }
    validateInput(start in 0..filtered.size.toLong()) { "invalid grading queue cursor" }
    val fromIndex = start.toInt()
    val requestedToIndex = minOf(fromIndex + query.limit, filtered.size)
    val requestedPage = filtered.subList(fromIndex, requestedToIndex)

    fun cursorAt(index: Int): String =
        GradingCursorCodec.encode(
            GradingPageCursor(index.toLong() + 1),
            binding,
        )

    val graderUserIds =
        scopedEntries
            .mapNotNull(GradingQueueEntry::graderUserId)
            .distinct()
            .sorted()
    val previousCursor =
        fromIndex
            .takeIf { it > 0 }
            ?.let { cursorAt(maxOf(0, it - query.limit)) }
    val queue =
        largestGradingQueuePageThatFits(requestedPage) { page ->
            val toIndex = fromIndex + page.size
            GradingQueue(
                exerciseId = exerciseId,
                exerciseName = remote.exercise.name,
                exerciseMaxPoints = remote.exercise.maxPoints,
                entries = page,
                summary = summary,
                filteredTotal = filtered.size,
                graderUserIds = graderUserIds,
                previousCursor = previousCursor,
                nextCursor = toIndex.takeIf { it < filtered.size }?.let(::cursorAt),
            )
        }
    return GradingQueueReadOutcome.Page(queue)
}

internal fun largestGradingQueuePageThatFits(
    requestedEntries: List<GradingQueueEntry>,
    response: (List<GradingQueueEntry>) -> GradingQueue,
): GradingQueue {
    var lower = if (requestedEntries.isEmpty()) 0 else 1
    var upper = requestedEntries.size
    var best: GradingQueue? = null
    while (lower <= upper) {
        val count = (lower + upper) / 2
        val candidate = response(requestedEntries.subList(0, count))
        if (candidate.encodedUtf8Bytes() <= MAX_INTERNAL_JSON_RESPONSE_BYTES) {
            best = candidate
            lower = count + 1
        } else {
            upper = count - 1
        }
    }
    return best ?: throw InternalResponseTooLargeException()
}

private fun GradingQueue.encodedUtf8Bytes(): Int = internalJsonResponseBytes(GradingQueue.serializer(), this)

private fun GradingQueueEntry.effectiveGraderUserId(): Long? = assigneeUserId ?: graderUserId

private fun GradingQueueEntry.displayName(): String =
    if (members.size > 1) {
        members.joinToString(" · ") { member -> member.fullName ?: member.id.toString() }
    } else {
        members.firstOrNull { it.id == studentId }?.fullName ?: studentId.toString()
    }

private fun GradingQueueEntry.searchValues(): Sequence<String> =
    sequence {
        yield(displayName())
        members.forEach { member -> yield(member.id.toString()) }
        submissionTags.forEach { yield(it) }
    }

private fun List<GradingQueueEntry>.summary(): GradingQueueSummary =
    GradingQueueSummary(
        total = size,
        unassigned = count { it.effectiveGraderUserId() == null },
        draft = count { it.assessmentStatus == AssessmentStatus.DRAFT },
        ready = count { it.assessmentStatus == AssessmentStatus.READY },
        sent = count { it.assessmentStatus == AssessmentStatus.SENT },
    )

private fun queueComparator(
    query: GradingQueueQuery,
    request: AuthorizedCourseRequest,
): Comparator<GradingQueueEntry> {
    val graderNames =
        request.entry.graders.associate { grader ->
            grader.userId to (grader.fullName ?: grader.username.ifBlank { "#${grader.userId}" }).lowercase()
        }

    fun direction(value: Int): Int = if (query.direction == GradingQueueSortDirection.ASC) value else -value

    fun <T : Comparable<T>> compareOptional(
        left: T?,
        right: T?,
    ): Int =
        when {
            left == null && right == null -> 0
            left == null -> 1
            right == null -> -1
            else -> direction(left.compareTo(right))
        }

    fun statusRank(status: AssessmentStatus?): Int? =
        when (status) {
            null -> null
            AssessmentStatus.DRAFT -> 1
            AssessmentStatus.READY -> 2
            AssessmentStatus.SENT -> 3
        }

    return Comparator { left, right ->
        val primary =
            when (query.sort) {
                GradingQueueSort.STUDENTS -> {
                    direction(left.displayName().lowercase().compareTo(right.displayName().lowercase()))
                }

                GradingQueueSort.SUBMISSION -> {
                    compareOptional(
                        left.submissionTime,
                        right.submissionTime,
                    )
                }

                GradingQueueSort.POINTS -> {
                    compareOptional(
                        left.assessmentPoints,
                        right.assessmentPoints,
                    )
                }

                GradingQueueSort.ASSIGNEE -> {
                    val leftId = left.effectiveGraderUserId()
                    val rightId = right.effectiveGraderUserId()
                    compareOptional(
                        leftId?.let { graderNames[it] ?: "#$it" },
                        rightId?.let { graderNames[it] ?: "#$it" },
                    )
                }

                GradingQueueSort.STATUS -> {
                    compareOptional(
                        statusRank(left.assessmentStatus),
                        statusRank(right.assessmentStatus),
                    )
                }

                GradingQueueSort.STUDENT_ID -> {
                    direction(left.studentId.compareTo(right.studentId))
                }
            }
        primary
            .takeIf { it != 0 }
            ?: left
                .displayName()
                .lowercase()
                .compareTo(right.displayName().lowercase())
                .takeIf { it != 0 }
            ?: left.studentId.compareTo(right.studentId)
    }
}

private fun GradingQueueQuery.fingerprint(request: AuthorizedCourseRequest): String =
    gradingQueryFingerprint(
        search.trim(),
        assignee.name,
        assigneeUserId?.toString().orEmpty(),
        status.name,
        sort.name,
        direction.name,
        anchorStudentId?.toString().orEmpty(),
        scope.name,
        request.identity.userId.toString(),
        request.role.name,
    )
