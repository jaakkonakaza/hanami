package fi.aalto.cs.hanami.aplus

internal data class AplusGatewaySettings(
    val ltiMenuLabel: String = "Hanami",
    val metadataFreshMillis: Long = 60 * 60_000L,
    val metadataMaxAgeMillis: Long = 24 * 60 * 60_000L,
    val profileMaxEntries: Int = 10_000,
    val metadataMaxEntriesPerKind: Int = 2_048,
    val metadataMaxBytesPerKind: Long = 64L * 1024 * 1024,
    val structureFreshMillis: Long = 6 * 60 * 60_000L,
    val structureMaxAgeMillis: Long = 24 * 60 * 60_000L,
    /**
     * Structures are cached per (course, token digest) pair, so the entry capacity must cover the
     * product of active courses and distinct staff tokens. Memory stays bounded by
     * [structureMaxBytes], not by this entry count.
     */
    val structureMaxEntries: Int = 4_096,
    val structureMaxBytes: Long = 64L * 1024 * 1024,
    val exerciseFormConcurrency: Int = 16,
) {
    init {
        require(ltiMenuLabel.isNotBlank() && ltiMenuLabel.length <= 100) {
            "LTI menu label must contain 1 to 100 characters"
        }
        require(exerciseFormConcurrency > 0) { "exercise form concurrency must be positive" }
    }
}
