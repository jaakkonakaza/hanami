package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.aplus.AplusClient
import fi.aalto.cs.hanami.aplus.AplusGateway
import fi.aalto.cs.hanami.aplus.AplusUnauthorizedException
import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.IdentitySource
import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.auth.TokenCacheCapacity
import fi.aalto.cs.hanami.auth.TokenService
import fi.aalto.cs.hanami.auth.TokenServiceRuntime
import fi.aalto.cs.hanami.auth.TokenServiceSettings
import fi.aalto.cs.hanami.auth.UserProfile
import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AuthTest {
    private fun countingAplus(counter: AtomicInteger): AplusClient {
        val engine =
            MockEngine { request ->
                counter.incrementAndGet()
                val token = request.headers[HttpHeaders.Authorization]?.removePrefix("Token ")
                when (token) {
                    TEACHER_TOKEN -> jsonResponse(usersMeBody(10, "teacher", teacher = listOf(1)))
                    ASSISTANT_TOKEN -> jsonResponse(usersMeBody(11, "assistant", assistant = listOf(1), enrolled = listOf(2)))
                    STUDENT_TOKEN -> jsonResponse(usersMeBody(12, "student", enrolled = listOf(1)))
                    else -> jsonResponse("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized)
                }
            }
        return AplusClient("http://aplus.test/api/v2/", engine)
    }

    @Test
    fun `authorization scheme must be an exact Token prefix`() {
        assertEquals(
            TEACHER_TOKEN,
            fi.aalto.cs.hanami.http
                .parseAuthorizationToken("Token $TEACHER_TOKEN"),
        )
        assertNull(
            fi.aalto.cs.hanami.http
                .parseAuthorizationToken("Tokenize $TEACHER_TOKEN"),
        )
        assertNull(
            fi.aalto.cs.hanami.http
                .parseAuthorizationToken("Token"),
        )
        assertNull(
            fi.aalto.cs.hanami.http
                .parseAuthorizationToken("Bearer $TEACHER_TOKEN"),
        )
    }

    @Test
    fun `maps users-me course arrays to roles`() =
        runBlocking {
            val tokens = TokenService(AplusGateway(countingAplus(AtomicInteger())))
            assertEquals(Role.TEACHER, tokens.roleFor(TEACHER_TOKEN, 1))
            assertEquals(Role.ASSISTANT, tokens.roleFor(ASSISTANT_TOKEN, 1))
            assertEquals(Role.STUDENT, tokens.roleFor(STUDENT_TOKEN, 1))
            assertEquals(Role.STUDENT, tokens.roleFor(ASSISTANT_TOKEN, 2))
            assertEquals(Role.NONE, tokens.roleFor(TEACHER_TOKEN, 999))
        }

    @Test
    fun `role ordering gates lower roles`() {
        val comparisons =
            listOf(
                Triple(Role.TEACHER, Role.ASSISTANT, true),
                Triple(Role.ASSISTANT, Role.ASSISTANT, true),
                Triple(Role.STUDENT, Role.ASSISTANT, false),
                Triple(Role.NONE, Role.STUDENT, false),
            )
        comparisons.forEach { (actual, required, allowed) ->
            assertEquals(allowed, actual >= required)
        }
    }

    @Test
    fun `caches identities within the ttl`() =
        runBlocking {
            val counter = AtomicInteger()
            val tokens = TokenService(AplusGateway(countingAplus(counter)))
            repeat(5) { tokens.identify(TEACHER_TOKEN) }
            assertEquals(1, counter.get())
        }

    @Test
    fun `re-fetches after the ttl expires`() =
        runBlocking {
            val counter = AtomicInteger()
            var now = 0L
            val tokens =
                TokenService(
                    AplusGateway(countingAplus(counter)),
                    settings = TokenServiceSettings(freshForMillis = 500, maxAgeMillis = 1_000),
                    runtime = TokenServiceRuntime(clock = StaleCacheClock({ now }, { now })),
                )
            tokens.identify(TEACHER_TOKEN)
            now = 499
            tokens.identify(TEACHER_TOKEN)
            assertEquals(1, counter.get())
            now = 1500
            tokens.identify(TEACHER_TOKEN)
            assertEquals(2, counter.get())
        }

    @Test
    fun `rejected tokens are negative-cached`() =
        runBlocking {
            val counter = AtomicInteger()
            val aplus = countingAplus(counter)
            val tokens = TokenService(AplusGateway(aplus))
            aplus.addUnauthorizedListener(tokens::evict).use {
                assertFailsWith<InvalidTokenException> { tokens.identify("bogus") }
                assertFailsWith<InvalidTokenException> { tokens.identify("bogus") }
                assertEquals(1, counter.get())
            }
        }

    @Test
    fun `distinct tokens do not share cache entries`() =
        runBlocking {
            val counter = AtomicInteger()
            val tokens = TokenService(AplusGateway(countingAplus(counter)))
            assertEquals(Role.TEACHER, tokens.roleFor(TEACHER_TOKEN, 1))
            assertEquals(Role.STUDENT, tokens.roleFor(STUDENT_TOKEN, 1))
            assertEquals(2, counter.get())
        }

    @Test
    fun `identity lookups and completed cache entries stay bounded`() =
        runBlocking {
            val requests = AtomicInteger()
            val release = CompletableDeferred<Unit>()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        requests.incrementAndGet()
                        release.await()
                        return Identity(
                            userId = token.removePrefix("token-").toLong(),
                            username = token,
                            fullName = null,
                            email = null,
                            teacherCourses = emptySet(),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = emptySet(),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens =
                TokenService(
                    source,
                    settings = TokenServiceSettings(capacity = TokenCacheCapacity(maxEntries = 2)),
                )
            val tokenValues = (1L..20L).map { "token-$it" }
            val lookups = tokenValues.map { token -> launch { tokens.identify(token) } }
            while (requests.get() < 2) yield()
            repeat(100) {
                yield()
                assertEquals(2, requests.get(), "only maxEntries upstream lookups may run concurrently")
            }
            release.complete(Unit)
            lookups.joinAll()

            tokenValues.forEach { tokens.identify(it) }

            assertEquals(true, requests.get() > tokenValues.size)
            tokens.close()
        }

    @Test
    fun `eviction during an identity lookup prevents stale cache repopulation`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        requests.incrementAndGet()
                        if (!started.isCompleted) {
                            started.complete(Unit)
                            release.await()
                        }
                        return Identity(
                            userId = 10,
                            username = "teacher",
                            fullName = null,
                            email = null,
                            teacherCourses = setOf(1),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = emptySet(),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens = TokenService(source)
            val first = launch { tokens.identify(TEACHER_TOKEN) }
            started.await()
            tokens.evict(TEACHER_TOKEN)
            release.complete(Unit)
            first.join()

            tokens.identify(TEACHER_TOKEN)

            assertEquals(2, requests.get())
            tokens.close()
        }

    @Test
    fun `lookup after eviction does not join obsolete identity work`() =
        runBlocking {
            val requests = AtomicInteger()
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        val request = requests.incrementAndGet()
                        if (request == 1) {
                            firstStarted.complete(Unit)
                            releaseFirst.await()
                        }
                        return Identity(
                            userId = request.toLong(),
                            username = "teacher-$request",
                            fullName = null,
                            email = null,
                            teacherCourses = setOf(1),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = emptySet(),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens = TokenService(source)
            val first = async { tokens.identify(TEACHER_TOKEN) }
            firstStarted.await()

            tokens.evict(TEACHER_TOKEN)
            val second = async { tokens.identify(TEACHER_TOKEN) }

            withTimeout(1_000) {
                while (requests.get() < 2) yield()
            }
            assertEquals(2, second.await().userId)
            releaseFirst.complete(Unit)
            first.await()
            tokens.close()
        }

    @Test
    fun `eviction during a rejected lookup prevents stale negative cache repopulation`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        if (requests.incrementAndGet() == 1) {
                            started.complete(Unit)
                            release.await()
                        }
                        throw InvalidTokenException()
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens = TokenService(source)
            val first = launch { assertFailsWith<InvalidTokenException> { tokens.identify("bogus") } }
            started.await()
            tokens.evict("bogus")
            release.complete(Unit)
            first.join()

            assertFailsWith<InvalidTokenException> { tokens.identify("bogus") }

            assertEquals(2, requests.get())
            tokens.close()
        }

    @Test
    fun `token eviction does not discard another token lookup`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                        return Identity(
                            userId = 12,
                            username = "student",
                            fullName = null,
                            email = null,
                            teacherCourses = emptySet(),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = setOf(1),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens = TokenService(source)
            val first = launch { tokens.identify(STUDENT_TOKEN) }
            started.await()
            tokens.evict(TEACHER_TOKEN)
            release.complete(Unit)
            first.join()

            tokens.identify(STUDENT_TOKEN)

            assertEquals(1, requests.get())
            tokens.close()
        }

    @Test
    fun `same-token lookups coalesce while the upstream permit is occupied`() =
        runBlocking {
            val blockerStarted = CompletableDeferred<Unit>()
            val releaseBlocker = CompletableDeferred<Unit>()
            val targetRequests = AtomicInteger()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        if (token == "blocker") {
                            blockerStarted.complete(Unit)
                            releaseBlocker.await()
                        } else {
                            targetRequests.incrementAndGet()
                        }
                        return Identity(
                            userId = 10,
                            username = token,
                            fullName = null,
                            email = null,
                            teacherCourses = emptySet(),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = emptySet(),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens =
                TokenService(
                    source,
                    settings = TokenServiceSettings(capacity = TokenCacheCapacity(maxInFlight = 1)),
                )
            val blocker = launch { tokens.identify("blocker") }
            blockerStarted.await()
            val first = launch { tokens.identify("target") }
            val second = launch { tokens.identify("target") }
            repeat(100) { yield() }
            releaseBlocker.complete(Unit)
            joinAll(blocker, first, second)

            assertEquals(1, targetRequests.get())
            tokens.close()
        }

    @Test
    fun `eviction invalidates an identity lookup waiting for admission`() =
        runBlocking {
            val blockerStarted = CompletableDeferred<Unit>()
            val releaseBlocker = CompletableDeferred<Unit>()
            val targetRequests = AtomicInteger()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        if (token == "blocker") {
                            blockerStarted.complete(Unit)
                            releaseBlocker.await()
                        } else {
                            targetRequests.incrementAndGet()
                        }
                        return Identity(
                            userId = 10,
                            username = token,
                            fullName = null,
                            email = null,
                            teacherCourses = emptySet(),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = emptySet(),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens =
                TokenService(
                    source,
                    settings = TokenServiceSettings(capacity = TokenCacheCapacity(maxInFlight = 1)),
                )
            val blocker = launch { tokens.identify("blocker") }
            blockerStarted.await()
            val targetQueued = CompletableDeferred<Unit>()
            val target =
                launch {
                    targetQueued.complete(Unit)
                    tokens.identify("target")
                }
            targetQueued.await()
            yield()
            tokens.evict("target")
            releaseBlocker.complete(Unit)
            joinAll(blocker, target)

            tokens.identify("target")

            assertEquals(2, targetRequests.get())
            tokens.close()
        }

    @Test
    fun `a cancelled waiter does not break identity lookup coalescing`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                        return Identity(
                            userId = 10,
                            username = "teacher",
                            fullName = null,
                            email = null,
                            teacherCourses = setOf(1),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = emptySet(),
                        )
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens = TokenService(source)
            val first = launch { tokens.identify(TEACHER_TOKEN) }
            started.await()
            first.cancelAndJoin()

            val second = launch { tokens.identify(TEACHER_TOKEN) }
            release.complete(Unit)
            second.join()

            assertEquals(1, requests.get())
            tokens.close()
        }

    @Test
    fun `an upstream unauthorized response evicts the matching cached identity`() =
        runBlocking {
            val counter = AtomicInteger()
            var revoked = false
            val aplus =
                AplusClient(
                    "http://aplus.test/api/v2/",
                    MockEngine { request ->
                        counter.incrementAndGet()
                        val token = request.headers[HttpHeaders.Authorization]?.removePrefix("Token ")
                        if (token == TEACHER_TOKEN && !revoked) {
                            jsonResponse(usersMeBody(10, "teacher", teacher = listOf(1)))
                        } else {
                            jsonResponse("""{"detail":"Invalid token."}""", HttpStatusCode.Unauthorized)
                        }
                    },
                )
            val tokens = TokenService(AplusGateway(aplus))
            aplus.addUnauthorizedListener(tokens::evict).use {
                tokens.identify(TEACHER_TOKEN)
                assertEquals(1, counter.get())

                revoked = true
                assertFailsWith<AplusUnauthorizedException> {
                    aplus.readText("http://aplus.test/api/v2/anything", 1024, TEACHER_TOKEN)
                }
                assertFailsWith<InvalidTokenException> { tokens.identify(TEACHER_TOKEN) }
                assertEquals(3, counter.get(), "the evicted token must be checked again immediately")
            }
        }
}
