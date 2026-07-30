package fi.aalto.cs.hanami.templates

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap

private const val MAX_DIFF_CACHE_ENTRIES = 1_024
private const val MAX_DIFF_CACHE_LINE_REFERENCES = 1_000_000
private const val MAX_CONCURRENT_DIFF_COMPUTATIONS = 4
private const val DIFF_CACHE_TTL_MILLIS = 60 * 60 * 1_000L

internal class UnchangedLineCache(
    private val nowMillis: () -> Long,
    private val compute: (String, String) -> List<Int>,
    private val maxEntries: Int = MAX_DIFF_CACHE_ENTRIES,
    private val maxLineReferences: Int = MAX_DIFF_CACHE_LINE_REFERENCES,
    maxConcurrentComputations: Int = MAX_CONCURRENT_DIFF_COMPUTATIONS,
    private val computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private data class Entry(
        val lines: List<Int>,
        val expiresAt: Long,
    )

    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private val computations = ConcurrentHashMap<String, Mutex>()
    private val permits = Semaphore(maxConcurrentComputations)
    private var cachedLineReferences = 0

    init {
        require(maxEntries > 0) { "diff cache entry limit must be positive" }
        require(maxLineReferences > 0) { "diff cache line limit must be positive" }
        require(maxConcurrentComputations > 0) { "diff computation concurrency must be positive" }
    }

    suspend fun unchangedLines(
        template: StoredTemplateFile,
        submission: String,
        submissionSha: String,
    ): List<Int> {
        val key = "${template.sha256}:$submissionSha"
        cached(key)?.let { return it }
        val mutex = computations.computeIfAbsent(key) { Mutex() }
        mutex.lock()
        return try {
            cached(key)
                ?: permits.withPermit {
                    withContext(computationDispatcher) {
                        compute(template.content, submission).also { store(key, it) }
                    }
                }
        } finally {
            mutex.unlock()
            computations.remove(key, mutex)
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        cachedLineReferences = 0
    }

    @Synchronized
    private fun cached(key: String): List<Int>? {
        val entry = entries[key] ?: return null
        if (entry.expiresAt <= nowMillis()) {
            entries.remove(key)
            cachedLineReferences -= entry.lines.size
            return null
        }
        return entry.lines
    }

    @Synchronized
    private fun store(
        key: String,
        lines: List<Int>,
    ) {
        if (lines.size > maxLineReferences) return
        entries.remove(key)?.let { cachedLineReferences -= it.lines.size }
        entries[key] = Entry(lines, nowMillis() + DIFF_CACHE_TTL_MILLIS)
        cachedLineReferences += lines.size
        while (entries.size > maxEntries || cachedLineReferences > maxLineReferences) {
            entries.entries.iterator().run {
                cachedLineReferences -= next().value.lines.size
                remove()
            }
        }
    }
}
