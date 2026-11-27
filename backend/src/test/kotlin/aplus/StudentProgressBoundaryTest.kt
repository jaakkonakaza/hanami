package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.PointsDto
import fi.aalto.cs.aplus.client.dto.PointsExerciseDto
import fi.aalto.cs.aplus.client.dto.PointsModuleDto
import fi.aalto.cs.aplus.client.dto.SubmissionBriefDto
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.courses.DataFreshness
import fi.aalto.cs.hanami.courses.ProgressWeek
import fi.aalto.cs.hanami.courses.StudentBestSnapshot
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StudentProgressBoundaryTest {
    @Test
    fun `progress projection accepts module and exercise boundaries`() {
        val modules =
            List(CourseStructureLimits.MAX_WEEKS) { moduleIndex ->
                module(
                    id = moduleIndex + 1L,
                    exercises =
                        List(CourseStructureLimits.MAX_EXERCISES / CourseStructureLimits.MAX_WEEKS) { exerciseIndex ->
                            exercise(moduleIndex * 4L + exerciseIndex + 1)
                        },
                )
            }

        val projected = projectCoursePoints(progressBody(modules))

        assertEquals(CourseStructureLimits.MAX_WEEKS, projected.pointsPerWeek.size)
        assertEquals(CourseStructureLimits.MAX_EXERCISES, projected.pointsPerAssignment.size)
    }

    @Test
    fun `progress projection rejects excess and duplicate identities`() {
        assertProgressError(CourseProgressValidationError.TOO_MANY_MODULES) {
            projectCoursePoints(
                progressBody(
                    List(CourseStructureLimits.MAX_WEEKS + 1) { module(it + 1L) },
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.TOO_MANY_EXERCISES) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises = List(CourseStructureLimits.MAX_EXERCISES + 1) { exercise(it + 1L) },
                        ),
                    ),
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.DUPLICATE_MODULE_ID) {
            projectCoursePoints(progressBody(listOf(module(1), module(1))))
        }
        assertProgressError(CourseProgressValidationError.DUPLICATE_EXERCISE_ID) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(1, exercises = listOf(exercise(10))),
                        module(2, exercises = listOf(exercise(10))),
                    ),
                ),
            )
        }
    }

    @Test
    fun `progress projection bounds submissions timestamps grades and points`() {
        val boundarySubmissions =
            List(CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE) { index ->
                submission(
                    index + 1L,
                    time =
                        if (index == 0) {
                            "x".repeat(CourseStructureLimits.MAX_SUBMISSION_TIMESTAMP_CHARS)
                        } else {
                            "2027-01-01T00:00:00Z"
                        },
                )
            }
        val projected =
            projectCoursePoints(
                progressBody(
                    listOf(module(1, exercises = listOf(exercise(1, submissions = boundarySubmissions)))),
                ),
            )

        assertEquals(
            CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE,
            projected.pointsPerAssignment
                .getValue(1)
                .submissions.size,
        )
        val secondBoundary =
            List(CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE) { index ->
                submission(CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE + index + 1L)
            }
        projectCoursePoints(
            progressBody(
                listOf(
                    module(
                        1,
                        exercises =
                            listOf(
                                exercise(1, submissions = boundarySubmissions),
                                exercise(2, submissions = secondBoundary),
                            ),
                    ),
                ),
            ),
        )
        assertProgressError(CourseProgressValidationError.TOO_MANY_SUBMISSIONS) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises =
                                listOf(
                                    exercise(1, submissions = boundarySubmissions),
                                    exercise(2, submissions = secondBoundary),
                                    exercise(3, submissions = listOf(submission(CourseStructureLimits.MAX_SUBMISSIONS + 1L))),
                                ),
                        ),
                    ),
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.TOO_MANY_SUBMISSIONS) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises =
                                listOf(
                                    exercise(
                                        1,
                                        submissions =
                                            boundarySubmissions +
                                                submission(CourseStructureLimits.MAX_SUBMISSIONS_PER_EXERCISE + 1L),
                                    ),
                                ),
                        ),
                    ),
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.INVALID_SUBMISSION) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises =
                                listOf(
                                    exercise(
                                        1,
                                        submissions =
                                            listOf(
                                                submission(
                                                    1,
                                                    time = "x".repeat(CourseStructureLimits.MAX_SUBMISSION_TIMESTAMP_CHARS + 1),
                                                ),
                                            ),
                                    ),
                                ),
                        ),
                    ),
                ),
            )
        }
        val exactBestReference =
            "x".repeat(CourseStructureLimits.MAX_UPSTREAM_REFERENCE_CHARS - 2) + "/1"
        projectCoursePoints(
            progressBody(
                listOf(
                    module(
                        1,
                        exercises =
                            listOf(
                                exercise(
                                    1,
                                    submissions = listOf(submission(1)),
                                    bestSubmission = exactBestReference,
                                ),
                            ),
                    ),
                ),
            ),
        )
        assertProgressError(CourseProgressValidationError.INVALID_SUBMISSION) {
            projectCoursePoints(
                progressBody(
                    listOf(module(1, exercises = listOf(exercise(1, bestSubmission = "x$exactBestReference")))),
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.INVALID_SUBMISSION) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises =
                                listOf(
                                    exercise(
                                        1,
                                        submissions = listOf(submission(1)),
                                        bestSubmission = "https://aplus.test/api/v2/submissions/2/",
                                    ),
                                ),
                        ),
                    ),
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.DUPLICATE_SUBMISSION_ID) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises =
                                listOf(
                                    exercise(1, submissions = listOf(submission(10))),
                                    exercise(2, submissions = listOf(submission(10))),
                                ),
                        ),
                    ),
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.INVALID_EXERCISE) {
            projectCoursePoints(progressBody(listOf(module(1, exercises = listOf(exercise(1, points = -1))))))
        }
        assertProgressError(CourseProgressValidationError.INVALID_SUBMISSION) {
            projectCoursePoints(
                progressBody(
                    listOf(
                        module(
                            1,
                            exercises = listOf(exercise(1, submissions = listOf(submission(1, grade = -1)))),
                        ),
                    ),
                ),
            )
        }
    }

    @Test
    fun `points summary bounds difficulty projection`() {
        val boundary =
            (1..CourseStructureLimits.MAX_DIFFICULTIES).associate { "difficulty-$it" to it }
        val summary =
            projectStudentPointsSummary(
                summaryBody(
                    pointsByDifficulty = boundary + ("" to 1),
                    maxPointsByDifficulty = boundary + ("" to 2),
                ),
            )

        assertEquals(CourseStructureLimits.MAX_DIFFICULTIES, summary.difficulties.size)
        assertProgressError(CourseProgressValidationError.TOO_MANY_DIFFICULTIES) {
            projectStudentPointsSummary(
                summaryBody(
                    pointsByDifficulty = boundary + ("overflow" to 0),
                    maxPointsByDifficulty = boundary,
                ),
            )
        }
        assertProgressError(CourseProgressValidationError.INVALID_DIFFICULTY) {
            projectStudentPointsSummary(
                summaryBody(
                    pointsByDifficulty = mapOf("\u0000" to 0),
                ),
            )
        }
    }

    @Test
    fun `points earned against a maximum of zero are rejected at every level`() {
        val zeroMaximumModule = module(1).copy(maxPoints = 0)

        projectCoursePoints(progressBody(listOf(zeroMaximumModule)))
        assertProgressError(CourseProgressValidationError.INVALID_MODULE) {
            projectCoursePoints(progressBody(listOf(zeroMaximumModule.copy(points = 1))))
        }
        assertProgressError(CourseProgressValidationError.INVALID_EXERCISE) {
            projectCoursePoints(
                progressBody(
                    listOf(module(1, exercises = listOf(exercise(1, points = 1).copy(maxPoints = 0)))),
                ),
            )
        }
        projectStudentPointsSummary(pointsBody())
        assertProgressError(CourseProgressValidationError.INVALID_POINTS_SUMMARY) {
            projectStudentPointsSummary(pointsBody().copy(points = 1))
        }
    }

    @Test
    fun `serialized student snapshot accepts the byte ceiling and rejects one more byte`() {
        val empty = snapshotWithWeekName("")
        val fixedBytes = Json.encodeToString(empty).encodeToByteArray().size
        val exact = snapshotWithWeekName("x".repeat(CourseStructureLimits.MAX_SERIALIZED_SNAPSHOT_BYTES - fixedBytes))

        requireStudentBestSnapshotFits(exact)
        val error =
            assertFailsWith<CourseProgressValidationException> {
                requireStudentBestSnapshotFits(
                    exact.copy(weeks = exact.weeks.map { it.copy(name = it.name + "x") }),
                )
            }

        assertEquals(CourseProgressValidationError.SNAPSHOT_TOO_LARGE, error.validationError)
    }

    private fun progressBody(modules: List<PointsModuleDto>) = pointsBody().copy(modules = modules)

    private fun summaryBody(
        pointsByDifficulty: Map<String, Int> = emptyMap(),
        maxPointsByDifficulty: Map<String, Int> = emptyMap(),
    ) = pointsBody().copy(
        pointsByDifficulty = pointsByDifficulty,
        maxPointsByDifficulty = maxPointsByDifficulty,
    )

    private fun pointsBody() = PointsDto(id = 1, username = "student", isExternal = false)

    private fun module(
        id: Long,
        exercises: List<PointsExerciseDto> = emptyList(),
    ) = PointsModuleDto(
        id = id,
        name = "Week $id",
        maxPoints = 10,
        points = 0,
        exercises = exercises,
    )

    private fun exercise(
        id: Long,
        points: Int = 0,
        submissions: List<SubmissionBriefDto> = emptyList(),
        bestSubmission: String? = submissions.lastOrNull()?.let { "https://aplus.test/api/v2/submissions/${it.id}/" },
    ) = PointsExerciseDto(
        id = id,
        name = "Exercise $id",
        bestSubmission = bestSubmission,
        submissionsWithPoints = submissions,
        maxPoints = 10,
        points = points,
    )

    private fun submission(
        id: Long,
        time: String = "2027-01-01T00:00:00Z",
        grade: Int = 0,
    ) = SubmissionBriefDto(
        id = id,
        submissionTime = time,
        grade = grade,
    )

    private fun snapshotWithWeekName(name: String) =
        StudentBestSnapshot(
            courseId = 1,
            lang = "en",
            studentId = "1",
            weeks =
                listOf(
                    ProgressWeek(
                        id = 1,
                        name = name,
                        points = 0,
                        maxPoints = 0,
                        modules = emptyList(),
                    ),
                ),
            fetchedAtMillis = 0,
            freshness = DataFreshness.FRESH,
            refreshing = false,
        )

    private fun assertProgressError(
        expected: CourseProgressValidationError,
        block: () -> Unit,
    ) {
        val error = assertFailsWith<CourseProgressValidationException>(block = block)
        assertEquals(expected, error.validationError)
    }
}
