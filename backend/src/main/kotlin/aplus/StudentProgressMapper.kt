package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.PointsDto
import fi.aalto.cs.aplus.client.dto.PointsExerciseDto
import fi.aalto.cs.hanami.courses.AssignmentPoints
import fi.aalto.cs.hanami.courses.AssignmentProgress
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.courses.CoursePoints
import fi.aalto.cs.hanami.courses.CourseStructure
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.courses.DataFreshness
import fi.aalto.cs.hanami.courses.DifficultyPoints
import fi.aalto.cs.hanami.courses.ModuleFileLatest
import fi.aalto.cs.hanami.courses.ProgressModule
import fi.aalto.cs.hanami.courses.ProgressWeek
import fi.aalto.cs.hanami.courses.StudentBestSnapshot
import fi.aalto.cs.hanami.courses.StudentPointsSummary
import fi.aalto.cs.hanami.courses.SubmissionPoints
import fi.aalto.cs.hanami.courses.SubmissionProgress
import fi.aalto.cs.hanami.courses.WeekPoints
import fi.aalto.cs.hanami.grading.MAX_GRADING_POINTS
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import kotlinx.serialization.json.Json

internal enum class CourseProgressValidationError(
    val code: String,
) {
    TOO_MANY_MODULES("TOO_MANY_MODULES"),
    INVALID_MODULE("INVALID_MODULE"),
    DUPLICATE_MODULE_ID("DUPLICATE_MODULE_ID"),
    TOO_MANY_EXERCISES("TOO_MANY_EXERCISES"),
    INVALID_EXERCISE("INVALID_EXERCISE"),
    DUPLICATE_EXERCISE_ID("DUPLICATE_EXERCISE_ID"),
    TOO_MANY_SUBMISSIONS("TOO_MANY_SUBMISSIONS"),
    INVALID_SUBMISSION("INVALID_SUBMISSION"),
    DUPLICATE_SUBMISSION_ID("DUPLICATE_SUBMISSION_ID"),
    INVALID_POINTS_SUMMARY("INVALID_POINTS_SUMMARY"),
    TOO_MANY_DIFFICULTIES("TOO_MANY_DIFFICULTIES"),
    INVALID_DIFFICULTY("INVALID_DIFFICULTY"),
    SNAPSHOT_TOO_LARGE("SNAPSHOT_TOO_LARGE"),
}

internal class CourseProgressValidationException(
    val validationError: CourseProgressValidationError,
) : AplusException("A+ course progress is invalid: ${validationError.code}")

internal suspend fun pointsData(
    aplus: AplusClient,
    token: String,
    courseId: Long,
    studentId: String,
): CoursePoints =
    projectCoursePoints(
        aplus.read(token) { it.points(courseId, studentId) },
    )

/**
 * Missing counts decode as zero and missing lists decode as empty.
 * Zero totals and empty modules are legal. Earned points require a positive maximum.
 */
internal fun projectCoursePoints(points: PointsDto): CoursePoints {
    requireValidCourseProgress(
        points.modules.size <= CourseStructureLimits.MAX_WEEKS,
        CourseProgressValidationError.TOO_MANY_MODULES,
    )
    val moduleIds = HashSet<Long>(points.modules.size)
    val exerciseIds = HashSet<Long>()
    val submissionIds = HashSet<Long>()
    val assignments = LinkedHashMap<Long, AssignmentPoints>()
    val weeks = LinkedHashMap<Long, WeekPoints>()
    var exerciseCount = 0
    var submissionCount = 0
    points.modules.forEach { module ->
        requireValidCourseProgress(
            module.id.isJavaScriptSafePositiveInteger() &&
                module.points.isValidAggregatePoints() &&
                module.maxPoints.isValidAggregatePoints() &&
                (module.maxPoints > 0 || module.points == 0),
            CourseProgressValidationError.INVALID_MODULE,
        )
        requireValidCourseProgress(
            moduleIds.add(module.id),
            CourseProgressValidationError.DUPLICATE_MODULE_ID,
        )
        weeks[module.id] = WeekPoints(module.points, module.maxPoints)
        module.exercises.forEach { exercise ->
            exerciseCount += 1
            requireValidCourseProgress(
                exerciseCount <= CourseStructureLimits.MAX_EXERCISES,
                CourseProgressValidationError.TOO_MANY_EXERCISES,
            )
            requireValidCourseProgress(
                exercise.id.isJavaScriptSafePositiveInteger() &&
                    exercise.points in 0..MAX_GRADING_POINTS &&
                    exercise.maxPoints in 0..MAX_GRADING_POINTS &&
                    (exercise.maxPoints > 0 || exercise.points == 0),
                CourseProgressValidationError.INVALID_EXERCISE,
            )
            requireValidCourseProgress(
                exerciseIds.add(exercise.id),
                CourseProgressValidationError.DUPLICATE_EXERCISE_ID,
            )
            requireValidCourseProgress(
                exercise.submissionsWithPoints.size <= CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE,
                CourseProgressValidationError.TOO_MANY_SUBMISSIONS,
            )
            submissionCount += exercise.submissionsWithPoints.size
            requireValidCourseProgress(
                submissionCount <= CourseStructureLimits.MAX_SUBMISSIONS,
                CourseProgressValidationError.TOO_MANY_SUBMISSIONS,
            )
            val submissions =
                exercise.submissionsWithPoints.map { submission ->
                    // A+ omits submission_time on some deployments. Blank values fail submission validation.
                    val submittedAt = submission.submissionTime.orEmpty()
                    requireValidCourseProgress(
                        submission.id.isJavaScriptSafePositiveInteger() &&
                            submittedAt.isValidProgressText(
                                CourseStructureLimits.MAX_SUBMISSION_TIMESTAMP_CHARS,
                            ) &&
                            submission.grade in 0..MAX_GRADING_POINTS,
                        CourseProgressValidationError.INVALID_SUBMISSION,
                    )
                    requireValidCourseProgress(
                        submissionIds.add(submission.id),
                        CourseProgressValidationError.DUPLICATE_SUBMISSION_ID,
                    )
                    SubmissionPoints(submission.id, submittedAt, submission.grade)
                }
            val bestSubmissionId = validatedBestSubmissionId(exercise)
            requireValidCourseProgress(
                bestSubmissionId == null || submissions.any { it.id == bestSubmissionId },
                CourseProgressValidationError.INVALID_SUBMISSION,
            )
            assignments[exercise.id] =
                AssignmentPoints(
                    points = exercise.points,
                    maxPoints = exercise.maxPoints,
                    bestSubmissionId = bestSubmissionId,
                    submissions = submissions,
                )
        }
    }
    return CoursePoints(
        pointsPerAssignment = assignments,
        pointsPerWeek = weeks,
    )
}

internal suspend fun fetchStudentPointsSummary(
    aplus: AplusClient,
    token: String,
    courseId: Long,
    studentId: String,
): StudentPointsSummary =
    projectStudentPointsSummary(
        aplus.read(token) { it.points(courseId, studentId) },
    )

internal fun projectStudentPointsSummary(points: PointsDto): StudentPointsSummary {
    // Zero totals are legal before grading. Earned points require a positive maximum.
    requireValidCourseProgress(
        points.points.isValidAggregatePoints() &&
            points.maxPoints.isValidAggregatePoints() &&
            (points.maxPoints > 0 || points.points == 0),
        CourseProgressValidationError.INVALID_POINTS_SUMMARY,
    )
    val difficulties =
        (points.maxPointsByDifficulty.keys + points.pointsByDifficulty.keys)
            .filterNot(String::isBlank)
            .sorted()
    requireValidCourseProgress(
        difficulties.size <= CourseStructureLimits.MAX_DIFFICULTIES,
        CourseProgressValidationError.TOO_MANY_DIFFICULTIES,
    )
    requireValidCourseProgress(
        difficulties.all {
            it.isValidProgressText(CourseStructureLimits.MAX_DIFFICULTY_NAME_CHARS) &&
                points.pointsByDifficulty[it]?.isValidAggregatePoints() != false &&
                points.maxPointsByDifficulty[it]?.isValidAggregatePoints() != false
        },
        CourseProgressValidationError.INVALID_DIFFICULTY,
    )
    return StudentPointsSummary(
        points = points.points,
        maxPoints = points.maxPoints,
        difficulties =
            difficulties.map {
                DifficultyPoints(it, points.pointsByDifficulty[it] ?: 0, points.maxPointsByDifficulty[it] ?: 0)
            },
    )
}

internal fun mapStudentBestSnapshot(
    entry: CourseEntry,
    lang: String,
    studentId: String,
    structure: CourseStructure,
    coursePoints: CoursePoints,
): StudentBestSnapshot {
    val weeks =
        structure.sourceWeeks.map { week ->
            val assignments =
                buildSnapshotAssignments(week.exercises, structure.fileFieldsByExercise, coursePoints.pointsPerAssignment)
            val modules =
                assignments
                    .groupBy { it.moduleName }
                    .map { (moduleName, moduleAssignments) ->
                        ProgressModule(
                            name = moduleName,
                            assignments =
                                moduleAssignments.map { assignment ->
                                    AssignmentProgress(
                                        id = assignment.id,
                                        name = assignment.name,
                                        fileFields = assignment.fileFields,
                                        points = assignment.pointsData.points,
                                        maxPoints = assignment.pointsData.maxPoints,
                                        bestSubmissionId = assignment.pointsData.bestSubmissionId,
                                        submissions =
                                            assignment.pointsData.submissions.map {
                                                SubmissionProgress(it.id, it.submittedAt, it.grade)
                                            },
                                    )
                                },
                            files =
                                resolveModuleFiles(moduleAssignments).map { resolved ->
                                    ModuleFileLatest(
                                        filename = resolved.filename,
                                        latestBestSubmissionExerciseId = resolved.assignment?.id,
                                        latestBestSubmissionId = resolved.assignment?.pointsData?.bestSubmissionId,
                                    )
                                },
                        )
                    }.sortedBy { it.name }
            val weekPoints = coursePoints.pointsPerWeek[week.id] ?: WeekPoints(0, 0)
            ProgressWeek(week.id, week.name, weekPoints.points, weekPoints.maxPoints, modules)
        }
    val snapshot =
        StudentBestSnapshot(
            entry.id,
            lang,
            studentId,
            weeks,
            System.currentTimeMillis(),
            DataFreshness.FRESH,
            false,
        )
    requireStudentBestSnapshotFits(snapshot)
    return snapshot
}

internal fun requireStudentBestSnapshotFits(snapshot: StudentBestSnapshot) {
    val bytes = Json.encodeToString(StudentBestSnapshot.serializer(), snapshot).encodeToByteArray().size
    requireValidCourseProgress(
        bytes <= CourseStructureLimits.MAX_SERIALIZED_SNAPSHOT_BYTES,
        CourseProgressValidationError.SNAPSHOT_TOO_LARGE,
    )
}

private fun validatedBestSubmissionId(exercise: PointsExerciseDto): Long? {
    val value = exercise.bestSubmission ?: return null
    requireValidCourseProgress(
        value.isValidProgressText(CourseStructureLimits.MAX_UPSTREAM_REFERENCE_CHARS),
        CourseProgressValidationError.INVALID_SUBMISSION,
    )
    val id = exercise.resolvedBestSubmissionId
    requireValidCourseProgress(
        id?.isJavaScriptSafePositiveInteger() == true,
        CourseProgressValidationError.INVALID_SUBMISSION,
    )
    return id
}

private fun Int.isValidAggregatePoints(): Boolean = this in 0..MAX_AGGREGATE_POINTS

private fun String.isValidProgressText(maxChars: Int): Boolean = isNotBlank() && length <= maxChars && none(Char::isISOControl)

private fun requireValidCourseProgress(
    condition: Boolean,
    error: CourseProgressValidationError,
) {
    if (!condition) throw CourseProgressValidationException(error)
}

private const val MAX_AGGREGATE_POINTS = CourseStructureLimits.MAX_EXERCISES * MAX_GRADING_POINTS
