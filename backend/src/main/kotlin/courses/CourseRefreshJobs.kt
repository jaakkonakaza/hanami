package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.concurrency.cancelAndJoinScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class CourseRefreshJob(
    val id: String,
    val courseId: Long,
    val kind: String,
    val phase: String,
    val updatedAtMillis: Long,
)

internal class CourseRefreshQueueFullException : RuntimeException("course refresh queue is full")

internal class CourseRefreshJobs(
    concurrency: Int = 4,
    private val maxJobs: Int = 256,
    private val retentionMillis: Long = 10 * 60_000L,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AutoCloseable {
    private data class Key(
        val courseId: Long,
        val kind: String,
    )

    private data class JobRecord(
        var current: CourseRefreshJob,
        val events: MutableList<CourseRefreshJob>,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val permits = Semaphore(concurrency)
    private val jobs = ConcurrentHashMap<String, JobRecord>()
    private val active = ConcurrentHashMap<Key, String>()

    init {
        require(concurrency > 0) { "refresh job concurrency must be positive" }
        require(maxJobs > 0) { "refresh job limit must be positive" }
        require(retentionMillis > 0) { "refresh job retention must be positive" }
    }

    @Suppress("TooGenericExceptionCaught")
    fun start(
        courseId: Long,
        kind: String,
        requestId: String? = null,
        work: suspend ((String) -> Unit) -> Unit,
    ): CourseRefreshJob {
        val key = Key(courseId, kind)
        synchronized(this) {
            prune()
            active[key]?.let(jobs::get)?.let { return it.current }
            if (jobs.size >= maxJobs) {
                jobs.values
                    .filter { it.current.phase in TERMINAL_PHASES }
                    .minByOrNull { it.current.updatedAtMillis }
                    ?.let { jobs.remove(it.current.id, it) }
            }
            if (jobs.size >= maxJobs) throw CourseRefreshQueueFullException()
            val id = ByteArray(JOB_ID_BYTES).also(random::nextBytes).let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
            val queued = CourseRefreshJob(id, courseId, kind, "queued", nowMillis())
            jobs[id] = JobRecord(queued, mutableListOf(queued))
            active[key] = id
            scope.launch {
                try {
                    permits.withPermit {
                        work { phase -> update(id, phase) }
                        update(id, "completed")
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    update(id, "failed")
                    logger.error(
                        "Course refresh failed for course {} kind {}; requestId={}",
                        courseId,
                        kind,
                        requestId,
                        error,
                    )
                } finally {
                    active.remove(key, id)
                }
            }
            return queued
        }
    }

    @Synchronized
    fun find(
        courseId: Long,
        id: String,
    ): CourseRefreshJob? {
        prune()
        return jobs[id]?.current?.takeIf { it.courseId == courseId }
    }

    @Synchronized
    fun eventsSince(
        courseId: Long,
        id: String,
        index: Int,
    ): List<CourseRefreshJob>? {
        prune()
        val record = jobs[id]?.takeIf { it.current.courseId == courseId } ?: return null
        return record.events.drop(index)
    }

    @Synchronized
    private fun update(
        id: String,
        phase: String,
    ) {
        jobs[id]?.let { record ->
            val updated = record.current.copy(phase = phase, updatedAtMillis = nowMillis())
            record.current = updated
            record.events += updated
        }
    }

    @Synchronized
    private fun prune() {
        val cutoff = nowMillis() - retentionMillis
        jobs.entries.removeIf { (_, record) ->
            record.current.phase in TERMINAL_PHASES && record.current.updatedAtMillis <= cutoff
        }
    }

    override fun close() {
        scope.cancelAndJoinScope()
        jobs.clear()
        active.clear()
    }

    private companion object {
        const val JOB_ID_BYTES = 18
        val TERMINAL_PHASES = setOf("completed", "failed")
        val logger: org.slf4j.Logger = LoggerFactory.getLogger(CourseRefreshJobs::class.java)
    }
}
