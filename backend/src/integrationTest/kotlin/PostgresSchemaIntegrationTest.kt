package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.persistence.DatabaseSettings
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.persistence.SchemaDatabase
import fi.aalto.cs.hanami.persistence.SchemaIdentifierCase
import fi.aalto.cs.hanami.persistence.SchemaMetadataDialect
import fi.aalto.cs.hanami.persistence.assertDatabaseSchemaMatchesContract
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PostgresSchemaIntegrationTest {
    @Test
    fun `PostgreSQL schema initialization is repeatable and matches the shared contract`() {
        Persistence.connect(settings()).use { }
        Persistence.connect(settings()).use { }

        DriverManager.getConnection(jdbcUrl(), username(), password()).use { connection ->
            assertDatabaseSchemaMatchesContract(connection, postgresDialect)
        }
    }

    @Test
    fun `PostgreSQL schema contract rejects a partial replacement index`() {
        withPostgresSchema { connection ->
            val indexName = indexName(connection, "documents", listOf("course_id", "updated_at_millis"))

            withRolledBackMutation(connection) {
                connection.createStatement().use { statement ->
                    statement.execute("""DROP INDEX "$indexName"""")
                    statement.execute(
                        """
                        CREATE INDEX "$indexName"
                        ON documents (course_id, updated_at_millis)
                        WHERE has_content
                        """.trimIndent(),
                    )
                }
                assertFailsWith<AssertionError> {
                    assertDatabaseSchemaMatchesContract(connection, postgresDialect)
                }
            }
        }
    }

    @Test
    fun `PostgreSQL schema contract rejects a standalone replacement for a unique constraint`() {
        withPostgresSchema { connection ->
            val indexName = indexName(connection, "course_configs", listOf("slug"))

            withRolledBackMutation(connection) {
                connection.createStatement().use { statement ->
                    statement.execute("""ALTER TABLE course_configs DROP CONSTRAINT "$indexName"""")
                    statement.execute("""CREATE UNIQUE INDEX "$indexName" ON course_configs (slug)""")
                }
                assertFailsWith<AssertionError> {
                    assertDatabaseSchemaMatchesContract(connection, postgresDialect)
                }
            }
        }
    }

    @Test
    fun `PostgreSQL schema contract rejects a deferrable foreign key`() {
        withPostgresSchema { connection ->
            val foreignKeyName =
                connection.metaData
                    .getImportedKeys(null, "public", "course_graders")
                    .use { rows ->
                        assertTrue(rows.next())
                        val name = rows.getString("FK_NAME")
                        assertTrue(!rows.next())
                        name
                    }

            withRolledBackMutation(connection) {
                connection.createStatement().use { statement ->
                    statement.execute("""ALTER TABLE course_graders DROP CONSTRAINT "$foreignKeyName"""")
                    statement.execute(
                        """
                        ALTER TABLE course_graders
                        ADD CONSTRAINT "$foreignKeyName"
                        FOREIGN KEY (course_id)
                        REFERENCES course_configs (course_id)
                        ON DELETE CASCADE
                        ON UPDATE RESTRICT
                        DEFERRABLE INITIALLY DEFERRED
                        """.trimIndent(),
                    )
                }
                assertFailsWith<AssertionError> {
                    assertDatabaseSchemaMatchesContract(connection, postgresDialect)
                }
            }
        }
    }

    @Test
    fun `PostgreSQL schema contract rejects a weakened check constraint`() {
        withPostgresSchema { connection ->
            withRolledBackMutation(connection) {
                connection.createStatement().use { statement ->
                    statement.execute(
                        """
                        ALTER TABLE code_question_course_usage
                        DROP CONSTRAINT code_question_course_usage_active_requests_nonnegative
                        """.trimIndent(),
                    )
                    statement.execute(
                        """
                        ALTER TABLE code_question_course_usage
                        ADD CONSTRAINT code_question_course_usage_active_requests_nonnegative
                        CHECK (active_requests >= -1)
                        """.trimIndent(),
                    )
                }
                assertFailsWith<AssertionError> {
                    assertDatabaseSchemaMatchesContract(connection, postgresDialect)
                }
            }
        }
    }

    private fun withPostgresSchema(block: (Connection) -> Unit) {
        Persistence.connect(settings()).use { }
        DriverManager.getConnection(jdbcUrl(), username(), password()).use(block)
    }

    private fun withRolledBackMutation(
        connection: Connection,
        block: () -> Unit,
    ) {
        connection.autoCommit = false
        try {
            block()
        } finally {
            connection.rollback()
        }
    }

    private fun indexName(
        connection: Connection,
        table: String,
        columns: List<String>,
    ): String {
        val columnsByIndex = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        connection.metaData.getIndexInfo(null, "public", table, false, false).use { rows ->
            while (rows.next()) {
                val name = rows.getString("INDEX_NAME") ?: continue
                val column = rows.getString("COLUMN_NAME") ?: continue
                columnsByIndex.getOrPut(name) { mutableListOf() } +=
                    rows.getInt("ORDINAL_POSITION") to column.lowercase()
            }
        }
        return assertNotNull(
            columnsByIndex
                .filterValues { actual ->
                    actual.sortedBy(Pair<Int, String>::first).map(Pair<Int, String>::second) == columns
                }.keys
                .singleOrNull(),
        )
    }

    private val postgresDialect =
        SchemaMetadataDialect(
            schema = "public",
            identifierCase = SchemaIdentifierCase.LOWER,
            database = SchemaDatabase.POSTGRESQL,
        )

    private fun settings() =
        DatabaseSettings(
            jdbcUrl = jdbcUrl(),
            user = username(),
            password = password(),
            poolSize = System.getenv("POSTGRES_POOL_SIZE")?.toIntOrNull() ?: 8,
            allowInMemory = false,
        )

    private fun jdbcUrl(): String = requiredEnvironment("POSTGRES_URL")

    private fun username(): String = requiredEnvironment("POSTGRES_USER")

    private fun password(): String = requiredEnvironment("POSTGRES_PASSWORD")

    private fun requiredEnvironment(name: String): String = requireNotNull(System.getenv(name)?.takeIf(String::isNotBlank)) { "$name must be set" }
}
