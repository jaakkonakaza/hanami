package fi.aalto.cs.hanami.submissions

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.util.zip.ZipInputStream

internal fun boundInlineContent(
    files: List<SubmissionFileBytes>,
    limit: Int = MAX_INLINE_SUBMISSION_BYTES,
): List<SubmissionFileBytes> {
    var used = 0
    return files.map { file ->
        val size = file.bytes?.size ?: return@map file
        if (used + size <= limit) {
            used += size
            file
        } else {
            file.copy(bytes = null, previewReason = SubmissionFilePreviewReason.TOO_LARGE)
        }
    }
}

internal suspend fun readSubmissionFile(
    response: HttpResponse,
    limit: Int,
    budget: SubmissionContentBudget? = null,
): ByteArray {
    val input = response.bodyAsChannel()
    response.contentLength()?.let {
        if (it > limit) {
            input.cancel(null)
            throw IllegalArgumentException("submission file is too large")
        }
    }
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = input.readAvailable(buffer)
        if (count < 0) break
        if (count == 0) continue
        if (output.size() + count > limit) {
            input.cancel(null)
            throw IllegalArgumentException("submission file is too large")
        }
        budget?.reserve(count)
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

internal data class ExpandedArchive(
    val files: List<SubmissionFileBytes>,
    val decodedBytes: Int,
)

private class ScannedArchiveEntry(
    val path: String,
    val bytes: ByteArray?,
)

private data class ScannedArchive(
    val entries: List<ScannedArchiveEntry>,
    val decodedBytes: Int,
)

private fun scanZipArchive(
    bytes: ByteArray,
    compressedLimit: Int,
    expandedLimit: Long,
    inlineEntryLimit: Int? = null,
    pathLengthLimit: Int? = null,
    budget: SubmissionContentBudget? = null,
): ScannedArchive {
    require(bytes.size <= compressedLimit) { "submission archive is too large" }
    val entries = mutableListOf<ScannedArchiveEntry>()
    val paths = mutableSetOf<String>()
    var totalBytes = 0L
    var entryCount = 0

    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            entryCount += 1
            require(entryCount <= MAX_ARCHIVE_ENTRIES) { "submission archive has too many entries" }
            if (entry.isDirectory) continue
            val filename = normalizeArchivePath(entry.name, pathLengthLimit)
            require(paths.add(filename)) { "submission archive contains duplicate paths" }

            val output = inlineEntryLimit?.let { ByteArrayOutputStream() }
            var previewable = output != null
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = zip.read(buffer)
                if (count < 0) break
                totalBytes += count
                require(totalBytes <= expandedLimit) { "submission archive expands too large" }
                budget?.reserve(count)
                if (
                    previewable &&
                    output != null &&
                    output.size() + count <= inlineEntryLimit
                ) {
                    output.write(buffer, 0, count)
                } else {
                    previewable = false
                }
            }
            entries += ScannedArchiveEntry(filename, if (previewable) output?.toByteArray() else null)
        }
    }
    require(entries.isNotEmpty()) { "submission archive contains no files" }
    return ScannedArchive(entries, totalBytes.toInt())
}

internal fun expandZipArchive(
    bytes: ByteArray,
    budget: SubmissionContentBudget = SubmissionContentBudget(MAX_ARCHIVE_CONTENT_BYTES.toLong()),
    downloadUrl: String? = null,
): ExpandedArchive {
    val archive =
        scanZipArchive(
            bytes = bytes,
            compressedLimit = MAX_ARCHIVE_BYTES,
            expandedLimit = MAX_ARCHIVE_CONTENT_BYTES.toLong(),
            inlineEntryLimit = MAX_INLINE_FILE_BYTES,
            pathLengthLimit = MAX_ARCHIVE_PATH_LENGTH,
            budget = budget,
        )
    val commonRoot =
        archive.entries.first().path.substringBefore('/').takeIf { root ->
            archive.entries.all { '/' in it.path && it.path.substringBefore('/') == root }
        }
    val files =
        archive.entries.map { entry ->
            SubmissionFileBytes(
                filename = if (commonRoot == null) entry.path else entry.path.substringAfter('/'),
                bytes = entry.bytes,
                downloadUrl = downloadUrl,
                downloadKind = SubmissionFileDownloadKind.ARCHIVE,
                previewReason = SubmissionFilePreviewReason.TOO_LARGE.takeIf { entry.bytes == null },
            )
        }
    return ExpandedArchive(files, archive.decodedBytes)
}

internal fun uniqueArchivePaths(rawPaths: List<String>): List<String> {
    val used = mutableSetOf<String>()
    return rawPaths.map { rawPath ->
        val path = normalizeArchivePath(rawPath, MAX_ARCHIVE_PATH_LENGTH)
        if (used.add(path)) {
            path
        } else {
            var copy = 2
            var candidate: String
            do {
                val suffix = " ($copy)"
                candidate = path.take(MAX_ARCHIVE_PATH_LENGTH - suffix.length) + suffix
                copy += 1
            } while (!used.add(candidate))
            candidate
        }
    }
}

private fun normalizeArchivePath(
    raw: String,
    lengthLimit: Int? = null,
): String {
    val unix = raw.replace('\\', '/')
    require(
        unix.isNotBlank() &&
            (lengthLimit == null || unix.length <= lengthLimit) &&
            !unix.startsWith('/') &&
            !Regex("^[A-Za-z]:").containsMatchIn(unix) &&
            unix.split('/').none { it == ".." },
    ) {
        "submission archive contains an invalid path"
    }
    val normalized =
        try {
            Path
                .of(unix)
                .normalize()
                .toString()
                .replace('\\', '/')
        } catch (_: InvalidPathException) {
            throw IllegalArgumentException("submission archive contains an invalid path")
        }
    require(normalized != "." && normalized != ".." && !normalized.startsWith("../")) {
        "submission archive contains an invalid path"
    }
    return normalized
}
