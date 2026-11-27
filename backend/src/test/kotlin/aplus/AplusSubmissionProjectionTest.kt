package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.SubmissionDataRowDto
import fi.aalto.cs.aplus.client.dto.SubmissionDto
import fi.aalto.cs.aplus.client.dto.SubmissionExerciseDto
import fi.aalto.cs.aplus.client.dto.SubmittedFileDto
import fi.aalto.cs.aplus.client.dto.UserBriefDto
import fi.aalto.cs.hanami.grading.MAX_GRADING_POINTS
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AplusSubmissionProjectionTest {
    @Test
    fun `detail normalizes nullable feedback and rejects duplicate submitters`() {
        val body = detail()

        val projected = projectSubmissionDetail(body, expectedSubmissionId = 1, validateUrl = { it })
        assertEquals("", projected.feedbackHtml)
        assertEquals(listOf(12L), projected.submitterIds)

        val error =
            assertFailsWith<AplusSubmissionValidationException> {
                projectSubmissionDetail(
                    body.copy(submitters = listOf(submitter(12), submitter(12))),
                    expectedSubmissionId = 1,
                    validateUrl = { it },
                )
            }
        assertEquals(AplusSubmissionValidationError.DUPLICATE_SUBMITTER, error.validationError)
    }

    @Test
    fun `detail clamps a grade above the exercise maximum and keeps the hard bounds`() {
        val clamped =
            projectSubmissionDetail(
                detail().copy(grade = 12),
                expectedSubmissionId = 1,
                validateUrl = { it },
            )
        assertEquals(10, clamped.grade)

        listOf(-1, MAX_GRADING_POINTS + 1).forEach { grade ->
            assertFailsWith<AplusSubmissionValidationException> {
                projectSubmissionDetail(
                    detail().copy(grade = grade),
                    expectedSubmissionId = 1,
                    validateUrl = { it },
                )
            }
        }
    }

    @Test
    fun `detail refuses to clamp a grade against a maximum of zero`() {
        val zeroMaximum = detail().copy(exercise = exercise().copy(maxPoints = 0))

        assertEquals(
            0,
            projectSubmissionDetail(
                zeroMaximum.copy(grade = 0),
                expectedSubmissionId = 1,
                validateUrl = { it },
            ).grade,
        )
        val error =
            assertFailsWith<AplusSubmissionValidationException> {
                projectSubmissionDetail(zeroMaximum, expectedSubmissionId = 1, validateUrl = { it })
            }
        assertEquals(AplusSubmissionValidationError.INVALID_SUBMISSION, error.validationError)
    }

    @Test
    fun `submission rows become a stable canonical group and inconsistent rows fail`() {
        val rows =
            listOf(
                row(submissionId = 2, submitterId = 14, tags = "second | first"),
                row(submissionId = 2, submitterId = 13, tags = "first"),
                row(submissionId = 1, submitterId = 12, tags = ""),
            )

        val projected = projectSubmissionData(rows).submissions
        assertEquals(listOf(1L, 2L), projected.map { it.id })
        assertEquals(listOf(13L, 14L), projected[1].submitterIds)
        assertEquals(listOf("first", "second"), projected[1].tags)

        assertFailsWith<AplusSubmissionValidationException> {
            projectSubmissionData(
                listOf(
                    row(submissionId = 2, submitterId = 13, grade = 1),
                    row(submissionId = 2, submitterId = 14, grade = 2),
                ),
            )
        }
    }

    @Test
    fun `the submission cap counts submissions rather than rows`() {
        val group = listOf(row(submissionId = 1, submitterId = 12), row(submissionId = 1, submitterId = 13))

        assertEquals(1, projectSubmissionData(group, maxSubmissions = 1).submissions.size)

        val error =
            assertFailsWith<AplusSubmissionValidationException> {
                projectSubmissionData(group + row(submissionId = 2, submitterId = 12), maxSubmissions = 1)
            }
        assertEquals(AplusSubmissionValidationError.TOO_MANY_SUBMISSIONS, error.validationError)
    }

    @Test
    fun `confirmation accepts the exact grading-data byte ceiling and rejects one byte more`() {
        val exact = gradingDataWithEncodedBytes(AplusSubmissionLimits.MAX_GRADING_DATA_UTF8_BYTES)
        val oversized = gradingDataWithEncodedBytes(AplusSubmissionLimits.MAX_GRADING_DATA_UTF8_BYTES + 1)

        assertEquals(
            "publication-1",
            projectGradeConfirmation(confirmation(exact), 1, 100).publicationId,
        )
        assertFailsWith<AplusSubmissionValidationException> {
            projectGradeConfirmation(confirmation(oversized), 1, 100)
        }
    }

    @Test
    fun `confirmation rejects a malformed publication id`() {
        assertFailsWith<AplusSubmissionValidationException> {
            projectGradeConfirmation(
                confirmation(JsonObject(mapOf("publicationId" to JsonObject(emptyMap())))),
                1,
                100,
            )
        }
    }

    @Test
    fun `confirmation treats JSON null grading data as no publication id`() {
        assertNull(projectGradeConfirmation(confirmation(JsonNull), 1, 100).publicationId)
        assertNull(projectGradeConfirmation(confirmation(null), 1, 100).publicationId)
    }

    private fun detail() =
        SubmissionDto(
            id = 1,
            feedback = null,
            htmlUrl = "https://aplus.test/submissions/1",
            status = "ready",
            grade = 8,
            latePenaltyApplied = null,
            exercise = exercise(),
            files =
                listOf(
                    SubmittedFileDto(
                        id = 10,
                        url = "https://aplus.test/files/10",
                        filename = "main.py",
                        paramName = "file",
                    ),
                ),
            submitters = listOf(submitter(12)),
        )

    private fun confirmation(gradingData: JsonElement?) =
        SubmissionDto(
            id = 1,
            status = "ready",
            grade = 8,
            exercise = exercise(),
            gradingData = gradingData,
        )

    private fun exercise() =
        SubmissionExerciseDto(
            id = 100,
            maxPoints = 10,
        )

    private fun submitter(id: Long) = UserBriefDto(id, username = "user$id", isExternal = false)

    private fun row(
        submissionId: Long,
        submitterId: Long,
        grade: Int = 1,
        tags: String = "",
    ) = SubmissionDataRowDto(
        submissionId = submissionId,
        exerciseId = 100,
        userId = submitterId,
        status = "ready",
        time = "2026-01-01T00:00:00Z",
        grade = grade,
        graderEmail = "grader@example.test",
        tags = tags,
    )

    private fun gradingDataWithEncodedBytes(targetBytes: Int): JsonObject {
        val base =
            JsonObject(
                mapOf(
                    "publicationId" to JsonPrimitive("publication-1"),
                    "padding" to JsonPrimitive(""),
                ),
            )
        val paddingBytes = targetBytes - base.toString().encodeToByteArray().size
        return JsonObject(
            mapOf(
                "publicationId" to JsonPrimitive("publication-1"),
                "padding" to JsonPrimitive("x".repeat(paddingBytes)),
            ),
        )
    }
}
