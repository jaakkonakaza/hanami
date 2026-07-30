package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.courses.AssignmentPoints
import fi.aalto.cs.hanami.courses.CourseExerciseSource
import fi.aalto.cs.hanami.courses.ExerciseFileField
import org.slf4j.LoggerFactory

private val snapshotLogger = LoggerFactory.getLogger("fi.aalto.cs.hanami.aplus.CourseSnapshotMapping")

internal data class SnapshotAssignment(
    val id: Long,
    val name: String,
    val moduleName: String,
    val fileFields: List<ExerciseFileField>,
    val pointsData: AssignmentPoints,
)

internal data class ResolvedModuleFile(
    val filename: String,
    val assignment: SnapshotAssignment?,
)

internal suspend fun <T> timedSnapshotOperation(
    label: String,
    block: suspend () -> T,
): T {
    val start = System.currentTimeMillis()
    val result = block()
    snapshotLogger.debug("{}: {} ms", label, System.currentTimeMillis() - start)
    return result
}

internal fun buildSnapshotAssignments(
    exercises: List<CourseExerciseSource>,
    fileFieldsByExercise: Map<Long, List<ExerciseFileField>>,
    pointsPerAssignment: Map<Long, AssignmentPoints>,
): List<SnapshotAssignment> =
    exercises.map { exercise ->
        SnapshotAssignment(
            id = exercise.id,
            name = exercise.name,
            moduleName = exercise.moduleName,
            fileFields = fileFieldsByExercise[exercise.id].orEmpty(),
            pointsData =
                pointsPerAssignment[exercise.id]
                    ?: AssignmentPoints(
                        points = 0,
                        maxPoints = exercise.maxPoints,
                        bestSubmissionId = null,
                        submissions = emptyList(),
                    ),
        )
    }

internal fun resolveModuleFiles(assignments: List<SnapshotAssignment>): List<ResolvedModuleFile> {
    val seen = LinkedHashSet<String>()
    return assignments
        .flatMap { it.fileFields }
        .filter { seen.add(it.filename) }
        .map { field ->
            val chosen =
                assignments.asReversed().firstOrNull { assignment ->
                    assignment.fileFields.any { it.filename == field.filename } &&
                        assignment.pointsData.bestSubmissionId != null
                }
            ResolvedModuleFile(field.filename, chosen)
        }
}
