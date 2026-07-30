package fi.aalto.cs.hanami.submissions

private const val CACHE_ENTRY_OVERHEAD_BYTES = 192L

internal fun SubmissionRecord.retainedWeightBytes(): Long =
    CACHE_ENTRY_OVERHEAD_BYTES +
        feedbackHtml.utf8Bytes() +
        htmlUrl.utf8Bytes() +
        status.utf8Bytes() +
        submittedAt.utf8Bytes() +
        files.sumOf { file ->
            64L +
                file.url.utf8Bytes() +
                file.filename.utf8Bytes() +
                file.parameterName.utf8Bytes()
        } +
        submitterIds.size * 16L

internal fun Map<Long, List<String>>.retainedSubmissionTagWeightBytes(): Long =
    CACHE_ENTRY_OVERHEAD_BYTES +
        entries.sumOf { (_, tags) ->
            48L + tags.sumOf { tag -> 32L + tag.utf8Bytes() }
        }

internal fun GradingSubmissionSnapshot.retainedWeightBytes(): Long =
    CACHE_ENTRY_OVERHEAD_BYTES +
        exercise.name.utf8Bytes() +
        submissions.sumOf(GradingSubmissionSummary::retainedWeightBytes) +
        queueIndex.retainedWeightBytes()

internal fun GradingSubmissionSummary.retainedWeightBytes(): Long =
    96L +
        submittedAt.utf8Bytes() +
        submitterIds.size * 16L +
        tags.sumOf { tag -> 32L + tag.utf8Bytes() }

internal fun SubmissionFileBytes.retainedWeightBytes(): Long =
    96L +
        filename.utf8Bytes() +
        downloadUrl.utf8Bytes() +
        (bytes?.size?.toLong() ?: 0L)

private fun String?.utf8Bytes(): Long = this?.encodeToByteArray()?.size?.toLong() ?: 0L
