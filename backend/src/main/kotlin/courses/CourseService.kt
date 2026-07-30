package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.auth.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal class StudentDisplayLookupException(
    val resolved: Map<Long, StudentView>,
    cause: Throwable,
) : RuntimeException("A+ student display lookup failed", cause)

/**
 * Serves authorization-scoped course data and owns the process-local course caches.
 *
 * Callers pass a current [AuthorizedCourseRequest] before any student, points, or structure cache
 * can be read. Course invalidation also rejects results from older in-flight loads.
 */
class CourseService internal constructor(
    private val source: CourseSource,
    private val store: CourseStore,
    private val availability: CourseAvailabilityCache,
) : AutoCloseable {
    val aplusWebUrl: String
        get() = source.webUrl

    fun cachedOrOptimisticAvailability(
        courseId: Long,
        token: String,
    ): Boolean = availability.cachedOrOptimistic(source, courseId, token)

    suspend fun students(request: AuthorizedCourseRequest): List<StudentView> = studentsWithFreshness(request).value

    internal fun hasCachedRoster(request: AuthorizedCourseRequest): Boolean =
        store.getStudents(
            request.entry.id,
            request.entry.revision,
            AuthorizationScopeId.fromToken(request.token),
        ) != null

    internal suspend fun studentsPage(
        request: AuthorizedCourseRequest,
        afterStudentId: Long?,
        limit: Int,
    ): List<StudentView> =
        store.studentPage(
            request.entry.id,
            request.entry.revision,
            AuthorizationScopeId.fromToken(request.token),
            afterStudentId,
            limit,
        ) {
            source.students(request.entry, request.token)
        }

    @Suppress("TooGenericExceptionCaught")
    suspend fun resolveStudentDisplay(
        request: AuthorizedCourseRequest,
        studentIds: Set<Long>,
    ): Map<Long, StudentView> {
        require(studentIds.size <= 100) { "student lookup exceeds the bounded page size" }
        if (studentIds.isEmpty()) return emptyMap()
        val entry = request.entry
        val scope = AuthorizationScopeId.fromToken(request.token)
        val roster =
            store.getStudentsById(entry.id, entry.revision, scope) {
                source.students(entry, request.token)
            }
        val resolved = linkedMapOf<Long, StudentView>()
        val unresolved = linkedSetOf<Long>()
        var supplementalOutsideRoster = false
        studentIds.forEach { studentId ->
            val rosterStudent = roster?.get(studentId)
            val cached = rosterStudent ?: store.getStudentDisplay(entry.id, entry.revision, studentId, scope)
            if (cached != null) {
                resolved[studentId] = cached
                if (roster != null && rosterStudent == null) supplementalOutsideRoster = true
            } else if (!store.isMissingStudent(entry.id, entry.revision, studentId, scope)) {
                unresolved += studentId
            }
        }
        var loaded = emptyList<StudentView>()
        if (unresolved.isNotEmpty()) {
            val observation = store.rosterObservation(entry.id, entry.revision, scope)
            loaded =
                try {
                    projectRequestedStudents(
                        source.studentsByIds(entry, unresolved, request.token),
                        unresolved,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    throw StudentDisplayLookupException(resolved.visibleTo(request), error)
                }
            store.storeStudentDisplays(
                entry.id,
                entry.revision,
                scope,
                observation,
                unresolved,
                loaded,
            )
            loaded.forEach { resolved[it.id] = it }
        }
        if (roster != null && (supplementalOutsideRoster || loaded.isNotEmpty())) {
            store.refreshStudents(entry.id, entry.revision, scope) {
                source.students(entry, request.token)
            }
        }
        return resolved.visibleTo(request)
    }

    suspend fun searchStudents(
        request: AuthorizedCourseRequest,
        query: String,
        tags: Set<String>,
        afterStudentId: Long?,
        limit: Int,
    ): StudentsResponse {
        val cached = studentsWithFreshness(request)
        val visible = cached.value.map { it.visibleTo(request.role, request.entry) }
        val pool =
            if (tags.isEmpty()) {
                visible
            } else {
                visible.filter { student -> tags.all(student.tagSlugs::contains) }
            }
        val candidates = store.searchWithin(pool, query, afterStudentId, limit + 1)
        val page = candidates.take(limit)
        return StudentsResponse(
            students = page,
            total = pool.size,
            nextCursor = if (candidates.size > limit) page.last().id.toString() else null,
            fetchedAtMillis = cached.fetchedAtMillis,
            freshness = DataFreshness.valueOf(cached.freshness.name),
            refreshing = cached.refreshing,
            cacheDisposition = cached.disposition.name.lowercase(),
        )
    }

    private suspend fun studentsWithFreshness(request: AuthorizedCourseRequest) =
        store.students(
            request.entry.id,
            request.entry.revision,
            AuthorizationScopeId.fromToken(request.token),
        ) {
            source.students(request.entry, request.token)
        }

    suspend fun student(
        request: AuthorizedCourseRequest,
        studentId: Long,
    ): StudentView? {
        val entry = request.entry
        val scope = AuthorizationScopeId.fromToken(request.token)
        return store
            .getStudentsById(entry.id, entry.revision, scope) {
                source.students(entry, request.token)
            }?.get(studentId)
            ?.visibleTo(request.role, entry)
            ?: verifyCurrentEnrollment(request, studentId)
    }

    suspend fun verifyCurrentEnrollment(
        request: AuthorizedCourseRequest,
        studentId: Long,
    ): StudentView? =
        projectRequestedStudents(
            source.studentsByIds(request.entry, setOf(studentId), request.token),
            setOf(studentId),
        ).firstOrNull { it.id == studentId }
            ?.visibleTo(request.role, request.entry)

    fun visibleTags(request: AuthorizedCourseRequest): List<CourseTag> =
        if (request.role >= Role.TEACHER) {
            request.entry.tags
        } else {
            request.entry.tags.filter { it.slug in request.entry.visibleTagSlugs }
        }

    suspend fun studentPointsSummary(
        request: AuthorizedCourseRequest,
        studentId: String,
    ): StudentPointsSummary =
        store
            .pointsSummary(
                request.entry.id,
                request.entry.revision,
                studentId,
                AuthorizationScopeId.fromToken(request.token),
            ) {
                source.studentPointsSummary(request.entry.id, studentId, request.token)
            }.value

    suspend fun snapshot(
        request: AuthorizedCourseRequest,
        lang: String,
    ): CourseSnapshot = structure(request, lang).snapshot

    suspend fun ownsExercise(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): Boolean = exercise(request, exerciseId) != null

    suspend fun exercise(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): CourseExerciseSource? =
        structure(request, request.entry.languages.first())
            .sourceWeeks
            .flatMap { it.exercises }
            .firstOrNull { it.id == exerciseId }

    suspend fun requireExercise(
        request: AuthorizedCourseRequest,
        exerciseId: Long,
    ): CourseExerciseSource =
        exercise(request, exerciseId)
            ?: throw UnknownCourseExerciseException(request.entry.id, exerciseId)

    private suspend fun structure(
        request: AuthorizedCourseRequest,
        lang: String,
    ): CourseStructure = source.courseStructure(request.entry, lang, request.token)

    suspend fun studentBest(
        request: AuthorizedCourseRequest,
        lang: String,
        studentId: String,
    ): StudentBestSnapshot =
        coroutineScope {
            val structure = async { structure(request, lang) }
            val points = async { loadStudentPoints(request, studentId) }
            val loadedStructure = structure.await()
            val loadedPoints = points.await()
            source
                .studentBestSnapshot(
                    request.entry,
                    lang,
                    studentId,
                    loadedStructure,
                    loadedPoints.value,
                ).copy(
                    fetchedAtMillis = minOf(loadedStructure.snapshot.fetchedAtMillis, loadedPoints.fetchedAtMillis),
                    freshness =
                        if (loadedStructure.snapshot.freshness == DataFreshness.STALE ||
                            loadedPoints.freshness.name == DataFreshness.STALE.name
                        ) {
                            DataFreshness.STALE
                        } else {
                            DataFreshness.FRESH
                        },
                    refreshing = loadedStructure.snapshot.refreshing || loadedPoints.refreshing,
                    cacheDisposition =
                        when {
                            loadedStructure.snapshot.cacheDisposition == "miss" ||
                                loadedPoints.disposition.name.lowercase() == "miss" -> "miss"

                            loadedStructure.snapshot.cacheDisposition == "stale" ||
                                loadedPoints.disposition.name.lowercase() == "stale" -> "stale"

                            else -> "hit"
                        },
                )
        }

    private suspend fun loadStudentPoints(
        request: AuthorizedCourseRequest,
        studentId: String,
    ) = store
        .points(
            request.entry.id,
            request.entry.revision,
            studentId,
            AuthorizationScopeId.fromToken(request.token),
        ) {
            source.studentPoints(request.entry.id, studentId, request.token)
        }

    fun invalidate(courseId: Long) {
        store.clearCourse(courseId)
        source.invalidateCourse(courseId)
    }

    internal fun invalidateAuthorizationScope(scope: AuthorizationScopeId) {
        store.clearAuthorizationScope(scope)
    }

    fun invalidateStudentProgress(
        courseId: Long,
        studentIds: Collection<Long>,
    ) = store.clearStudentProgress(courseId, studentIds)

    override fun close() {
        store.close()
    }
}

private fun Map<Long, StudentView>.visibleTo(request: AuthorizedCourseRequest): Map<Long, StudentView> = mapValues { (_, student) -> student.visibleTo(request.role, request.entry) }

internal fun StudentView.visibleTo(
    role: Role,
    entry: CourseEntry,
): StudentView {
    val allowed =
        if (role >= Role.TEACHER) {
            entry.tags.mapTo(mutableSetOf()) { it.slug }
        } else {
            entry.visibleTagSlugs.toSet()
        }
    return copy(tagSlugs = tagSlugs.filter { it in allowed })
}
