package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.persistence.DatabaseSettings
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.persistence.SchemaDatabase
import fi.aalto.cs.hanami.persistence.SchemaIdentifierCase
import fi.aalto.cs.hanami.persistence.SchemaMetadataDialect
import fi.aalto.cs.hanami.persistence.assertDatabaseSchemaMatchesContract
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PersistenceTest {
    @Test
    fun `in-memory persistence requires explicit permission`() {
        assertFailsWith<IllegalArgumentException> {
            Persistence.connect(settings(jdbcUrl = null, allowInMemory = false))
        }
        assertFailsWith<IllegalArgumentException> {
            Persistence.connect(settings(jdbcUrl = "jdbc:postgresql://db/hanami", allowInMemory = true))
        }
    }

    @Test
    fun `readiness executes a database query`() {
        val handle = Persistence.connectInMemoryHandle("readiness-${UUID.randomUUID()}")

        assertTrue(Persistence.isReady(handle.database))
        handle.close()
    }

    @Test
    fun `in-memory handles close their connection pool`() {
        val handle = Persistence.connectInMemoryHandle("closable-${UUID.randomUUID()}")
        assertTrue(Persistence.isReady(handle.database))

        handle.close()

        assertFalse(Persistence.isReady(handle.database))
    }

    @Test
    fun `connection pools publish metrics`() {
        val registry = SimpleMeterRegistry()
        val handle = Persistence.connectInMemoryHandle("metrics-${UUID.randomUUID()}", registry)

        assertNotNull(registry.find("hikaricp.connections").gauge())

        handle.close()
        registry.close()
    }

    @Test
    fun `database dispatcher matches the in-memory connection pool and honors queued cancellation`() =
        runBlocking {
            Persistence.connectInMemoryHandle("dispatcher-${UUID.randomUUID()}").use { handle ->
                val entered = CountDownLatch(4)
                val release = CountDownLatch(1)
                val occupying =
                    List(4) {
                        launch(handle.dispatcher) {
                            entered.countDown()
                            check(release.await(5, TimeUnit.SECONDS))
                        }
                    }
                assertTrue(entered.await(5, TimeUnit.SECONDS))

                val executed = AtomicBoolean()
                val queued = launch(handle.dispatcher) { executed.set(true) }
                queued.cancel()
                release.countDown()
                occupying.joinAll()
                queued.join()

                assertFalse(executed.get())
            }
        }

    @Test
    fun `H2 schema matches the shared persistence contract`() {
        withH2Schema { connection ->
            assertDatabaseSchemaMatchesContract(connection, h2Dialect)
        }
    }

    @Test
    fun `H2 schema contract rejects a quoted case variant of a physical table`() {
        withH2Schema { connection ->
            connection.createStatement().use { statement ->
                statement.execute("""CREATE TABLE "course_configs" ("course_id" BIGINT)""")
            }

            assertFailsWith<AssertionError> {
                assertDatabaseSchemaMatchesContract(connection, h2Dialect)
            }
        }
    }

    @Test
    fun `H2 schema contract rejects a descending replacement index`() {
        withH2Schema { connection ->
            replaceIndex(
                connection = connection,
                table = "DOCUMENTS",
                columns = listOf("course_id", "updated_at_millis"),
                replacement = { name ->
                    """CREATE INDEX "$name" ON DOCUMENTS (COURSE_ID, UPDATED_AT_MILLIS DESC)"""
                },
            )

            assertFailsWith<AssertionError> {
                assertDatabaseSchemaMatchesContract(connection, h2Dialect)
            }
        }
    }

    @Test
    fun `H2 schema contract rejects a hash replacement index`() {
        withH2Schema { connection ->
            replaceIndex(
                connection = connection,
                table = "AUTO_ASSIGNMENT_PLANS",
                columns = listOf("created_at_millis"),
                replacement = { name ->
                    """CREATE HASH INDEX "$name" ON AUTO_ASSIGNMENT_PLANS (CREATED_AT_MILLIS)"""
                },
            )

            assertFailsWith<AssertionError> {
                assertDatabaseSchemaMatchesContract(connection, h2Dialect)
            }
        }
    }

    @Test
    fun `H2 schema contract rejects a foreign key into another schema`() {
        withH2Schema { connection ->
            val foreignKeyName =
                connection.metaData
                    .getImportedKeys(null, "PUBLIC", "COURSE_GRADERS")
                    .use { rows ->
                        assertTrue(rows.next())
                        rows.getString("FK_NAME")
                    }
            connection.createStatement().use { statement ->
                statement.execute("""ALTER TABLE COURSE_GRADERS DROP CONSTRAINT "$foreignKeyName"""")
                statement.execute("CREATE SCHEMA OTHER")
                statement.execute("CREATE TABLE OTHER.COURSE_CONFIGS (COURSE_ID BIGINT PRIMARY KEY)")
                statement.execute(
                    """
                    ALTER TABLE COURSE_GRADERS
                    ADD CONSTRAINT COURSE_GRADERS_OTHER_FK
                    FOREIGN KEY (COURSE_ID)
                    REFERENCES OTHER.COURSE_CONFIGS (COURSE_ID)
                    ON DELETE CASCADE
                    ON UPDATE RESTRICT
                    """.trimIndent(),
                )
            }

            assertFailsWith<AssertionError> {
                assertDatabaseSchemaMatchesContract(connection, h2Dialect)
            }
        }
    }

    @Test
    fun `H2 schema contract rejects a weakened check constraint`() {
        withH2Schema { connection ->
            connection.createStatement().use { statement ->
                statement.execute(
                    """
                    ALTER TABLE CODE_QUESTION_USAGE
                    DROP CONSTRAINT CODE_QUESTION_USAGE_ACTIVE_FILE_BYTES_NONNEGATIVE
                    """.trimIndent(),
                )
                statement.execute(
                    """
                    ALTER TABLE CODE_QUESTION_USAGE
                    ADD CONSTRAINT CODE_QUESTION_USAGE_ACTIVE_FILE_BYTES_NONNEGATIVE
                    CHECK (ACTIVE_FILE_BYTES >= -1)
                    """.trimIndent(),
                )
            }

            assertFailsWith<AssertionError> {
                assertDatabaseSchemaMatchesContract(connection, h2Dialect)
            }
        }
    }

    private fun withH2Schema(block: (Connection) -> Unit) {
        val name = "schema-${UUID.randomUUID()}"
        Persistence.connectInMemoryHandle(name).use {
            DriverManager.getConnection("jdbc:h2:mem:$name", "sa", "").use(block)
        }
    }

    private fun replaceIndex(
        connection: Connection,
        table: String,
        columns: List<String>,
        replacement: (String) -> String,
    ) {
        val columnsByIndex = mutableMapOf<String, MutableList<Pair<Int, String>>>()
        connection.metaData.getIndexInfo(null, "PUBLIC", table, false, false).use { rows ->
            while (rows.next()) {
                val name = rows.getString("INDEX_NAME") ?: continue
                val column = rows.getString("COLUMN_NAME") ?: continue
                columnsByIndex.getOrPut(name) { mutableListOf() } +=
                    rows.getInt("ORDINAL_POSITION") to column.lowercase()
            }
        }
        val name =
            assertNotNull(
                columnsByIndex
                    .filterValues { actual ->
                        actual.sortedBy(Pair<Int, String>::first).map(Pair<Int, String>::second) == columns
                    }.keys
                    .singleOrNull(),
            )
        connection.createStatement().use { statement ->
            statement.execute("""DROP INDEX "$name"""")
            statement.execute(replacement(name))
        }
    }

    private val h2Dialect =
        SchemaMetadataDialect(
            schema = "PUBLIC",
            identifierCase = SchemaIdentifierCase.UPPER,
            database = SchemaDatabase.H2,
        )

    private fun settings(
        jdbcUrl: String?,
        allowInMemory: Boolean,
    ) = DatabaseSettings(
        jdbcUrl = jdbcUrl,
        user = "hanami",
        password = "strong-unique-database-password",
        poolSize = 2,
        allowInMemory = allowInMemory,
    )
}
