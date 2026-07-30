package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.submissions.SubmissionContentResponse
import fi.aalto.cs.hanami.submissions.SubmissionFileContent
import fi.aalto.cs.hanami.submissions.SubmissionFilePreview
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun templateContentResponse(
    content: String,
    filename: String = "functions.py",
) = SubmissionContentResponse(
    id = 1,
    exerciseId = 96,
    maxPoints = 10,
    status = "ready",
    grade = 0,
    submittedAt = null,
    submitterIds = emptyList(),
    htmlUrl = "https://aplus.test/submissions/1",
    feedbackHtml = "",
    tags = emptyList(),
    files = listOf(templateSubmissionFile(filename, content)),
)

internal fun templateSubmissionFile(
    filename: String,
    content: String,
) = SubmissionFileContent(
    filename = filename,
    preview = SubmissionFilePreview.INLINE,
    contentBase64 = Base64.getEncoder().encodeToString(content.encodeToByteArray()),
)

internal fun templateZip(vararg files: Pair<String, String>): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip ->
        files.forEach { (name, content) ->
            zip.putNextEntry(ZipEntry(name).apply { time = 0 })
            zip.write(content.encodeToByteArray())
            zip.closeEntry()
        }
    }
    return output.toByteArray()
}

internal fun rawTemplateZip(
    name: String,
    content: ByteArray,
): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip ->
        zip.putNextEntry(ZipEntry(name).apply { time = 0 })
        zip.write(content)
        zip.closeEntry()
    }
    return output.toByteArray()
}
