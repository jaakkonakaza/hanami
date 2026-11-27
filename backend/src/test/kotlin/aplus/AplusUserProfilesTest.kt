package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.concurrency.StaleCacheClock
import fi.aalto.cs.hanami.validation.InputValidationException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AplusUserProfilesTest {
    @Test
    fun `profile cache honors TTL`() =
        kotlinx.coroutines.runBlocking {
            var requests = 0
            var now = 0L
            val profiles =
                AplusUserProfiles(
                    aplus = profileClient { requests += 1 },
                    settings = AplusProfileCacheSettings(freshForMillis = 5, maxAgeMillis = 10),
                    runtime = AplusProfileCacheRuntime(clock = StaleCacheClock({ now }, { now })),
                )

            profiles.get(11, "token")
            profiles.get(11, "token")
            assertEquals(1, requests)

            now = 10
            profiles.get(11, "token")
            assertEquals(2, requests)
        }

    @Test
    fun `expired entries are removed before live entries`() =
        kotlinx.coroutines.runBlocking {
            var requests = 0
            var now = 0L
            val profiles =
                AplusUserProfiles(
                    aplus = profileClient { requests += 1 },
                    settings = AplusProfileCacheSettings(freshForMillis = 10, maxAgeMillis = 10, maxEntries = 2),
                    runtime = AplusProfileCacheRuntime(clock = StaleCacheClock({ now }, { now })),
                )

            profiles.get(1, "token")
            now = 5
            profiles.get(2, "token")
            now = 11
            profiles.get(3, "token")
            profiles.get(2, "token")

            assertEquals(3, requests)
        }

    @Test
    fun `profile cache is scoped to the requesting token`() =
        kotlinx.coroutines.runBlocking {
            var requests = 0
            val profiles = AplusUserProfiles(profileClient { requests += 1 })

            profiles.get(11, "teacher-token")
            profiles.get(11, "assistant-token")
            profiles.get(11, "teacher-token")

            assertEquals(2, requests)
        }

    @Test
    fun `coalesces profile fetches without letting a cancelled waiter cancel the lookup`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val profiles =
                AplusUserProfiles(
                    profileClient {
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                    },
                )

            val first = launch { profiles.get(11, "token") }
            started.await()
            first.cancelAndJoin()
            val second = launch { profiles.get(11, "token") }
            release.complete(Unit)
            second.join()

            assertEquals(1, requests.get())
            profiles.close()
        }

    @Test
    fun `clearing profiles during a lookup prevents stale repopulation`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val profiles =
                AplusUserProfiles(
                    profileClient {
                        if (requests.incrementAndGet() == 1) {
                            started.complete(Unit)
                            release.await()
                        }
                    },
                )
            val first = launch { profiles.get(11, "token") }
            started.await()
            profiles.clearToken("token")
            release.complete(Unit)
            first.join()

            profiles.get(11, "token")

            assertEquals(2, requests.get())
            profiles.close()
        }

    @Test
    fun `clearing one token does not discard another token lookup`() =
        runBlocking {
            val requests = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val profiles =
                AplusUserProfiles(
                    profileClient {
                        requests.incrementAndGet()
                        started.complete(Unit)
                        release.await()
                    },
                )
            val first = launch { profiles.get(11, "teacher-token") }
            started.await()
            profiles.clearToken("assistant-token")
            release.complete(Unit)
            first.join()

            profiles.get(11, "teacher-token")

            assertEquals(1, requests.get())
            profiles.close()
        }

    @Test
    fun `same-profile lookups coalesce while the upstream permit is occupied`() =
        runBlocking {
            val requests = AtomicInteger()
            val blockerStarted = CompletableDeferred<Unit>()
            val releaseBlocker = CompletableDeferred<Unit>()
            val profiles =
                AplusUserProfiles(
                    profileClient {
                        if (requests.incrementAndGet() == 1) {
                            blockerStarted.complete(Unit)
                            releaseBlocker.await()
                        }
                    },
                    settings = AplusProfileCacheSettings(maxInFlight = 1),
                )
            val blocker = launch { profiles.get(1, "token") }
            blockerStarted.await()
            val first = launch { profiles.get(2, "token") }
            val second = launch { profiles.get(2, "token") }
            repeat(100) { kotlinx.coroutines.yield() }
            releaseBlocker.complete(Unit)
            blocker.join()
            first.join()
            second.join()

            assertEquals(2, requests.get())
            profiles.close()
        }

    @Test
    fun `overweight profiles are served but not retained`() =
        runBlocking {
            var requests = 0
            val profiles =
                AplusUserProfiles(
                    aplus = profileClient { requests += 1 },
                    settings = AplusProfileCacheSettings(maxBytes = 1),
                )

            profiles.get(11, "token")
            profiles.get(11, "token")

            assertEquals(2, requests)
            profiles.close()
        }

    @Test
    fun `profile projection rejects mismatched ids oversized fields and duplicate course ids`() =
        runBlocking {
            val invalidBodies =
                listOf(
                    """{"id":12,"username":"user","is_external":false}""",
                    """{"id":11,"username":"${"u".repeat(256)}","is_external":false}""",
                    """{"id":11,"username":"user","is_external":false,"staff_courses":[{"id":1},{"id":1}]}""",
                )
            invalidBodies.forEach { body ->
                val profiles = AplusUserProfiles(clientReturning(body))

                assertFailsWith<AplusProjectionException> { profiles.get(11, "token") }
                profiles.close()
            }
        }

    @Test
    fun `exact email search fetches and validates the full by-id profile`() =
        runBlocking {
            val paths = mutableListOf<String>()
            val engine =
                MockEngine { request ->
                    paths += request.url.encodedPath
                    if (request.url.encodedPath
                            .trimEnd('/')
                            .endsWith("/users")
                    ) {
                        respondJson(
                            """{"count":1,"next":null,"previous":null,"results":[{"id":11,"username":"user","is_external":false,"email":"User@Example.invalid"}]}""",
                        )
                    } else {
                        respondJson(
                            """{"id":11,"username":"user","is_external":false,"email":"user@example.invalid","staff_courses":[{"id":1}]}""",
                        )
                    }
                }
            val profiles = AplusUserProfiles(AplusClient("https://aplus.test/api/v2/", engine))

            val profile = profiles.resolveExactEmail("user@example.invalid", "token")

            assertEquals(11, profile.id)
            assertEquals(setOf(1L), profile.staffCourseIds)
            assertEquals(2, paths.size)
            profiles.close()
        }

    @Test
    fun `exact email mismatch against the resolved profile is a validation error`() =
        runBlocking {
            val engine =
                MockEngine { request ->
                    if (request.url.encodedPath
                            .trimEnd('/')
                            .endsWith("/users")
                    ) {
                        respondJson(
                            """{"count":1,"next":null,"previous":null,"results":[{"id":11,"username":"user","is_external":false,"email":"new@example.invalid"}]}""",
                        )
                    } else {
                        respondJson(
                            """{"id":11,"username":"user","is_external":false,"email":"old@example.invalid","staff_courses":[{"id":1}]}""",
                        )
                    }
                }
            val profiles = AplusUserProfiles(AplusClient("https://aplus.test/api/v2/", engine))

            assertFailsWith<InputValidationException> {
                profiles.resolveExactEmail("new@example.invalid", "token")
            }
            profiles.close()
        }

    private fun profileClient(onRequest: suspend () -> Unit): AplusClient {
        val engine =
            MockEngine { request ->
                onRequest()
                val id =
                    request.url.encodedPath
                        .trimEnd('/')
                        .substringAfterLast('/')
                        .toLong()
                respond(
                    content = """{"id":$id,"username":"user$id","is_external":false,"full_name":"User $id","email":"user$id@example.invalid"}""",
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        return AplusClient("https://aplus.test/api/v2/", engine)
    }

    private fun clientReturning(body: String): AplusClient =
        AplusClient(
            "https://aplus.test/api/v2/",
            MockEngine {
                respondJson(body)
            },
        )

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(body: String) =
        respond(
            content = body,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
}
