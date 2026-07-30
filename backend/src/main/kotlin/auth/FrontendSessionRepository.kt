package fi.aalto.cs.hanami.auth

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

internal object FrontendSessionsTable : Table("frontend_sessions") {
    val digest = varchar("digest", 64)
    val encryptedToken = text("encrypted_token")
    val encryptionKeyVersion = varchar("encryption_key_version", 64)
    val userId = long("user_id")
    val createdAtMillis = long("created_at_millis")
    val lastUsedAtMillis = long("last_used_at_millis")
    val idleExpiresAtMillis = long("idle_expires_at_millis")
    val absoluteExpiresAtMillis = long("absolute_expires_at_millis")
    val revokedAtMillis = long("revoked_at_millis").nullable()

    init {
        index(false, userId, revokedAtMillis, createdAtMillis)
        index(false, idleExpiresAtMillis)
        index(false, absoluteExpiresAtMillis)
    }

    override val primaryKey = PrimaryKey(digest)
}

internal data class StoredFrontendSession(
    val digest: String,
    val encryptedToken: String,
    val encryptionKeyVersion: String,
    val userId: Long,
    val createdAtMillis: Long,
    val lastUsedAtMillis: Long,
    val idleExpiresAtMillis: Long,
    val absoluteExpiresAtMillis: Long,
    val revokedAtMillis: Long?,
)

internal class FrontendSessionRepository(
    private val database: Database,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun create(
        session: StoredFrontendSession,
        maxActiveSessionsPerUser: Int,
        replacedDigest: String? = null,
    ) = withContext(databaseDispatcher) {
        transaction(database) {
            if (currentDialect is PostgreSQLDialect) {
                exec(
                    "SELECT pg_advisory_xact_lock(?)",
                    listOf(LongColumnType() to session.userId),
                )
            }
            if (replacedDigest != null) {
                FrontendSessionsTable.update(
                    where = {
                        (FrontendSessionsTable.digest eq replacedDigest) and
                            (FrontendSessionsTable.userId eq session.userId) and
                            FrontendSessionsTable.revokedAtMillis.isNull()
                    },
                ) {
                    it[revokedAtMillis] = session.createdAtMillis
                }
            }
            val excessDigests =
                FrontendSessionsTable
                    .select(FrontendSessionsTable.digest)
                    .where {
                        (FrontendSessionsTable.userId eq session.userId) and
                            FrontendSessionsTable.revokedAtMillis.isNull() and
                            (FrontendSessionsTable.idleExpiresAtMillis greater session.createdAtMillis) and
                            (FrontendSessionsTable.absoluteExpiresAtMillis greater session.createdAtMillis)
                    }.orderBy(
                        FrontendSessionsTable.createdAtMillis to SortOrder.ASC,
                        FrontendSessionsTable.digest to SortOrder.ASC,
                    ).map { it[FrontendSessionsTable.digest] }
            val revokeCount = maxOf(0, excessDigests.size - maxActiveSessionsPerUser + 1)
            if (revokeCount > 0) {
                FrontendSessionsTable.update({ FrontendSessionsTable.digest inList excessDigests.take(revokeCount) }) {
                    it[revokedAtMillis] = session.createdAtMillis
                }
            }
            FrontendSessionsTable.insert {
                it[digest] = session.digest
                it[encryptedToken] = session.encryptedToken
                it[encryptionKeyVersion] = session.encryptionKeyVersion
                it[userId] = session.userId
                it[createdAtMillis] = session.createdAtMillis
                it[lastUsedAtMillis] = session.lastUsedAtMillis
                it[idleExpiresAtMillis] = session.idleExpiresAtMillis
                it[absoluteExpiresAtMillis] = session.absoluteExpiresAtMillis
                it[revokedAtMillis] = session.revokedAtMillis
            }
        }
    }

    suspend fun find(digest: String): StoredFrontendSession? =
        withContext(databaseDispatcher) {
            transaction(database) {
                FrontendSessionsTable
                    .selectAll()
                    .where { FrontendSessionsTable.digest eq digest }
                    .firstOrNull()
                    ?.let { row ->
                        StoredFrontendSession(
                            digest = row[FrontendSessionsTable.digest],
                            encryptedToken = row[FrontendSessionsTable.encryptedToken],
                            encryptionKeyVersion = row[FrontendSessionsTable.encryptionKeyVersion],
                            userId = row[FrontendSessionsTable.userId],
                            createdAtMillis = row[FrontendSessionsTable.createdAtMillis],
                            lastUsedAtMillis = row[FrontendSessionsTable.lastUsedAtMillis],
                            idleExpiresAtMillis = row[FrontendSessionsTable.idleExpiresAtMillis],
                            absoluteExpiresAtMillis = row[FrontendSessionsTable.absoluteExpiresAtMillis],
                            revokedAtMillis = row[FrontendSessionsTable.revokedAtMillis],
                        )
                    }
            }
        }

    suspend fun touch(
        digest: String,
        expectedLastUsedAtMillis: Long,
        lastUsedAtMillis: Long,
        idleExpiresAtMillis: Long,
    ): Boolean =
        withContext(databaseDispatcher) {
            transaction(database) {
                FrontendSessionsTable.update(
                    where = {
                        (FrontendSessionsTable.digest eq digest) and
                            (FrontendSessionsTable.lastUsedAtMillis eq expectedLastUsedAtMillis) and
                            FrontendSessionsTable.revokedAtMillis.isNull()
                    },
                ) {
                    it[FrontendSessionsTable.lastUsedAtMillis] = lastUsedAtMillis
                    it[FrontendSessionsTable.idleExpiresAtMillis] = idleExpiresAtMillis
                } == 1
            }
        }

    suspend fun revoke(
        digest: String,
        revokedAtMillis: Long,
    ) = withContext(databaseDispatcher) {
        transaction(database) {
            FrontendSessionsTable.update({ FrontendSessionsTable.digest eq digest }) {
                it[FrontendSessionsTable.revokedAtMillis] = revokedAtMillis
            }
        }
    }

    suspend fun revokeAllForUser(
        userId: Long,
        revokedAtMillis: Long,
    ) = withContext(databaseDispatcher) {
        transaction(database) {
            FrontendSessionsTable.update(
                where = {
                    (FrontendSessionsTable.userId eq userId) and FrontendSessionsTable.revokedAtMillis.isNull()
                },
            ) {
                it[FrontendSessionsTable.revokedAtMillis] = revokedAtMillis
            }
        }
    }

    suspend fun deleteExpired(
        nowMillis: Long,
        limit: Int,
    ): Int =
        withContext(databaseDispatcher) {
            transaction(database) {
                if (currentDialect is PostgreSQLDialect) {
                    return@transaction exec(
                        """
                        WITH expired AS (
                            SELECT digest
                            FROM frontend_sessions
                            WHERE revoked_at_millis IS NOT NULL
                               OR idle_expires_at_millis <= ?
                               OR absolute_expires_at_millis <= ?
                            ORDER BY COALESCE(revoked_at_millis, LEAST(idle_expires_at_millis, absolute_expires_at_millis)), digest
                            LIMIT $limit
                            FOR UPDATE SKIP LOCKED
                        )
                        DELETE FROM frontend_sessions AS stored_session
                        USING expired
                        WHERE stored_session.digest = expired.digest
                        RETURNING stored_session.digest
                        """.trimIndent(),
                        listOf(LongColumnType() to nowMillis, LongColumnType() to nowMillis),
                        StatementType.SELECT,
                    ) { rows ->
                        var deleted = 0
                        while (rows.next()) deleted++
                        deleted
                    } ?: 0
                }
                val digests =
                    FrontendSessionsTable
                        .select(FrontendSessionsTable.digest)
                        .where {
                            FrontendSessionsTable.revokedAtMillis.isNotNull() or
                                (FrontendSessionsTable.idleExpiresAtMillis lessEq nowMillis) or
                                (FrontendSessionsTable.absoluteExpiresAtMillis lessEq nowMillis)
                        }.limit(limit)
                        .map { it[FrontendSessionsTable.digest] }
                if (digests.isEmpty()) 0 else FrontendSessionsTable.deleteWhere { digest inList digests }
            }
        }
}
