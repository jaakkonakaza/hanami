package fi.aalto.cs.hanami.auth

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.SQLException

internal object LtiNoncesTable : Table("lti_nonces") {
    val digest = varchar("digest", 64)
    val expiresAtMillis = long("expires_at_millis").index()

    override val primaryKey = PrimaryKey(digest)
}

internal class LtiNonceRepository(
    private val database: Database,
    private val databaseDispatcher: CoroutineDispatcher,
) {
    suspend fun consume(
        digest: String,
        expiresAtMillis: Long,
    ): Boolean =
        withContext(databaseDispatcher) {
            try {
                transaction(database) {
                    LtiNoncesTable.insert {
                        it[LtiNoncesTable.digest] = digest
                        it[LtiNoncesTable.expiresAtMillis] = expiresAtMillis
                    }
                }
                true
            } catch (error: ExposedSQLException) {
                if (error.isUniqueViolation()) false else throw error
            }
        }

    suspend fun deleteExpired(
        nowMillis: Long,
        limit: Int,
    ): Int =
        withContext(databaseDispatcher) {
            require(limit > 0)
            transaction(database) {
                if (currentDialect is PostgreSQLDialect) {
                    return@transaction exec(
                        """
                        WITH expired AS (
                            SELECT digest
                            FROM lti_nonces
                            WHERE expires_at_millis <= ?
                            ORDER BY expires_at_millis, digest
                            LIMIT $limit
                            FOR UPDATE SKIP LOCKED
                        )
                        DELETE FROM lti_nonces AS nonce
                        USING expired
                        WHERE nonce.digest = expired.digest
                        RETURNING nonce.digest
                        """.trimIndent(),
                        listOf(LongColumnType() to nowMillis),
                        StatementType.SELECT,
                    ) { rows ->
                        var deleted = 0
                        while (rows.next()) deleted++
                        deleted
                    } ?: 0
                }
                val digests =
                    LtiNoncesTable
                        .select(LtiNoncesTable.digest)
                        .where { LtiNoncesTable.expiresAtMillis lessEq nowMillis }
                        .orderBy(LtiNoncesTable.expiresAtMillis to SortOrder.ASC, LtiNoncesTable.digest to SortOrder.ASC)
                        .limit(limit)
                        .map { it[LtiNoncesTable.digest] }
                if (digests.isEmpty()) 0 else LtiNoncesTable.deleteWhere { digest inList digests }
            }
        }
}

private fun ExposedSQLException.isUniqueViolation(): Boolean =
    generateSequence<Throwable>(this) { it.cause }
        .filterIsInstance<SQLException>()
        .any { it.sqlState == "23505" }
