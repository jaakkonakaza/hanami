package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.FrontendSessionRepository
import fi.aalto.cs.hanami.auth.FrontendSessionsTable
import fi.aalto.cs.hanami.auth.LtiNonceRepository
import fi.aalto.cs.hanami.auth.LtiNoncesTable
import fi.aalto.cs.hanami.auth.StoredFrontendSession
import fi.aalto.cs.hanami.persistence.DatabaseSettings
import fi.aalto.cs.hanami.persistence.Persistence
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.deleteAll
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PostgresSessionIntegrationTest {
    @Test
    fun `concurrent session creation enforces the per-user limit across connections`() =
        runBlocking {
            val userId = positiveId()
            Persistence.connect(settings()).use { firstHandle ->
                Persistence.connect(settings()).use { secondHandle ->
                    val repositories =
                        listOf(
                            FrontendSessionRepository(firstHandle.database, firstHandle.dispatcher),
                            FrontendSessionRepository(secondHandle.database, secondHandle.dispatcher),
                        )

                    concurrently { index ->
                        repositories[index].create(
                            storedSession(
                                digest =
                                    UUID
                                        .randomUUID()
                                        .toString()
                                        .replace("-", "")
                                        .padEnd(64, '0'),
                                userId = userId,
                                now = 1_000L + index,
                            ).copy(encryptedToken = "ciphertext-$index"),
                            maxActiveSessionsPerUser = 1,
                        )
                    }

                    val active =
                        transaction(firstHandle.database) {
                            FrontendSessionsTable
                                .selectAll()
                                .where {
                                    (FrontendSessionsTable.userId eq userId) and
                                        FrontendSessionsTable.revokedAtMillis.isNull()
                                }.count()
                        }
                    assertEquals(1, active)
                }
            }
        }

    @Test
    fun `concurrent cleanup claims rows and touch throttling is atomic`() =
        runBlocking {
            val now = System.currentTimeMillis()
            Persistence.connect(settings()).use { firstHandle ->
                Persistence.connect(settings()).use { secondHandle ->
                    transaction(firstHandle.database) { FrontendSessionsTable.deleteAll() }
                    val repositories =
                        listOf(
                            FrontendSessionRepository(firstHandle.database, firstHandle.dispatcher),
                            FrontendSessionRepository(secondHandle.database, secondHandle.dispatcher),
                        )
                    repeat(20) { index ->
                        repositories.first().create(
                            storedSession(index.toString().padStart(64, '0'), index.toLong() + 1, now - 10_000)
                                .copy(idleExpiresAtMillis = now),
                            maxActiveSessionsPerUser = 1,
                        )
                    }
                    val activeDigest = "f".repeat(64)
                    repositories.first().create(storedSession(activeDigest, 100, now), maxActiveSessionsPerUser = 1)

                    val touches = concurrently { index -> repositories[index].touch(activeDigest, now, now + 1, now + 10_001) }
                    val deleted =
                        concurrently { index ->
                            var count = 0
                            do {
                                val batch = repositories[index].deleteExpired(now, 3)
                                count += batch
                            } while (batch > 0)
                            count
                        }

                    assertEquals(1, touches.count { it })
                    assertEquals(20, deleted.sum())
                    assertEquals(1L, transaction(firstHandle.database) { FrontendSessionsTable.selectAll().count() })
                }
            }
        }

    @Test
    fun `session revocation wins over a concurrent touch`() =
        runBlocking {
            val now = System.currentTimeMillis()
            val digest = "e".repeat(64)
            Persistence.connect(settings()).use { firstHandle ->
                Persistence.connect(settings()).use { secondHandle ->
                    val first = FrontendSessionRepository(firstHandle.database, firstHandle.dispatcher)
                    val second = FrontendSessionRepository(secondHandle.database, secondHandle.dispatcher)
                    first.create(storedSession(digest, positiveId(), now), maxActiveSessionsPerUser = 1)

                    concurrently { index ->
                        if (index == 0) {
                            first.touch(digest, now, now + 1, now + 10_001)
                        } else {
                            second.revoke(digest, now + 2)
                            false
                        }
                    }

                    assertNotNull(first.find(digest)?.revokedAtMillis)
                    assertFalse(second.touch(digest, now + 1, now + 3, now + 10_003))
                }
            }
        }

    @Test
    fun `failed session creation rolls back limit enforcement`() =
        runBlocking {
            val now = System.currentTimeMillis()
            val digest = "d".repeat(64)
            Persistence.connect(settings()).use { handle ->
                val repository = FrontendSessionRepository(handle.database, handle.dispatcher)
                val stored = storedSession(digest, positiveId(), now)
                repository.create(stored, maxActiveSessionsPerUser = 1)

                assertFailsWith<ExposedSQLException> {
                    repository.create(stored.copy(createdAtMillis = now + 1), maxActiveSessionsPerUser = 1)
                }

                assertNull(repository.find(digest)?.revokedAtMillis)
            }
        }

    @Test
    fun `concurrent nonce cleanup claims each expired row once`() =
        runBlocking {
            val now = System.currentTimeMillis()
            Persistence.connect(settings()).use { firstHandle ->
                Persistence.connect(settings()).use { secondHandle ->
                    transaction(firstHandle.database) { LtiNoncesTable.deleteAll() }
                    val repositories =
                        listOf(
                            LtiNonceRepository(firstHandle.database, firstHandle.dispatcher),
                            LtiNonceRepository(secondHandle.database, secondHandle.dispatcher),
                        )
                    repeat(20) { index -> repositories.first().consume(index.toString().padStart(64, '0'), now) }
                    repositories.first().consume("f".repeat(64), now + 1)

                    val deleted =
                        concurrently { index ->
                            var count = 0
                            do {
                                val batch = repositories[index].deleteExpired(now, 3)
                                count += batch
                            } while (batch > 0)
                            count
                        }

                    assertEquals(20, deleted.sum())
                    assertEquals(1L, transaction(firstHandle.database) { LtiNoncesTable.selectAll().count() })
                }
            }
        }

    private fun storedSession(
        digest: String,
        userId: Long,
        now: Long,
    ) = StoredFrontendSession(
        digest = digest,
        encryptedToken = "ciphertext",
        encryptionKeyVersion = "test",
        userId = userId,
        createdAtMillis = now,
        lastUsedAtMillis = now,
        idleExpiresAtMillis = now + 10_000,
        absoluteExpiresAtMillis = now + 20_000,
        revokedAtMillis = null,
    )

    private fun settings() =
        DatabaseSettings(
            jdbcUrl = requiredEnvironment("POSTGRES_URL"),
            user = requiredEnvironment("POSTGRES_USER"),
            password = requiredEnvironment("POSTGRES_PASSWORD"),
            poolSize = System.getenv("POSTGRES_POOL_SIZE")?.toIntOrNull() ?: 8,
            allowInMemory = false,
        )

    private fun requiredEnvironment(name: String): String = requireNotNull(System.getenv(name)?.takeIf(String::isNotBlank)) { "$name must be set" }

    private fun positiveId(): Long = (UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).coerceAtLeast(1)

    private fun <T> concurrently(block: suspend (Int) -> T): List<T> {
        val count = 2
        val ready = CountDownLatch(count)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(count)
        return try {
            val futures =
                List(count) { index ->
                    executor.submit<T> {
                        ready.countDown()
                        check(start.await(10, TimeUnit.SECONDS))
                        runBlocking { block(index) }
                    }
                }
            check(ready.await(10, TimeUnit.SECONDS))
            start.countDown()
            futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
    }
}
