package fi.aalto.cs.hanami.courses

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Ticker
import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.concurrency.CacheEventListener
import fi.aalto.cs.hanami.concurrency.CacheFreshness
import fi.aalto.cs.hanami.concurrency.CachedValue
import fi.aalto.cs.hanami.concurrency.ExpiringSet
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.StaleCachePolicy
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.StaleWhileRevalidateCache
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal data class CourseStoreSettings(
    val rosterFreshMillis: Long = 15 * 60_000L,
    val rosterMaxAgeMillis: Long = 60 * 60_000L,
    val rosterMaxBytes: Long = 256L * 1024 * 1024,
    val studentDisplayMaxBytes: Long = 32L * 1024 * 1024,
    val progressFreshMillis: Long = 60_000L,
    val progressMaxAgeMillis: Long = 5 * 60_000L,
    val progressMaxBytes: Long = 128L * 1024 * 1024,
    val missingStudentMillis: Long = 30_000L,
    val maxEntriesPerKind: Int = 10_000,
)

@Suppress("TooManyFunctions")
internal class CourseStore(
    private val settings: CourseStoreSettings = CourseStoreSettings(),
    private val clock: StaleCacheClock = StaleCacheClock(),
    private val cacheEvents: (String, String) -> Unit = { _, _ -> },
    private val cacheQueueDepth: (String, Int) -> Unit = { _, _ -> },
    private val refreshQueue: StaleRefreshQueue? = null,
) : AutoCloseable {
    private data class StudentRoster(
        val students: List<StudentView>,
        val byId: Map<Long, StudentView>,
        val byAscendingId: List<StudentView>,
    )

    private data class StudentDisplay(
        val id: Long,
        val username: String?,
        val fullName: String?,
        val tagSlugs: List<String>,
        val participantPageUrl: String?,
    )

    private data class RosterKey(
        val courseId: Long,
        val courseRevision: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private data class StudentDisplayKey(
        val courseId: Long,
        val courseRevision: Long,
        val studentId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    data class StudentKey(
        val courseId: Long,
        val courseRevision: Long,
        val studentId: String,
        val authorizationScope: AuthorizationScopeId,
    )

    private val studentsByCourse =
        cache<RosterKey, StudentRoster>(
            "roster",
            settings.rosterFreshMillis,
            settings.rosterMaxAgeMillis,
            maxWeight = settings.rosterMaxBytes,
            weigh = { it.retainedWeightBytes() },
            onInstalled = { key, _ ->
                beginRosterInstallation(key.courseId, key.courseRevision, key.authorizationScope)
            },
            partitionOf = RosterKey::authorizationScope,
        )
    private val studentPoints =
        cache<StudentKey, CoursePoints>(
            "student_points",
            settings.progressFreshMillis,
            settings.progressMaxAgeMillis,
            maxWeight = settings.progressMaxBytes,
            weigh = { it.retainedWeightBytes() },
            partitionOf = StudentKey::authorizationScope,
        )
    private val pointsSummaries =
        cache<StudentKey, StudentPointsSummary>(
            "points_summary",
            settings.progressFreshMillis,
            settings.progressMaxAgeMillis,
            maxWeight = settings.progressMaxBytes,
            weigh = { it.retainedWeightBytes() },
            partitionOf = StudentKey::authorizationScope,
        )
    private val studentDisplays =
        cache<StudentDisplayKey, StudentDisplay>(
            "student_display",
            settings.rosterFreshMillis,
            settings.rosterMaxAgeMillis,
            maxWeight = settings.studentDisplayMaxBytes,
            weigh = { it.retainedWeightBytes() },
            partitionOf = StudentDisplayKey::authorizationScope,
        )
    private val missingStudents =
        ExpiringSet<StudentDisplayKey>(
            ttlMillis = settings.missingStudentMillis,
            maximumSize = settings.maxEntriesPerKind,
            elapsedMillis = clock.elapsedMillis,
            partitionsOf = { key -> listOf(key.authorizationScope) },
        )
    private val rosterObservationScopes =
        ConcurrentHashMap<AuthorizationScopeId, MutableSet<RosterKey>>()
    private val rosterObservations: Cache<RosterKey, AtomicLong> =
        Caffeine
            .newBuilder()
            .maximumSize(settings.maxEntriesPerKind.toLong())
            .expireAfterAccess(Duration.ofMillis(settings.rosterMaxAgeMillis))
            .ticker(Ticker { TimeUnit.MILLISECONDS.toNanos(clock.elapsedMillis()) })
            .executor(DIRECT_EXECUTOR)
            .removalListener { key: RosterKey?, _: AtomicLong?, _ ->
                if (key != null) untrackRosterObservation(key)
            }.build()

    internal val rosterObservationCount: Long
        get() {
            rosterObservations.cleanUp()
            return rosterObservations.estimatedSize()
        }

    internal val primaryCacheEntryCounts: List<Long>
        get() =
            listOf(
                studentPoints.residentCount,
                pointsSummaries.residentCount,
                studentsByCourse.residentCount,
            )

    suspend fun students(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
        load: suspend () -> List<StudentView>,
    ): CachedValue<List<StudentView>> =
        studentsByCourse
            .get(RosterKey(courseId, courseRevision, authorizationScope)) {
                load().toRoster()
            }.let {
                CachedValue(it.value.students, it.fetchedAtMillis, it.freshness, it.refreshing, it.disposition)
            }

    suspend fun studentPage(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
        afterStudentId: Long?,
        limit: Int,
        load: suspend () -> List<StudentView>,
    ): List<StudentView> {
        require(limit > 0)
        val ordered =
            studentsByCourse
                .get(
                    RosterKey(courseId, courseRevision, authorizationScope),
                ) {
                    load().toRoster()
                }.value
                .byAscendingId
        val start =
            afterStudentId?.let { after ->
                val found = ordered.binarySearchBy(after, selector = StudentView::id)
                if (found >= 0) found + 1 else -found - 1
            } ?: 0
        return ordered.subList(start.coerceAtMost(ordered.size), minOf(start + limit, ordered.size))
    }

    suspend fun points(
        courseId: Long,
        courseRevision: Long,
        studentId: String,
        authorizationScope: AuthorizationScopeId,
        load: suspend () -> CoursePoints,
    ): CachedValue<CoursePoints> = studentPoints.get(StudentKey(courseId, courseRevision, studentId, authorizationScope), load)

    suspend fun pointsSummary(
        courseId: Long,
        courseRevision: Long,
        studentId: String,
        authorizationScope: AuthorizationScopeId,
        load: suspend () -> StudentPointsSummary,
    ): CachedValue<StudentPointsSummary> = pointsSummaries.get(StudentKey(courseId, courseRevision, studentId, authorizationScope), load)

    fun setStudents(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
        students: List<StudentView>,
    ) {
        studentsByCourse.put(RosterKey(courseId, courseRevision, authorizationScope), students.toRoster())
    }

    fun getStudents(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
    ): List<StudentView>? = studentsByCourse.peek(RosterKey(courseId, courseRevision, authorizationScope))?.value?.students

    fun getStudentsById(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
        refresh: suspend () -> List<StudentView>,
    ): Map<Long, StudentView>? {
        val key = RosterKey(courseId, courseRevision, authorizationScope)
        val cached = studentsByCourse.peek(key) ?: return null
        if (cached.freshness == CacheFreshness.STALE) {
            refreshStudents(courseId, courseRevision, authorizationScope, refresh)
        }
        return cached.value.byId
    }

    fun rosterObservation(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
    ): Long = rosterObservation(RosterKey(courseId, courseRevision, authorizationScope)).get()

    fun getStudentDisplay(
        courseId: Long,
        courseRevision: Long,
        studentId: Long,
        authorizationScope: AuthorizationScopeId,
    ): StudentView? =
        studentDisplays
            .peek(StudentDisplayKey(courseId, courseRevision, studentId, authorizationScope))
            ?.value
            ?.toStudentView()

    fun isMissingStudent(
        courseId: Long,
        courseRevision: Long,
        studentId: Long,
        authorizationScope: AuthorizationScopeId,
    ): Boolean {
        val key = StudentDisplayKey(courseId, courseRevision, studentId, authorizationScope)
        return missingStudents.contains(key)
    }

    fun storeStudentDisplays(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
        observation: Long,
        requestedIds: Set<Long>,
        students: List<StudentView>,
    ) {
        val rosterKey = RosterKey(courseId, courseRevision, authorizationScope)
        if (rosterObservations.getIfPresent(rosterKey)?.get() != observation) return
        val found = students.associateBy(StudentView::id)
        requestedIds.forEach { studentId ->
            val key = StudentDisplayKey(courseId, courseRevision, studentId, authorizationScope)
            val student = found[studentId]
            if (student == null) {
                missingStudents.add(key)
            } else {
                missingStudents.remove(key)
                studentDisplays.put(key, student.toStudentDisplay())
            }
        }
    }

    fun refreshStudents(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
        load: suspend () -> List<StudentView>,
    ): Boolean =
        studentsByCourse.refresh(RosterKey(courseId, courseRevision, authorizationScope)) {
            load().toRoster()
        }

    fun searchWithin(
        students: List<StudentView>,
        query: String,
        afterStudentId: Long?,
        limit: Int = 50,
    ): List<StudentView> {
        val normalized = query.trim().lowercase()
        return students
            .asSequence()
            .filter { afterStudentId == null || it.id > afterStudentId }
            .filter { student ->
                normalized.isEmpty() ||
                    student.fullName?.lowercase()?.contains(normalized) == true ||
                    student.studentId?.lowercase()?.contains(normalized) == true
            }.take(limit)
            .toList()
    }

    fun clearCourse(courseId: Long) {
        studentPoints.invalidateWhere { it.courseId == courseId }
        pointsSummaries.invalidateWhere { it.courseId == courseId }
        studentsByCourse.invalidateWhere { it.courseId == courseId }
        studentDisplays.invalidateWhere { it.courseId == courseId }
        missingStudents.removeWhere { it.courseId == courseId }
        rosterObservations.invalidateAll(rosterObservations.asMap().keys.filter { it.courseId == courseId })
    }

    fun clearAuthorizationScope(authorizationScope: AuthorizationScopeId) {
        studentPoints.invalidatePartition(authorizationScope)
        pointsSummaries.invalidatePartition(authorizationScope)
        studentsByCourse.invalidatePartition(authorizationScope)
        studentDisplays.invalidatePartition(authorizationScope)
        missingStudents.removePartition(authorizationScope)
        val observationKeys = rosterObservationScopes.remove(authorizationScope)?.toSet().orEmpty()
        rosterObservations.invalidateAll(observationKeys)
    }

    fun clearStudentProgress(
        courseId: Long,
        studentIds: Collection<Long>,
    ) {
        val ids = studentIds.mapTo(mutableSetOf(), Long::toString)
        studentPoints.invalidateWhere { it.courseId == courseId && it.studentId in ids }
        pointsSummaries.invalidateWhere { it.courseId == courseId && it.studentId in ids }
    }

    override fun close() {
        studentPoints.close()
        pointsSummaries.close()
        studentsByCourse.close()
        studentDisplays.close()
        missingStudents.clear()
        rosterObservations.invalidateAll()
        rosterObservationScopes.clear()
    }

    private fun beginRosterInstallation(
        courseId: Long,
        courseRevision: Long,
        authorizationScope: AuthorizationScopeId,
    ) {
        val rosterKey = RosterKey(courseId, courseRevision, authorizationScope)
        rosterObservation(rosterKey).incrementAndGet()
        studentDisplays.invalidateWhere {
            it.courseId == courseId &&
                it.courseRevision == courseRevision &&
                it.authorizationScope == authorizationScope
        }
        missingStudents.removeWhere {
            it.courseId == courseId &&
                it.courseRevision == courseRevision &&
                it.authorizationScope == authorizationScope
        }
    }

    private fun <K : Any, V : Any> cache(
        name: String,
        freshMillis: Long,
        maxAgeMillis: Long,
        maxWeight: Long = Long.MAX_VALUE,
        weigh: (V) -> Long = { 1L },
        onInstalled: (K, V) -> Unit = { _, _ -> },
        partitionOf: ((K) -> Any)? = null,
    ) = StaleWhileRevalidateCache<K, V>(
        policy =
            StaleCachePolicy(
                freshForMillis = freshMillis,
                maxAgeMillis = maxAgeMillis,
                maxEntries = settings.maxEntriesPerKind,
                maxWeight = maxWeight,
                weigh = weigh,
            ),
        runtime =
            StaleCacheRuntime(
                clock = clock,
                events = CacheEventListener { event -> cacheEvents(name, event) },
                queueDepthChanged = { depth -> cacheQueueDepth(name, depth) },
                sharedRefreshQueue = refreshQueue,
            ),
        onInstalled = onInstalled,
        partitionOf = partitionOf,
    )

    /** Roster loaders validate through [projectStudentRoster] before the roster reaches the store. */
    private fun List<StudentView>.toRoster(): StudentRoster {
        val ordered = sortedBy(StudentView::id)
        return StudentRoster(
            students = ordered,
            byId = ordered.associateBy(StudentView::id),
            byAscendingId = ordered,
        )
    }

    private fun StudentRoster.retainedWeightBytes(): Long =
        students.retainedRosterWeightBytes() +
            students.size * 56L

    private fun StudentDisplay.retainedWeightBytes(): Long =
        96L +
            username.retainedUtf8Bytes() +
            fullName.retainedUtf8Bytes() +
            participantPageUrl.retainedUtf8Bytes() +
            tagSlugs.sumOf { 40L + it.encodeToByteArray().size }

    private fun StudentView.toStudentDisplay(): StudentDisplay = StudentDisplay(id, username, fullName, tagSlugs, participantPageUrl)

    private fun StudentDisplay.toStudentView(): StudentView =
        StudentView(
            id = id,
            username = username,
            fullName = fullName,
            email = null,
            studentId = null,
            tagSlugs = tagSlugs,
            participantPageUrl = participantPageUrl,
        )

    private fun String?.retainedUtf8Bytes(): Long = this?.encodeToByteArray()?.size?.toLong() ?: 0L

    private fun rosterObservation(key: RosterKey): AtomicLong {
        rosterObservationScopes
            .computeIfAbsent(key.authorizationScope) { ConcurrentHashMap.newKeySet() }
            .add(key)
        return rosterObservations.get(key) { AtomicLong() }
    }

    private fun untrackRosterObservation(key: RosterKey) {
        rosterObservationScopes[key.authorizationScope]?.let { keys ->
            keys.remove(key)
            if (keys.isEmpty()) rosterObservationScopes.remove(key.authorizationScope, keys)
        }
    }

    private fun CoursePoints.retainedWeightBytes(): Long {
        var bytes = 128L
        pointsPerAssignment.forEach { (_, assignment) ->
            bytes += 96L
            assignment.submissions.forEach { submission ->
                bytes += 64L + submission.submittedAt.encodeToByteArray().size
            }
        }
        bytes += pointsPerWeek.size * 48L
        return bytes
    }

    private fun StudentPointsSummary.retainedWeightBytes(): Long =
        96L +
            difficulties.sumOf { difficulty ->
                64L + difficulty.difficulty.encodeToByteArray().size
            }

    private companion object {
        val DIRECT_EXECUTOR = Executor(Runnable::run)
    }
}
