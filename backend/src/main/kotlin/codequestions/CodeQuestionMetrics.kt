package fi.aalto.cs.hanami.codequestions

import io.micrometer.core.instrument.MeterRegistry
import java.util.concurrent.atomic.AtomicLong

internal class CodeQuestionMetrics(
    registry: MeterRegistry? = null,
) {
    private val created = registry?.counter("hanami.code.questions.created")
    private val uploadedBytes = registry?.counter("hanami.code.questions.uploaded.bytes")
    private val cleaned = registry?.counter("hanami.code.questions.cleaned")
    private val cleanedBytes = registry?.counter("hanami.code.questions.cleaned.bytes")
    private val cleanupFailures = registry?.counter("hanami.code.questions.cleanup.failures")
    private val cleanupDuration = registry?.timer("hanami.code.questions.cleanup.duration")
    private val activeFileBytes = AtomicLong()
    private val activeQuestionBytes = AtomicLong()
    private val activeRequests = AtomicLong()
    private val cleanupBacklogAgeMillis = AtomicLong()
    private val registry = registry

    init {
        registry?.gauge("hanami.code.questions.active.file.bytes", activeFileBytes)
        registry?.gauge("hanami.code.questions.active.question.bytes", activeQuestionBytes)
        registry?.gauge("hanami.code.questions.active.requests", activeRequests)
        registry?.gauge("hanami.code.questions.cleanup.backlog.age.millis", cleanupBacklogAgeMillis)
    }

    fun created(bytes: Long) {
        created?.increment()
        uploaded(bytes)
    }

    fun uploaded(bytes: Long) {
        uploadedBytes?.increment(bytes.toDouble())
    }

    fun rejected(reason: String) {
        registry?.counter("hanami.code.questions.rejected", "reason", reason)?.increment()
    }

    fun cleaned(count: Int) {
        cleaned?.increment(count.toDouble())
    }

    fun active(
        fileBytes: Long,
        questionBytes: Long,
        requests: Long,
    ) {
        activeFileBytes.set(fileBytes.coerceAtLeast(0))
        activeQuestionBytes.set(questionBytes.coerceAtLeast(0))
        activeRequests.set(requests.coerceAtLeast(0))
    }

    fun cleanup(
        batch: CodeQuestionCleanupBatch,
        durationNanos: Long,
        now: Long,
    ) {
        cleaned(batch.deleted)
        cleanedBytes?.increment(batch.bytes.toDouble())
        cleanupDuration?.record(durationNanos, java.util.concurrent.TimeUnit.NANOSECONDS)
        cleanupBacklogAgeMillis.set(
            batch.oldestExpiredAtMillis?.let { (now - it).coerceAtLeast(0) } ?: 0,
        )
    }

    fun cleanupFailed() {
        cleanupFailures?.increment()
    }
}
