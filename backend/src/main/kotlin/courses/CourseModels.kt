package fi.aalto.cs.hanami.courses

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
enum class DataFreshness {
    @SerialName("fresh")
    FRESH,

    @SerialName("stale")
    STALE,
}

data class CourseWeekSource(
    val name: String,
    val id: Long,
    val exercises: List<CourseExerciseSource>,
)

data class CourseExerciseSource(
    val id: Long,
    val name: String,
    val moduleName: String,
    val maxPoints: Int,
)

@Serializable
data class ExerciseFileField(
    val key: String,
    val filename: String,
)

@Serializable
data class CourseAssignment(
    val id: Long,
    val name: String,
    val maxPoints: Int,
    val fileFields: List<ExerciseFileField>,
)

@Serializable
data class CourseModule(
    val name: String,
    val assignments: List<CourseAssignment>,
)

@Serializable
data class CourseWeek(
    val id: Long,
    val name: String,
    val modules: List<CourseModule>,
)

@Serializable
data class CourseSnapshot(
    val courseId: Long,
    val lang: String,
    val courseConfigName: String,
    val weeks: List<CourseWeek>,
    val fetchedAtMillis: Long,
    val freshness: DataFreshness,
    val refreshing: Boolean,
    @Transient val cacheDisposition: String = "miss",
)

data class CourseStructure(
    val snapshot: CourseSnapshot,
    val sourceWeeks: List<CourseWeekSource>,
    val fileFieldsByExercise: Map<Long, List<ExerciseFileField>>,
)

class UnknownCourseExerciseException(
    val courseId: Long,
    val exerciseId: Long,
) : RuntimeException("course $courseId does not contain exercise $exerciseId")

data class AssignmentPoints(
    val points: Int,
    val maxPoints: Int,
    val bestSubmissionId: Long?,
    val submissions: List<SubmissionPoints>,
)

data class SubmissionPoints(
    val id: Long,
    val submittedAt: String,
    val grade: Int,
)

data class CoursePoints(
    val pointsPerAssignment: Map<Long, AssignmentPoints>,
    val pointsPerWeek: Map<Long, WeekPoints>,
)

data class WeekPoints(
    val points: Int,
    val maxPoints: Int,
)

@Serializable
data class SubmissionProgress(
    val id: Long,
    val submittedAt: String,
    val grade: Int,
)

@Serializable
data class AssignmentProgress(
    val id: Long,
    val name: String,
    val fileFields: List<ExerciseFileField>,
    val points: Int,
    val maxPoints: Int,
    val bestSubmissionId: Long?,
    val submissions: List<SubmissionProgress>,
)

@Serializable
data class ProgressModule(
    val name: String,
    val assignments: List<AssignmentProgress>,
    val files: List<ModuleFileLatest>,
)

@Serializable
data class ProgressWeek(
    val id: Long,
    val name: String,
    val points: Int,
    val maxPoints: Int,
    val modules: List<ProgressModule>,
)

@Serializable
data class StudentBestSnapshot(
    val courseId: Long,
    val lang: String,
    val studentId: String,
    val weeks: List<ProgressWeek>,
    val fetchedAtMillis: Long,
    val freshness: DataFreshness,
    val refreshing: Boolean,
    @Transient val cacheDisposition: String = "miss",
)

@Serializable
data class StudentView(
    val id: Long,
    val username: String?,
    val fullName: String?,
    val email: String?,
    val studentId: String?,
    /** A+ tag slugs. Language tags such as `en` and `fi` control automatic grader assignment. */
    val tagSlugs: List<String> = emptyList(),
    val participantPageUrl: String? = null,
)

@Serializable
data class ModuleFileLatest(
    val filename: String,
    val latestBestSubmissionExerciseId: Long?,
    val latestBestSubmissionId: Long?,
)

@Serializable
data class StudentPointsSummary(
    val points: Int,
    val maxPoints: Int,
    val difficulties: List<DifficultyPoints>,
)

@Serializable
data class DifficultyPoints(
    val difficulty: String,
    val points: Int,
    val maxPoints: Int,
)
