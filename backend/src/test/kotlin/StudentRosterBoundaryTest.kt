package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_PAGE_SIZE
import fi.aalto.cs.hanami.courses.StudentRosterLimits
import fi.aalto.cs.hanami.courses.StudentRosterValidationError
import fi.aalto.cs.hanami.courses.StudentRosterValidationException
import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.courses.projectStudentRoster
import fi.aalto.cs.hanami.encoding.MAX_INTERNAL_JSON_RESPONSE_BYTES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StudentRosterBoundaryTest {
    @Test
    fun `roster accepts the exact cardinality boundary and rejects one more`() {
        val exact =
            List(StudentRosterLimits.MAX_STUDENTS) { index ->
                student(index + 1L)
            }

        assertEquals(StudentRosterLimits.MAX_STUDENTS, projectStudentRoster(exact).size)
        assertRosterError(StudentRosterValidationError.TOO_MANY_STUDENTS) {
            projectStudentRoster(exact + student(StudentRosterLimits.MAX_STUDENTS + 1L))
        }
    }

    @Test
    fun `student fields and tag cardinality accept exact boundaries`() {
        val tags =
            List(CourseConfigurationValidator.MAX_TAGS) { index ->
                "t${index.toString().padStart(3, '0')}${"x".repeat(45)}"
            }
        val urlPrefix = "https://example.test/"
        val exact =
            student(
                id = 1,
                username = "u".repeat(StudentRosterLimits.MAX_USERNAME_CHARS),
                fullName = "n".repeat(StudentRosterLimits.MAX_FULL_NAME_CHARS),
                email = "e".repeat(StudentRosterLimits.MAX_EMAIL_CHARS),
                studentId = "s".repeat(StudentRosterLimits.MAX_STUDENT_ID_CHARS),
                tagSlugs = tags,
                participantPageUrl =
                    urlPrefix +
                        "p".repeat(StudentRosterLimits.MAX_PARTICIPANT_URL_CHARS - urlPrefix.length),
            )

        assertEquals(exact, projectStudentRoster(listOf(exact)).single())
        assertTrue(
            MAX_STUDENT_SEARCH_PAGE_SIZE.toLong() * StudentRosterLimits.MAX_SERIALIZED_STUDENT_BYTES +
                MAX_PAGE_ENVELOPE_BYTES <=
                MAX_INTERNAL_JSON_RESPONSE_BYTES,
        )
        assertRosterError(StudentRosterValidationError.TOO_MANY_STUDENT_TAGS) {
            projectStudentRoster(listOf(exact.copy(tagSlugs = tags + "overflow")))
        }
    }

    @Test
    fun `student projection rejects duplicate ids malformed tags unsafe ids and invalid links`() {
        val invalid =
            listOf(
                StudentRosterValidationError.DUPLICATE_STUDENT_ID to listOf(student(1), student(1)),
                StudentRosterValidationError.INVALID_STUDENT to listOf(student(0)),
                StudentRosterValidationError.INVALID_STUDENT_TAG to
                    listOf(student(1, tagSlugs = listOf("valid", "valid"))),
                StudentRosterValidationError.INVALID_STUDENT_TAG to
                    listOf(student(1, tagSlugs = listOf("not_valid"))),
                StudentRosterValidationError.INVALID_STUDENT to
                    listOf(student(1, participantPageUrl = "https://user@example.test/student")),
            )
        invalid.forEach { (expected, roster) ->
            assertRosterError(expected) { projectStudentRoster(roster) }
        }
    }

    @Test
    fun `student string fields reject one character above their limits`() {
        val invalid =
            listOf(
                student(1, username = "u".repeat(StudentRosterLimits.MAX_USERNAME_CHARS + 1)),
                student(1, fullName = "n".repeat(StudentRosterLimits.MAX_FULL_NAME_CHARS + 1)),
                student(1, email = "e".repeat(StudentRosterLimits.MAX_EMAIL_CHARS + 1)),
                student(1, studentId = "s".repeat(StudentRosterLimits.MAX_STUDENT_ID_CHARS + 1)),
            )
        invalid.forEach { candidate ->
            assertRosterError(StudentRosterValidationError.INVALID_STUDENT) {
                projectStudentRoster(listOf(candidate))
            }
        }
    }

    @Test
    fun `a student without an email is kept`() {
        // A+ sends blank email addresses for accounts created from configurations or clones.
        val roster = projectStudentRoster(listOf(student(1, email = ""), student(2, email = null)))

        assertEquals(listOf("", null), roster.map { it.email })
    }

    private fun student(
        id: Long,
        username: String? = "student-$id",
        fullName: String? = "Student $id",
        email: String? = "student-$id@example.invalid",
        studentId: String? = id.toString(),
        tagSlugs: List<String> = emptyList(),
        participantPageUrl: String? = "https://example.test/students/$id",
    ) = StudentView(
        id = id,
        username = username,
        fullName = fullName,
        email = email,
        studentId = studentId,
        tagSlugs = tagSlugs,
        participantPageUrl = participantPageUrl,
    )

    private inline fun assertRosterError(
        expected: StudentRosterValidationError,
        block: () -> Unit,
    ) {
        val error = assertFailsWith<StudentRosterValidationException>(block = block)
        assertEquals(expected, error.validationError)
    }

    private companion object {
        const val MAX_PAGE_ENVELOPE_BYTES = 4_096
    }
}
