package fi.aalto.cs.hanami.templates

internal const val MAX_TEMPLATE_MANIFEST_BYTES = 5 * 1024 * 1024
internal const val MAX_TEMPLATE_ARCHIVE_BYTES = 20 * 1024 * 1024
private const val MAX_TEMPLATE_EXPANDED_BYTES = 50 * 1024 * 1024
private const val MAX_TEMPLATE_ENTRIES = 500
private const val MAX_TEMPLATE_FILE_BYTES = 5 * 1024 * 1024

internal data class TemplateArchiveLimits(
    val archiveBytes: Int = MAX_TEMPLATE_ARCHIVE_BYTES,
    val expandedBytes: Int = MAX_TEMPLATE_EXPANDED_BYTES,
    val entries: Int = MAX_TEMPLATE_ENTRIES,
    val retainedFileBytes: Int = MAX_TEMPLATE_FILE_BYTES,
)
