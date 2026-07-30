package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.submissions.ExerciseRecord
import fi.aalto.cs.hanami.submissions.GradingSubmissionSummary
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionRecord
import fi.aalto.cs.hanami.submissions.SubmissionSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal fun testSubmission(files: List<SubmissionFileReference> = listOf(testSubmissionFile(1, "main.kt"))) =
    SubmissionRecord(
        id = 1,
        feedbackHtml = "",
        htmlUrl = "https://aplus.test/submissions/1",
        status = "ready",
        grade = 0,
        latePenaltyApplied = null,
        exerciseId = 1,
        maxPoints = 10,
        files = files,
        submitterIds = emptyList(),
        submittedAt = null,
        graderId = null,
    )

internal fun testGradingSubmission(id: Long = 1) =
    GradingSubmissionSummary(
        id = id,
        grade = 0,
        submitterIds = listOf(1),
        submittedAt = null,
        graded = false,
        tags = emptyList(),
    )

internal fun testSubmissionFile(
    id: Long,
    filename: String,
) = SubmissionFileReference(
    id = id,
    url = "https://aplus.test/files/$id/$filename",
    filename = filename,
    parameterName = "file",
)

internal class TestSubmissionSource(
    private val submissionLoad: suspend (Long, String) -> SubmissionRecord = { _, _ -> error("submission is not loaded") },
    private val exerciseLoad: suspend (Long, String) -> ExerciseRecord = { _, _ -> error("exercise is not loaded") },
    private val fileLoad: suspend (SubmissionFileReference, String, Int) -> ByteArray = { _, _, _ -> error("file is not loaded") },
    private val gradingLoad: suspend (Long, Long, String) -> List<GradingSubmissionSummary> = { _, _, _ -> error("grading submissions are not loaded") },
    private val tagLoad: suspend (Long, Long, String) -> Map<Long, List<String>> = { _, _, _ -> error("submission tags are not loaded") },
) : SubmissionSource {
    override suspend fun submission(
        submissionId: Long,
        token: String,
    ): SubmissionRecord = submissionLoad(submissionId, token)

    override suspend fun exercise(
        exerciseId: Long,
        token: String,
    ): ExerciseRecord = exerciseLoad(exerciseId, token)

    override suspend fun downloadFile(
        file: SubmissionFileReference,
        token: String,
        maxBytes: Int,
    ): ByteArray = fileLoad(file, token, maxBytes)

    override suspend fun gradingSubmissions(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): List<GradingSubmissionSummary> = gradingLoad(courseId, exerciseId, token)

    override suspend fun submissionTags(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): Map<Long, List<String>> = tagLoad(courseId, exerciseId, token)
}

internal fun submissionZip(vararg entries: Pair<String, String>): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        for ((path, content) in entries) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(content.encodeToByteArray())
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}

internal fun unzipSubmission(bytes: ByteArray): List<Pair<String, String>> {
    val entries = mutableListOf<Pair<String, String>>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            entries += entry.name to zip.readBytes().decodeToString()
        }
    }
    return entries
}
