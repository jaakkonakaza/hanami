package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.persistence.Persistence
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LtiReplayProtectionTest {
    @Test
    fun `concurrent application instances accept a nonce once`() =
        withDatabase("lti-nonce-${UUID.randomUUID()}") { handle ->
            val now = 1_700_000_000_000L
            val services =
                List(2) {
                    LtiReplayProtectionService(
                        LtiNonceRepository(handle.database, handle.dispatcher),
                        cleanupIntervalMillis = Long.MAX_VALUE,
                        clock = { now },
                    )
                }
            val request = ConsumeLtiNonceRequest("consumer", "same-nonce", now / 1_000)

            val results =
                coroutineScope {
                    services
                        .map { service ->
                            async { runCatching { service.consume(request) }.exceptionOrNull() }
                        }.awaitAll()
                }

            assertEquals(1, results.count { it == null })
            assertEquals(1, results.count { it is ReplayedLtiNonceException })
            services.forEach(AutoCloseable::close)
        }

    @Test
    fun `nonce remains consumed after service restart`() =
        withDatabase("lti-nonce-restart-${UUID.randomUUID()}") { handle ->
            val now = 1_700_000_000_000L
            val request = ConsumeLtiNonceRequest("consumer", "restart-nonce", now / 1_000)
            LtiReplayProtectionService(
                LtiNonceRepository(handle.database, handle.dispatcher),
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { it.consume(request) }

            LtiReplayProtectionService(
                LtiNonceRepository(handle.database, handle.dispatcher),
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { restarted ->
                assertFailsWith<ReplayedLtiNonceException> { restarted.consume(request) }
            }
        }

    @Test
    fun `timestamp window is inclusive and overflow safe`() =
        withDatabase("lti-nonce-time-${UUID.randomUUID()}") { handle ->
            val now = 1_700_000_000_000L
            LtiReplayProtectionService(
                LtiNonceRepository(handle.database, handle.dispatcher),
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { service ->
                service.consume(ConsumeLtiNonceRequest("consumer", "past-boundary", (now - 300_000) / 1_000))
                service.consume(ConsumeLtiNonceRequest("consumer", "future-boundary", (now + 300_000) / 1_000))
                assertFailsWith<InvalidLtiNonceException> {
                    service.consume(ConsumeLtiNonceRequest("consumer", "past-outside", (now - 301_000) / 1_000))
                }
                assertFailsWith<InvalidLtiNonceException> {
                    service.consume(ConsumeLtiNonceRequest("consumer", "overflow", Long.MAX_VALUE))
                }
            }
        }

    @Test
    fun `future boundary nonce remains consumed through its replay window`() =
        withDatabase("lti-nonce-future-retention-${UUID.randomUUID()}") { handle ->
            val repository = LtiNonceRepository(handle.database, handle.dispatcher)
            val windowMillis = 300_000L
            var now = 1_700_000_000_000L
            val request = ConsumeLtiNonceRequest("consumer", "future-retention", (now + windowMillis) / 1_000)
            LtiReplayProtectionService(
                repository,
                timestampWindowMillis = windowMillis,
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { service ->
                service.consume(request)

                now += windowMillis * 2
                assertEquals(0, repository.deleteExpired(nowMillis = now, limit = 10))
                assertFailsWith<ReplayedLtiNonceException> { service.consume(request) }

                now += 1
                assertEquals(1, repository.deleteExpired(nowMillis = now, limit = 10))
                assertFailsWith<InvalidLtiNonceException> { service.consume(request) }
            }
        }

    @Test
    fun `nonce retention expiry saturates on overflow`() =
        withDatabase("lti-nonce-expiry-overflow-${UUID.randomUUID()}") { handle ->
            val repository = LtiNonceRepository(handle.database, handle.dispatcher)
            val timestampSeconds = Long.MAX_VALUE / 1_000
            val now = timestampSeconds * 1_000
            val request = ConsumeLtiNonceRequest("consumer", "expiry-overflow", timestampSeconds)
            LtiReplayProtectionService(
                repository,
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { service ->
                service.consume(request)

                assertEquals(0, repository.deleteExpired(nowMillis = Long.MAX_VALUE - 1, limit = 10))
                assertFailsWith<ReplayedLtiNonceException> { service.consume(request) }
            }
        }

    @Test
    fun `nonce identity is stable across timestamps and scoped to the consumer`() =
        withDatabase("lti-nonce-consumer-${UUID.randomUUID()}") { handle ->
            var now = 1_700_000_000_000L
            LtiReplayProtectionService(
                LtiNonceRepository(handle.database, handle.dispatcher),
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { service ->
                service.consume(ConsumeLtiNonceRequest("consumer-a", "nonce", now / 1_000))
                now += 1_000
                assertFailsWith<ReplayedLtiNonceException> {
                    service.consume(ConsumeLtiNonceRequest("consumer-a", "nonce", now / 1_000))
                }
                service.consume(ConsumeLtiNonceRequest("consumer-b", "nonce", now / 1_000))
            }
        }

    @Test
    fun `delimiter placement cannot alias consumer and nonce identities`() =
        withDatabase("lti-nonce-framing-${UUID.randomUUID()}") { handle ->
            val now = 1_700_000_000_000L
            LtiReplayProtectionService(
                LtiNonceRepository(handle.database, handle.dispatcher),
                cleanupIntervalMillis = Long.MAX_VALUE,
                clock = { now },
            ).use { service ->
                val first = ConsumeLtiNonceRequest("a", "b\u0000c", now / 1_000)
                val second = ConsumeLtiNonceRequest("a\u0000b", "c", now / 1_000)

                service.consume(first)
                service.consume(second)
                assertFailsWith<ReplayedLtiNonceException> { service.consume(first) }
                assertFailsWith<ReplayedLtiNonceException> { service.consume(second) }
            }
        }

    @Test
    fun `cleanup deletes only the bounded expired batch`() =
        withDatabase("lti-nonce-cleanup-${UUID.randomUUID()}") { handle ->
            val repository = LtiNonceRepository(handle.database, handle.dispatcher)
            repeat(3) { index -> repository.consume(index.toString().repeat(64), expiresAtMillis = 100) }
            repository.consume("f".repeat(64), expiresAtMillis = 200)

            assertEquals(2, repository.deleteExpired(nowMillis = 100, limit = 2))
            assertEquals(1, repository.deleteExpired(nowMillis = 100, limit = 2))
            assertEquals(0, repository.deleteExpired(nowMillis = 100, limit = 2))
            assertEquals(1, repository.deleteExpired(nowMillis = 200, limit = 2))
        }

    private fun withDatabase(
        name: String,
        block: suspend (Persistence.Handle) -> Unit,
    ) = runBlocking {
        Persistence.connectInMemoryHandle(name).use { handle -> block(handle) }
    }
}
