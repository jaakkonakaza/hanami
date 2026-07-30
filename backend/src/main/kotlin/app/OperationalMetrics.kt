package fi.aalto.cs.hanami.app

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal class OperationalMetrics(
    private val registry: MeterRegistry,
) {
    private val gradePublicationReconciliationRequired =
        registry.counter(
            "hanami.grade.publication.reconciliation.required",
        )
    private val cacheQueueDepths = ConcurrentHashMap<String, AtomicInteger>()

    fun gradePublicationReconciliationRequired() {
        gradePublicationReconciliationRequired.increment()
    }

    fun cacheEvent(
        kind: String,
        event: String,
    ) {
        registry.counter("hanami.cache.events", "kind", kind, "result", event).increment()
    }

    fun upstreamDuration(durationMillis: Long) {
        registry.timer("hanami.aplus.upstream.duration").record(durationMillis, TimeUnit.MILLISECONDS)
    }

    fun cacheQueueDepth(
        kind: String,
        depth: Int,
    ) {
        cacheQueueDepths
            .computeIfAbsent(kind) { label ->
                AtomicInteger().also {
                    Gauge
                        .builder("hanami.cache.refresh.queue.depth", it) { value -> value.get().toDouble() }
                        .tag("kind", label)
                        .register(registry)
                }
            }.set(depth)
    }
}
