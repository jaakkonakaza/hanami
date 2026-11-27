package fi.aalto.cs.hanami

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun submissionArchive(): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip ->
        listOf(
            "project/src/main.py" to "print('hi')",
            "project/README.md" to "Notes",
        ).forEach { (name, content) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.encodeToByteArray())
            zip.closeEntry()
        }
    }
    return output.toByteArray()
}

internal fun submissionBody(
    id: Long,
    grade: Int,
    submitters: List<Long>,
    time: String,
    metadata: SubmissionBodyMetadata = SubmissionBodyMetadata(),
): String {
    val submitterJson = submitters.joinToString(",", "[", "]") { """{"id":$it,"url":"u","username":"u$it","is_external":false}""" }
    val files =
        when (id) {
            501L -> {
                """[{"id":1,"url":"http://aplus.test/files/501/hello.py","filename":"hello.py","param_name":"file1"}]"""
            }

            504L -> {
                """[{"id":2,"url":"http://aplus.test/files/504/project.zip","filename":"project.zip","param_name":"file1"}]"""
            }

            else -> {
                "[]"
            }
        }
    return """
        {
          "id": $id, "feedback": "autograder output for $id", "html_url": "h",
          "status": "ready", "grade": $grade, "late_penalty_applied": null,
          "submission_time": "$time",
          "exercise": {"id": 100, "max_points": 10},
          "files": $files, "submitters": $submitterJson,
          "grader": ${metadata.graderId?.let { """{"id":$it,"username":"u$it","is_external":false}""" } ?: "null"},
          "grading_data": ${metadata.gradingData ?: "null"}
        }
        """.trimIndent()
}

internal data class SubmissionBodyMetadata(
    val graderId: Long? = null,
    val gradingData: String? = null,
)
