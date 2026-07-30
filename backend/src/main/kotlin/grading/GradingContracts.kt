package fi.aalto.cs.hanami.grading

import kotlinx.serialization.Serializable

@Serializable
data class AssignmentOverviewEntry(
    val exerciseId: Long,
    val exerciseTitle: String,
    val studentId: Long,
    val fullName: String?,
    val languageTags: List<String>,
    val assigneeUserId: Long,
    val assessmentStatus: AssessmentStatus?,
)

enum class AssignmentOverviewStatusFilter {
    ALL,
    NOT_STARTED,
    DRAFT,
    READY,
    SENT,
}

data class AssignmentOverviewQuery(
    val includeAllAssignees: Boolean,
    val limit: Int,
    val cursor: String?,
    val search: String,
    val status: AssignmentOverviewStatusFilter,
)

@Serializable
data class AssignmentOverviewPage(
    val items: List<AssignmentOverviewEntry>,
    val total: Int,
    val previousCursor: String?,
    val nextCursor: String?,
)

@Serializable
data class GradingExerciseSummary(
    val exerciseId: Long,
    val assigned: Int,
    val notStarted: Int,
    val draft: Int,
    val ready: Int,
    val sent: Int,
    val graders: Int,
)

@Serializable
data class GraderExerciseWorkload(
    val userId: Long,
    val exerciseId: Long,
    val count: Int,
    val notStarted: Int,
    val draft: Int,
    val ready: Int,
    val sent: Int,
)

@Serializable
data class GradingOverviewSummary(
    val assigned: Int,
    val notStarted: Int,
    val draft: Int,
    val ready: Int,
    val sent: Int,
)

@Serializable
data class GradingOverviewSnapshot(
    val summary: GradingOverviewSummary,
    val exercises: List<GradingExerciseSummary>,
    val workloads: List<GraderExerciseWorkload>,
)

@Serializable
data class AssignmentPutEntry(
    val studentId: Long,
    val assigneeUserId: Long? = null,
)

@Serializable
data class AutoAssignBody(
    val replaceExisting: Boolean = false,
)
