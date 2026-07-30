package fi.aalto.cs.hanami.grading

import kotlinx.serialization.Serializable

@Serializable
data class GradingQueueEntry(
    val studentId: Long,
    val submissionId: Long?,
    val submissionTime: String?,
    val autoGrade: Int?,
    val submissionTags: List<String>,
    val languageTags: List<String>,
    val claimedTagSlugs: List<String>,
    val assessmentStatus: AssessmentStatus?,
    val assessmentPoints: Int?,
    val graderUserId: Long? = null,
    val members: List<Member> = emptyList(),
    val assigneeUserId: Long? = null,
    val gradingMode: GradingMode = GradingMode.AUTOMATIC,
) {
    @Serializable
    data class Member(
        val id: Long,
        val fullName: String?,
    )
}

@Serializable
enum class GradingMode { AUTOMATIC, MANUAL }

@Serializable
data class GradingQueue(
    val exerciseId: Long,
    val exerciseName: String,
    val exerciseMaxPoints: Int,
    val entries: List<GradingQueueEntry>,
    val summary: GradingQueueSummary,
    val filteredTotal: Int,
    val graderUserIds: List<Long>,
    val previousCursor: String?,
    val nextCursor: String?,
)

@Serializable
data class GradingQueueSummary(
    val total: Int,
    val unassigned: Int,
    val draft: Int,
    val ready: Int,
    val sent: Int,
)

enum class GradingQueueAssigneeFilter {
    ALL,
    UNASSIGNED,
    USER,
}

enum class GradingQueueStatusFilter {
    ALL,
    NOT_STARTED,
    DRAFT,
    READY,
    SENT,
}

enum class GradingQueueSort {
    STUDENTS,
    SUBMISSION,
    POINTS,
    ASSIGNEE,
    STATUS,
    STUDENT_ID,
}

enum class GradingQueueSortDirection {
    ASC,
    DESC,
}

enum class GradingQueueScope {
    ALL,
    WORKSPACE,
}

data class GradingQueueQuery(
    val limit: Int,
    val cursor: String?,
    val search: String = "",
    val assignee: GradingQueueAssigneeFilter = GradingQueueAssigneeFilter.ALL,
    val assigneeUserId: Long? = null,
    val status: GradingQueueStatusFilter = GradingQueueStatusFilter.ALL,
    val sort: GradingQueueSort = GradingQueueSort.STUDENTS,
    val direction: GradingQueueSortDirection = GradingQueueSortDirection.ASC,
    val anchorStudentId: Long? = null,
    val scope: GradingQueueScope = GradingQueueScope.ALL,
)

internal data class GradingQueueSlice(
    val entries: List<GradingQueueEntry>,
    val nextCursor: String?,
)

sealed interface GradingQueueReadOutcome {
    data class Page(
        val value: GradingQueue,
    ) : GradingQueueReadOutcome

    data object MissingAnchor : GradingQueueReadOutcome

    data class TooLarge(
        val count: Int,
        val limit: Int,
    ) : GradingQueueReadOutcome
}
