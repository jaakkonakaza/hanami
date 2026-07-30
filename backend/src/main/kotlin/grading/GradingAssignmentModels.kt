package fi.aalto.cs.hanami.grading

import kotlinx.serialization.Serializable

@Serializable
data class GradingAssignment(
    val studentId: Long,
    val assigneeUserId: Long,
)

@Serializable
data class GradingAssignmentPage(
    val items: List<GradingAssignment>,
    val nextCursor: String?,
)

@Serializable
data class CourseAssignmentRow(
    val exerciseId: Long,
    val studentId: Long,
    val assigneeUserId: Long,
)

data class AssignableStudent(
    val studentId: Long,
    val tags: List<String>,
)

data class AssignableAssistant(
    val userId: Long,
    val languages: List<String>,
    val gradingTags: List<String> = emptyList(),
)
