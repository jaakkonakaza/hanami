package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

internal object AssessmentsTable : Table("assessments") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val exerciseId = long("exercise_id")
    val studentId = long("student_id")
    val content = text("content")
    val status = varchar("status", 10)
    val graderUserId = long("grader_user_id")
    val sentAtMillis = long("sent_at_millis").nullable()
    val sentByUserId = long("sent_by_user_id").nullable()
    val revision = varchar("revision", 36)
    val sending = bool("sending").default(false)
    val claimedAtMillis = long("claimed_at_millis").nullable()
    val claimOwner = varchar("claim_owner", 64).nullable()

    override val primaryKey = PrimaryKey(courseId, exerciseId, studentId)

    init {
        index(
            "assessments_grader_page_idx",
            false,
            courseId,
            graderUserId,
            exerciseId,
            studentId,
        )
    }
}

internal object AssessmentMembersTable : Table("assessment_members") {
    val courseId = long("course_id")
    val exerciseId = long("exercise_id")
    val studentId = long("student_id")
    val memberId = long("member_id")

    override val primaryKey = PrimaryKey(courseId, exerciseId, studentId, memberId)

    init {
        foreignKey(
            courseId,
            exerciseId,
            studentId,
            target = AssessmentsTable.primaryKey,
            onDelete = ReferenceOption.CASCADE,
        )
        index(false, courseId, memberId)
    }
}
