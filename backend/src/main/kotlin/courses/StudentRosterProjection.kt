package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import kotlinx.serialization.json.Json
import java.net.URI

internal object StudentRosterLimits {
    private const val UTF8_BYTES_PER_UTF16_CODE_UNIT = 3
    private const val JSON_STRUCTURE_BYTES = 256
    private const val JSON_TAG_STRUCTURE_BYTES = 3

    const val MAX_STUDENTS = 100_000
    const val MAX_USERNAME_CHARS = 255
    const val MAX_FULL_NAME_CHARS = 512
    const val MAX_EMAIL_CHARS = 320
    const val MAX_STUDENT_ID_CHARS = 255
    const val MAX_TAGS_PER_STUDENT = CourseConfigurationValidator.MAX_TAGS
    const val MAX_PARTICIPANT_URL_CHARS = 2_048
    const val MAX_SERIALIZED_STUDENT_BYTES =
        JSON_STRUCTURE_BYTES +
            UTF8_BYTES_PER_UTF16_CODE_UNIT *
            (
                MAX_USERNAME_CHARS +
                    MAX_FULL_NAME_CHARS +
                    MAX_EMAIL_CHARS +
                    MAX_STUDENT_ID_CHARS +
                    MAX_PARTICIPANT_URL_CHARS
            ) +
            MAX_TAGS_PER_STUDENT *
            (CourseConfigurationValidator.MAX_TAG_SLUG_CHARS + JSON_TAG_STRUCTURE_BYTES)
}

internal enum class StudentRosterValidationError {
    TOO_MANY_STUDENTS,
    DUPLICATE_STUDENT_ID,
    INVALID_STUDENT,
    TOO_MANY_STUDENT_TAGS,
    INVALID_STUDENT_TAG,
    UNEXPECTED_STUDENT_ID,
    STUDENT_RESPONSE_TOO_LARGE,
}

internal class StudentRosterValidationException(
    val validationError: StudentRosterValidationError,
) : IllegalStateException("Student roster source returned invalid data: ${validationError.name}")

internal fun projectStudentRoster(
    students: List<StudentView>,
    maxStudents: Int = StudentRosterLimits.MAX_STUDENTS,
): List<StudentView> {
    requireValidRoster(
        maxStudents in 0..StudentRosterLimits.MAX_STUDENTS && students.size <= maxStudents,
        StudentRosterValidationError.TOO_MANY_STUDENTS,
    )
    val ids = HashSet<Long>(students.size)
    return students.map { student ->
        requireValidRoster(
            ids.add(student.id),
            StudentRosterValidationError.DUPLICATE_STUDENT_ID,
        )
        requireValidRoster(
            student.id.isJavaScriptSafePositiveInteger() &&
                student.username.isOptionalBoundedText(StudentRosterLimits.MAX_USERNAME_CHARS) &&
                student.fullName.isOptionalBoundedText(StudentRosterLimits.MAX_FULL_NAME_CHARS) &&
                student.email.isOptionalBoundedText(StudentRosterLimits.MAX_EMAIL_CHARS) &&
                student.studentId.isOptionalBoundedText(StudentRosterLimits.MAX_STUDENT_ID_CHARS) &&
                student.participantPageUrl.isValidParticipantUrl(),
            StudentRosterValidationError.INVALID_STUDENT,
        )
        requireValidRoster(
            student.tagSlugs.size <= StudentRosterLimits.MAX_TAGS_PER_STUDENT,
            StudentRosterValidationError.TOO_MANY_STUDENT_TAGS,
        )
        requireValidRoster(
            student.tagSlugs.distinct().size == student.tagSlugs.size &&
                student.tagSlugs.all(CourseConfigurationValidator.TAG_SLUG::matches),
            StudentRosterValidationError.INVALID_STUDENT_TAG,
        )
        val projected = student.copy(tagSlugs = student.tagSlugs.toList())
        requireValidRoster(
            Json
                .encodeToString(StudentView.serializer(), projected)
                .encodeToByteArray()
                .size <= StudentRosterLimits.MAX_SERIALIZED_STUDENT_BYTES,
            StudentRosterValidationError.STUDENT_RESPONSE_TOO_LARGE,
        )
        projected
    }
}

internal fun projectRequestedStudents(
    students: List<StudentView>,
    requestedIds: Set<Long>,
): List<StudentView> {
    val projected = projectStudentRoster(students, requestedIds.size)
    requireValidRoster(
        projected.all { it.id in requestedIds },
        StudentRosterValidationError.UNEXPECTED_STUDENT_ID,
    )
    return projected
}

internal fun List<StudentView>.retainedRosterWeightBytes(): Long =
    128L +
        size * 64L +
        sumOf { student ->
            96L +
                student.username.utf8Bytes() +
                student.fullName.utf8Bytes() +
                student.email.utf8Bytes() +
                student.studentId.utf8Bytes() +
                student.participantPageUrl.utf8Bytes() +
                student.tagSlugs.sumOf { 40L + it.utf8Bytes() }
        }

private fun String?.isOptionalBoundedText(maxChars: Int): Boolean = this == null || (length <= maxChars && none(Char::isISOControl))

private fun String?.isValidParticipantUrl(): Boolean {
    if (this == null) return true
    if (!isOptionalBoundedText(StudentRosterLimits.MAX_PARTICIPANT_URL_CHARS)) return false
    val uri = runCatching { URI(this) }.getOrNull() ?: return false
    return (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null &&
        uri.fragment == null &&
        (uri.port == -1 || uri.port in 1..65_535)
}

private fun String?.utf8Bytes(): Long = this?.encodeToByteArray()?.size?.toLong() ?: 0L

private fun requireValidRoster(
    condition: Boolean,
    error: StudentRosterValidationError,
) {
    if (!condition) throw StudentRosterValidationException(error)
}
