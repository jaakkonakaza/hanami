package fi.aalto.cs.hanami.submissions

internal class SubmissionArchiveCodec {
    fun expand(
        bytes: ByteArray,
        budget: SubmissionContentBudget = SubmissionContentBudget(MAX_ARCHIVE_CONTENT_BYTES.toLong()),
        downloadUrl: String? = null,
    ): ExpandedArchive = expandZipArchive(bytes, budget, downloadUrl)

    fun uniquePaths(paths: List<String>): List<String> = uniqueArchivePaths(paths)
}
