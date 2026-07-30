package fi.aalto.cs.hanami.submissions

import java.io.OutputStream
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

const val MAX_ARCHIVE_BYTES = 20 * 1024 * 1024
const val MAX_ARCHIVE_CONTENT_BYTES = 50 * 1024 * 1024
const val MAX_SUBMISSION_CONTENT_BYTES = 100 * 1024 * 1024
const val MAX_ARCHIVE_ENTRIES = 500
const val MAX_ARCHIVE_PATH_LENGTH = 1024
const val MAX_INLINE_FILE_BYTES = 5 * 1024 * 1024
const val MAX_INLINE_SUBMISSION_BYTES = 20 * 1024 * 1024
const val MAX_SUBMISSION_DOWNLOAD_BYTES = 100 * 1024 * 1024

class GradingSubmissionLimitExceededException(
    val limit: Int,
) : RuntimeException("grading submission count exceeds $limit")

/** Tracks the combined uncompressed bytes admitted to one submission response. */
internal class SubmissionContentBudget(
    private val limit: Long = MAX_SUBMISSION_CONTENT_BYTES.toLong(),
) {
    private val used = AtomicLong()

    fun reserve(bytes: Int) {
        require(used.addAndGet(bytes.toLong()) <= limit) { "submission content is too large" }
    }

    fun remaining(): Int = (limit - used.get()).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
}

data class GradingSubmissionSnapshot(
    val exercise: ExerciseRecord,
    val submissions: List<GradingSubmissionSummary>,
) {
    internal val queueIndex = GradingSubmissionIndex.build(submissions)
}

/**
 * A bounded ZIP archive that releases entry bytes after one write.
 *
 * [writeTo] consumes the archive. Callers must not attempt to write the same instance twice.
 */
class SubmissionArchive private constructor(
    val filename: String,
    private var originalBytes: ByteArray?,
    private val entries: MutableList<Entry>,
) {
    private class Entry(
        val path: String,
        var bytes: ByteArray,
    )

    /** Writes this archive to [output] and clears its buffered entry bytes. */
    fun writeTo(output: OutputStream) {
        originalBytes?.let { bytes ->
            output.write(bytes)
            originalBytes = null
            return
        }
        ZipOutputStream(output).use { zip ->
            zip.setLevel(1)
            for (entry in entries) {
                zip.putNextEntry(ZipEntry(entry.path).apply { time = 0 })
                zip.write(entry.bytes)
                zip.closeEntry()
                entry.bytes = ByteArray(0)
            }
        }
        entries.clear()
    }

    companion object {
        fun rebuilt(
            filename: String,
            files: List<Pair<String, ByteArray>>,
        ) = SubmissionArchive(
            filename,
            null,
            files.mapTo(mutableListOf()) { (path, bytes) -> Entry(path, bytes) },
        )

        fun original(
            filename: String,
            bytes: ByteArray,
        ) = SubmissionArchive(filename, bytes, mutableListOf())
    }
}

data class SubmissionFileBytes(
    val filename: String,
    val bytes: ByteArray? = null,
    val downloadUrl: String? = null,
    val downloadKind: SubmissionFileDownloadKind? = null,
    val previewReason: SubmissionFilePreviewReason? = null,
) {
    init {
        require((bytes == null) == (previewReason != null))
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SubmissionFileBytes) return false
        val sameBytes = bytes === other.bytes || (bytes != null && other.bytes != null && bytes.contentEquals(other.bytes))
        return filename == other.filename &&
            sameBytes &&
            downloadUrl == other.downloadUrl &&
            downloadKind == other.downloadKind &&
            previewReason == other.previewReason
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + (bytes?.contentHashCode() ?: 0)
        result = 31 * result + downloadUrl.hashCode()
        result = 31 * result + downloadKind.hashCode()
        result = 31 * result + previewReason.hashCode()
        return result
    }

    fun encoded(): SubmissionFileContent =
        SubmissionFileContent(
            filename = filename,
            preview = if (bytes == null) SubmissionFilePreview.DOWNLOAD_ONLY else SubmissionFilePreview.INLINE,
            contentBase64 = bytes?.let(Base64.getEncoder()::encodeToString),
            downloadUrl = downloadUrl,
            downloadKind = downloadKind,
            previewReason = previewReason,
        )
}
