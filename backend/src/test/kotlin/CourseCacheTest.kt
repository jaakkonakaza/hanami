package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.courses.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseCacheTest {
    @Test
    fun `course store uses its injected clock for cached progress`() =
        runBlocking {
            var now = 0L
            var loads = 0
            val store =
                CourseStore(
                    settings =
                        CourseStoreSettings(
                            rosterFreshMillis = 5,
                            rosterMaxAgeMillis = 10,
                            progressFreshMillis = 5,
                            progressMaxAgeMillis = 10,
                        ),
                    clock = StaleCacheClock({ now }, { now }),
                )

            suspend fun cachedPoints() =
                store.points(1, "student", "scope") {
                    loads += 1
                    CoursePoints(emptyMap(), emptyMap())
                }

            cachedPoints()
            now = 4
            cachedPoints()
            assertEquals(1, loads)

            now = 10
            cachedPoints()
            assertEquals(2, loads)
        }

    @Test
    fun `progress caches isolate authorization scopes`() =
        runBlocking {
            val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
            val studentPoints = CoursePoints(emptyMap(), mapOf(1L to WeekPoints(1, 10)))
            val staffPoints = CoursePoints(emptyMap(), mapOf(1L to WeekPoints(2, 10)))
            val studentSummary = StudentPointsSummary(1, 10, emptyList())
            val staffSummary = StudentPointsSummary(2, 10, emptyList())

            store.points(1, "12", "student-scope") { studentPoints }
            store.points(1, "12", "staff-scope") { staffPoints }
            store.pointsSummary(1, "12", "student-scope") { studentSummary }
            store.pointsSummary(1, "12", "staff-scope") { staffSummary }

            assertEquals(studentPoints, store.points(1, "12", "student-scope") { error("points must stay cached") }.value)
            assertEquals(staffPoints, store.points(1, "12", "staff-scope") { error("points must stay cached") }.value)
            assertEquals(studentSummary, store.pointsSummary(1, "12", "student-scope") { error("summary must stay cached") }.value)
            assertEquals(staffSummary, store.pointsSummary(1, "12", "staff-scope") { error("summary must stay cached") }.value)

            store.close()
        }

    @Test
    fun `progress larger than the cache byte budget is not retained`() =
        runBlocking {
            val store = CourseStore(settings = CourseStoreSettings(progressMaxBytes = 1))
            var pointsLoads = 0
            var summaryLoads = 0

            repeat(2) {
                store.points(1, "12", "scope") {
                    pointsLoads += 1
                    CoursePoints(emptyMap(), emptyMap())
                }
                store.pointsSummary(1, "12", "scope") {
                    summaryLoads += 1
                    StudentPointsSummary(0, 0, emptyList())
                }
            }

            assertEquals(2, pointsLoads)
            assertEquals(2, summaryLoads)
            store.close()
        }

    @Test
    fun `roster larger than the cache byte budget is not retained`() =
        runBlocking {
            val store = CourseStore(settings = CourseStoreSettings(rosterMaxBytes = 1))
            var loads = 0

            repeat(2) {
                store.students(1, "scope") {
                    loads += 1
                    listOf(StudentView(12, "student", "Student", null, "12"))
                }
            }

            assertEquals(2, loads)
            store.close()
        }

    @Test
    fun `student rosters isolate authorization scopes`() {
        val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
        val firstRoster = listOf(StudentView(12, "first", "First", null, "12"))
        val secondRoster = listOf(StudentView(13, "second", "Second", null, "13"))

        store.setStudents(1, "first-scope", firstRoster)
        store.setStudents(1, "second-scope", secondRoster)

        assertEquals(firstRoster, store.getStudents(1, "first-scope"))
        assertEquals(secondRoster, store.getStudents(1, "second-scope"))

        store.close()
    }

    @Test
    fun `student roster expires at its maximum age`() =
        runBlocking {
            var now = 0L
            val store =
                CourseStore(
                    settings =
                        CourseStoreSettings(
                            rosterFreshMillis = 5,
                            rosterMaxAgeMillis = 10,
                            progressFreshMillis = 5,
                            progressMaxAgeMillis = 10,
                        ),
                    clock = StaleCacheClock({ now }, { now }),
                )
            store.setStudents(1, "scope", listOf(StudentView(1, null, null, null, "student")))

            now = 9
            assertNotNull(store.getStudents(1, "scope"))
            now = 10
            assertNull(store.getStudents(1, "scope"))
        }

    @Test
    fun `course store bounds each cache`() =
        runBlocking {
            var pointsLoads = 0
            var summaryLoads = 0
            var rosterLoads = 0
            val store =
                CourseStore(
                    settings =
                        CourseStoreSettings(
                            rosterFreshMillis = 100,
                            rosterMaxAgeMillis = 100,
                            progressFreshMillis = 100,
                            progressMaxAgeMillis = 100,
                            maxEntriesPerKind = 2,
                        ),
                    clock = StaleCacheClock({ 0 }, { 0 }),
                )

            suspend fun touch(courseId: Long) {
                val studentId = "student-$courseId"
                store.points(courseId, studentId, "scope") {
                    pointsLoads += 1
                    CoursePoints(emptyMap(), emptyMap())
                }
                store.pointsSummary(courseId, studentId, "scope") {
                    summaryLoads += 1
                    StudentPointsSummary(0, 0, emptyList())
                }
                store.students(courseId, "scope") {
                    rosterLoads += 1
                    listOf(StudentView(courseId, null, null, null, studentId))
                }
            }
            (1L..3L).forEach { touch(it) }

            (3L downTo 2L).forEach { touch(it) }
            assertTrue(pointsLoads >= 4)
            assertTrue(summaryLoads >= 4)
            assertTrue(rosterLoads >= 4)
            assertTrue(store.primaryCacheEntryCounts.all { it <= 2 })
        }

    @Test
    fun `clearing a course removes every owned value without touching another course`(): Unit =
        runBlocking {
            val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
            val reloads = mutableListOf<String>()
            for (courseId in 1L..2L) {
                val studentId = "student-$courseId"
                store.points(courseId, studentId, "scope") { CoursePoints(emptyMap(), emptyMap()) }
                store.pointsSummary(courseId, studentId, "scope") { StudentPointsSummary(0, 0, emptyList()) }
                store.setStudents(
                    courseId,
                    "scope",
                    listOf(StudentView(courseId, null, null, null, studentId)),
                )
            }

            store.clearCourse(1)

            store.points(1, "student-1", "scope") {
                reloads += "points-1"
                CoursePoints(emptyMap(), emptyMap())
            }
            store.pointsSummary(1, "student-1", "scope") {
                reloads += "summary-1"
                StudentPointsSummary(0, 0, emptyList())
            }
            assertNull(store.getStudents(1, "scope"))
            store.points(2, "student-2", "scope") { error("course 2 points must stay cached") }
            store.pointsSummary(2, "student-2", "scope") { error("course 2 summary must stay cached") }
            assertNotNull(store.getStudents(2, "scope"))
            assertEquals(listOf("points-1", "summary-1"), reloads)
        }

    @Test
    fun `clearing student progress keeps other students and the roster`(): Unit =
        runBlocking {
            val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
            val reloads = mutableListOf<String>()
            for (studentId in listOf("1", "2")) {
                store.points(7, studentId, "scope") { CoursePoints(emptyMap(), emptyMap()) }
                store.pointsSummary(7, studentId, "scope") { StudentPointsSummary(0, 0, emptyList()) }
            }
            store.setStudents(7, "scope", listOf(StudentView(1, null, null, null, "1")))

            store.clearStudentProgress(7, listOf(1))

            store.points(7, "1", "scope") {
                reloads += "points-1"
                CoursePoints(emptyMap(), emptyMap())
            }
            store.pointsSummary(7, "1", "scope") {
                reloads += "summary-1"
                StudentPointsSummary(0, 0, emptyList())
            }
            store.points(7, "2", "scope") { error("student 2 points must stay cached") }
            store.pointsSummary(7, "2", "scope") { error("student 2 summary must stay cached") }
            assertNotNull(store.getStudents(7, "scope"))
            assertEquals(listOf("points-1", "summary-1"), reloads)
        }

    @Test
    fun `enrollment checks bypass both positive and negative roster cache entries`() =
        runBlocking {
            val removed = StudentView(12, "removed", "Removed", "removed@example.invalid", "12")
            val added = StudentView(13, "added", "Added", "added@example.invalid", "13")
            val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
            store.setStudents(1, "scope", listOf(removed))
            val requestedIds = mutableListOf<Set<Long>>()
            val source =
                courseSource(
                    studentsByIds = { _, ids, _ ->
                        requestedIds += ids
                        listOf(added).filter { it.id in ids }
                    },
                ) { _, _ -> error("course lookup is not used") }
            val availability =
                availabilityCache(
                    freshForMillis = 100,
                    maxAgeMillis = 100,
                    failureTtlMillis = 10,
                )
            val service = CourseService(source, store, availability)
            val request = teacherRequest(CourseEntry(testCourseConfiguration(), 1))

            assertNull(service.verifyCurrentEnrollment(request, removed.id))
            assertEquals(added, service.verifyCurrentEnrollment(request, added.id))
            assertEquals(listOf(setOf(removed.id), setOf(added.id)), requestedIds)

            service.close()
            availability.close()
        }

    @Test
    fun `bounded roster lookups hide tags outside the request scope`() =
        runBlocking {
            val entry =
                CourseEntry(
                    testCourseConfiguration().copy(visibleTagSlugs = listOf("en")),
                    1,
                )
            val request = teacherRequest(entry).copy(role = fi.aalto.cs.hanami.auth.Role.ASSISTANT)
            val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
            val availability =
                availabilityCache(
                    freshForMillis = 100,
                    maxAgeMillis = 100,
                    failureTtlMillis = 10,
                )
            val service =
                CourseService(
                    courseSource { _, _ -> error("course lookup is not used") },
                    store,
                    availability,
                )
            store.setStudents(
                request.entry.id,
                request.token,
                listOf(
                    StudentView(
                        id = 12,
                        username = "student",
                        fullName = "Student",
                        email = "student@example.invalid",
                        studentId = "12",
                        tagSlugs = listOf("en", "private"),
                    ),
                ),
            )

            assertEquals(listOf("en"), service.resolveStudentDisplay(request, setOf(12)).getValue(12).tagSlugs)

            service.close()
            availability.close()
        }

    @Test
    fun `failed bounded lookup preserves students already resolved from the roster`() =
        runBlocking {
            val cached = StudentView(12, "cached", "Cached", null, "12", listOf("en", "private"))
            val store = CourseStore(clock = StaleCacheClock({ 0 }, { 0 }))
            val source =
                courseSource(
                    studentsByIds = { _, _, _ -> throw IOException("unavailable") },
                ) { _, _ -> error("course lookup is not used") }
            val availability = availabilityCache(100, 100, 10)
            val service = CourseService(source, store, availability)
            val request =
                teacherRequest(
                    CourseEntry(testCourseConfiguration().copy(visibleTagSlugs = listOf("en")), 1),
                ).copy(role = fi.aalto.cs.hanami.auth.Role.ASSISTANT)
            store.setStudents(request.entry.id, request.token, listOf(cached))

            val error =
                assertFailsWith<StudentDisplayLookupException> {
                    service.resolveStudentDisplay(request, setOf(cached.id, 13))
                }

            assertEquals(cached.copy(tagSlugs = listOf("en")), error.resolved[cached.id])
            service.close()
            availability.close()
        }

    @Test
    fun `student added after a warm roster is returned immediately and refreshes the roster`() =
        runBlocking {
            val original = StudentView(12, "original", "Original", null, "12")
            val added = StudentView(13, "added", "Added", null, "13")
            val rosterLoads = AtomicInteger()
            val rosterRefreshed = CompletableDeferred<Unit>()
            var currentRoster = listOf(original)
            val source =
                courseSource(
                    students = { _, _ ->
                        if (rosterLoads.incrementAndGet() == 2) rosterRefreshed.complete(Unit)
                        currentRoster
                    },
                    studentsByIds = { _, ids, _ -> listOf(added).filter { it.id in ids } },
                ) { _, _ -> error("course lookup is not used") }
            val availability = availabilityCache(100, 100, 10)
            val service = CourseService(source, CourseStore(), availability)
            val request = teacherRequest(CourseEntry(testCourseConfiguration(), 1))

            assertEquals(listOf(original), service.students(request))
            currentRoster = listOf(original, added)
            assertEquals(added, service.resolveStudentDisplay(request, setOf(added.id))[added.id])
            withTimeout(1_000) { rosterRefreshed.await() }
            assertEquals(2, rosterLoads.get())

            service.close()
            availability.close()
        }

    @Test
    fun `confirmed absent student does not refresh a warm roster`() =
        runBlocking {
            val original = StudentView(12, "original", "Original", null, "12")
            val rosterLoads = AtomicInteger()
            val boundedLoads = AtomicInteger()
            val source =
                courseSource(
                    students = { _, _ ->
                        rosterLoads.incrementAndGet()
                        listOf(original)
                    },
                    studentsByIds = { _, _, _ ->
                        boundedLoads.incrementAndGet()
                        emptyList()
                    },
                ) { _, _ -> error("course lookup is not used") }
            val availability = availabilityCache(100, 100, 10)
            val service = CourseService(source, CourseStore(), availability)
            val request = teacherRequest(CourseEntry(testCourseConfiguration(), 1))

            service.students(request)
            assertTrue(service.resolveStudentDisplay(request, setOf(13)).isEmpty())
            assertTrue(service.resolveStudentDisplay(request, setOf(13)).isEmpty())

            assertEquals(1, rosterLoads.get())
            assertEquals(1, boundedLoads.get())
            service.close()
            availability.close()
        }

    @Test
    fun `roster observation state is bounded independently of token churn`() {
        val store =
            CourseStore(
                settings = CourseStoreSettings(maxEntriesPerKind = 2),
                clock = StaleCacheClock({ 0 }, { 0 }),
            )

        repeat(20) { index ->
            store.rosterObservation(
                courseId = 1,
                courseRevision = 1,
                authorizationScope = AuthorizationScopeId.fromToken("token-$index"),
            )
        }

        assertTrue(store.rosterObservationCount <= 2)
        store.close()
    }

    @Test
    fun `cold bounded student lookup does not load the full roster`() =
        runBlocking {
            val student = StudentView(13, "student", "Student", null, "13")
            val boundedLoads = AtomicInteger()
            val source =
                courseSource(
                    students = { _, _ -> error("full roster must remain cold") },
                    studentsByIds = { _, ids, _ ->
                        boundedLoads.incrementAndGet()
                        listOf(student).filter { it.id in ids }
                    },
                ) { _, _ -> error("course lookup is not used") }
            val availability = availabilityCache(100, 100, 10)
            val service = CourseService(source, CourseStore(), availability)
            val request = teacherRequest(CourseEntry(testCourseConfiguration(), 1))

            assertEquals(student, service.resolveStudentDisplay(request, setOf(student.id))[student.id])
            assertEquals(
                student.copy(studentId = null),
                service.resolveStudentDisplay(request, setOf(student.id))[student.id],
            )
            assertEquals(1, boundedLoads.get())

            service.close()
            availability.close()
        }

    @Test
    fun `progress summaries cannot populate another token's cache`() =
        runBlocking {
            val requests = mutableMapOf<String, Int>()
            val source =
                courseSource(
                    studentPointsSummary = { _, _, token ->
                        requests[token] = requests.getOrDefault(token, 0) + 1
                        StudentPointsSummary(
                            points = if (token == "staff-token") 10 else 4,
                            maxPoints = 10,
                            difficulties = emptyList(),
                        )
                    },
                ) { _, _ -> error("course lookup is not used") }
            val availability =
                availabilityCache(
                    freshForMillis = 100,
                    maxAgeMillis = 100,
                    failureTtlMillis = 10,
                )
            val service = CourseService(source, CourseStore(clock = StaleCacheClock({ 0 }, { 0 })), availability)
            val entry = CourseEntry(testCourseConfiguration(), 1)
            val studentRequest = teacherRequest(entry, token = "student-token")
            val staffRequest = teacherRequest(entry, token = "staff-token")

            assertEquals(4, service.studentPointsSummary(studentRequest, "12").points)
            assertEquals(10, service.studentPointsSummary(staffRequest, "12").points)
            assertEquals(4, service.studentPointsSummary(studentRequest, "12").points)
            assertEquals(10, service.studentPointsSummary(staffRequest, "12").points)
            assertEquals(mapOf("student-token" to 1, "staff-token" to 1), requests)

            service.close()
            availability.close()
        }

    @Test
    fun `availability results are token scoped and coalesced`() =
        runBlocking {
            val calls = mutableMapOf<String, Int>()
            val cache = availabilityCache(freshForMillis = 100, maxAgeMillis = 100, failureTtlMillis = 10)
            val source =
                courseSource { _, token ->
                    calls[token] = calls.getOrDefault(token, 0) + 1
                    if (token == "denied") throw IOException("denied")
                }

            assertEquals(true, cache.available(source, 1, "allowed"))
            assertEquals(false, cache.available(source, 1, "denied"))
            assertEquals(true, cache.available(source, 1, "allowed"))
            assertEquals(mapOf("allowed" to 1, "denied" to 1), calls)

            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val slowSource =
                courseSource { _, _ ->
                    requests.incrementAndGet()
                    started.complete(Unit)
                    release.await()
                }
            val lookups = List(20) { async { cache.available(slowSource, 2, "same-token") } }
            started.await()
            release.complete(Unit)
            lookups.awaitAll()
            assertEquals(1, requests.get())
        }

    @Test
    fun `optimistic availability refreshes a stale result`() =
        runBlocking {
            var now = 0L
            val requests = AtomicInteger()
            val refreshed = CompletableDeferred<Unit>()
            val cache =
                availabilityCache(
                    freshForMillis = 10,
                    maxAgeMillis = 100,
                    failureTtlMillis = 10,
                    nowMillis = { now },
                )
            val source =
                courseSource { _, _ ->
                    if (requests.incrementAndGet() == 2) refreshed.complete(Unit)
                }

            assertEquals(true, cache.available(source, 1, "token"))
            now = 10
            assertEquals(true, cache.cachedOrOptimistic(source, 1, "token"))
            withTimeout(1_000) { refreshed.await() }

            assertEquals(2, requests.get())
            cache.close()
        }

    @Test
    fun `failed availability refresh retains the stale positive result`() =
        runBlocking {
            var now = 0L
            var fail = false
            val requests = AtomicInteger()
            val refreshed = CompletableDeferred<Unit>()
            val cache =
                availabilityCache(
                    freshForMillis = 10,
                    maxAgeMillis = 100,
                    failureTtlMillis = 20,
                    nowMillis = { now },
                )
            val source =
                courseSource { _, _ ->
                    if (requests.incrementAndGet() == 2) refreshed.complete(Unit)
                    if (fail) throw IOException("unavailable")
                }

            assertEquals(true, cache.available(source, 1, "token"))
            now = 10
            fail = true
            assertEquals(true, cache.cachedOrOptimistic(source, 1, "token"))
            withTimeout(1_000) { refreshed.await() }

            assertEquals(true, cache.available(source, 1, "token"))
            cache.close()
        }

    @Test
    fun `availability does not cache invalid credentials as an unavailable course`() =
        runBlocking {
            val requests = AtomicInteger()
            val cache = availabilityCache(freshForMillis = 100, maxAgeMillis = 100, failureTtlMillis = 10)
            val source =
                courseSource { _, _ ->
                    requests.incrementAndGet()
                    throw InvalidTokenException()
                }

            assertFailsWith<InvalidTokenException> { cache.available(source, 1, "expired-token") }
            assertFailsWith<InvalidTokenException> { cache.available(source, 1, "expired-token") }
            assertEquals(2, requests.get(), "invalid credentials must not enter the availability cache")
        }

    @Test
    fun `availability invalidation prevents stale repopulation`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache = availabilityCache(freshForMillis = 100, maxAgeMillis = 100, failureTtlMillis = 10)
            val source =
                courseSource { _, _ ->
                    if (requests.incrementAndGet() == 1) {
                        started.complete(Unit)
                        release.await()
                    }
                }
            val first = async { cache.available(source, 1, "token") }
            started.await()
            cache.invalidate(1)
            release.complete(Unit)
            first.await()

            cache.available(source, 1, "token")

            assertEquals(2, requests.get())
        }

    @Test
    fun `availability invalidation does not discard another course probe`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache = availabilityCache(freshForMillis = 100, maxAgeMillis = 100, failureTtlMillis = 10)
            val source =
                courseSource { courseId, _ ->
                    if (courseId == 2L) {
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                    }
                }

            val first = async { cache.available(source, 2, "token") }
            started.await()
            cache.invalidate(1)
            release.complete(Unit)
            first.await()
            cache.available(source, 2, "token")

            assertEquals(1, requests.get())
        }

    @Test
    fun `cancelling an availability waiter does not cancel the shared probe`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val cache = availabilityCache(freshForMillis = 100, maxAgeMillis = 100, failureTtlMillis = 10)
            val source =
                courseSource { _, _ ->
                    requests.incrementAndGet()
                    started.complete(Unit)
                    release.await()
                }

            val cancelled = launch { cache.available(source, 1, "token") }
            started.await()
            cancelled.cancelAndJoin()
            val remaining = launch { cache.available(source, 1, "token") }
            release.complete(Unit)
            remaining.join()
            cache.available(source, 1, "token")

            assertEquals(1, requests.get())
            cache.close()
        }

    private fun availabilityCache(
        freshForMillis: Long,
        maxAgeMillis: Long,
        failureTtlMillis: Long,
        nowMillis: () -> Long = System::currentTimeMillis,
    ) = CourseAvailabilityCache(
        policy =
            CourseAvailabilityPolicy(
                freshForMillis = freshForMillis,
                maxAgeMillis = maxAgeMillis,
                failureTtlMillis = failureTtlMillis,
            ),
        runtime =
            StaleCacheRuntime(
                clock = StaleCacheClock(elapsedMillis = nowMillis, epochMillis = nowMillis),
            ),
    )

    private fun courseSource(
        students: suspend (CourseEntry, String) -> List<StudentView> = { _, _ -> error("not used") },
        studentsByIds: suspend (CourseEntry, Set<Long>, String) -> List<StudentView> = { _, _, _ ->
            error("not used")
        },
        studentPointsSummary: suspend (Long, String, String) -> StudentPointsSummary = { _, _, _ ->
            error("not used")
        },
        onCourse: suspend (Long, String) -> Unit,
    ): CourseSource =
        object : CourseSource {
            override val webUrl: String = "https://aplus.test"

            override suspend fun course(
                courseId: Long,
                token: String,
            ): ExternalCourse {
                onCourse(courseId, token)
                return ExternalCourse(courseId, "Course", null, null, "$webUrl/course", "", null)
            }

            override suspend fun tags(
                courseId: Long,
                token: String,
            ): List<ExternalCourseTag> = error("not used")

            override suspend fun discoverLtiLoginUrl(courseHtmlUrl: String): String = error("not used")

            override suspend fun students(
                entry: CourseEntry,
                token: String,
            ): List<StudentView> = students(entry, token)

            override suspend fun studentsByIds(
                entry: CourseEntry,
                studentIds: Set<Long>,
                token: String,
            ): List<StudentView> = studentsByIds(entry, studentIds, token)

            override suspend fun studentPoints(
                courseId: Long,
                studentId: String,
                token: String,
            ): CoursePoints = error("not used")

            override suspend fun studentPointsSummary(
                courseId: Long,
                studentId: String,
                token: String,
            ): StudentPointsSummary = studentPointsSummary(courseId, studentId, token)

            override suspend fun courseStructure(
                entry: CourseEntry,
                lang: String,
                token: String,
            ): CourseStructure = error("not used")

            override fun studentBestSnapshot(
                entry: CourseEntry,
                lang: String,
                studentId: String,
                structure: CourseStructure,
                points: CoursePoints,
            ): StudentBestSnapshot = error("not used")

            override fun invalidateCourse(courseId: Long) = Unit
        }
}

private suspend fun CourseStore.students(
    courseId: Long,
    authorizationToken: String,
    load: suspend () -> List<StudentView>,
) = students(courseId, 1, AuthorizationScopeId.fromToken(authorizationToken), load)

private suspend fun CourseStore.points(
    courseId: Long,
    studentId: String,
    authorizationToken: String,
    load: suspend () -> CoursePoints,
) = points(courseId, 1, studentId, AuthorizationScopeId.fromToken(authorizationToken), load)

private suspend fun CourseStore.pointsSummary(
    courseId: Long,
    studentId: String,
    authorizationToken: String,
    load: suspend () -> StudentPointsSummary,
) = pointsSummary(courseId, 1, studentId, AuthorizationScopeId.fromToken(authorizationToken), load)

private fun CourseStore.setStudents(
    courseId: Long,
    authorizationToken: String,
    students: List<StudentView>,
) = setStudents(courseId, 1, AuthorizationScopeId.fromToken(authorizationToken), students)

private fun CourseStore.getStudents(
    courseId: Long,
    authorizationToken: String,
) = getStudents(courseId, 1, AuthorizationScopeId.fromToken(authorizationToken))
