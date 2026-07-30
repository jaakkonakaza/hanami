package fi.aalto.cs.hanami.persistence
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet
import java.sql.Types
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

enum class SchemaColumnType {
    BIGINT,
    BOOLEAN,
    INTEGER,
    TEXT,
    VARCHAR,
}

sealed interface SchemaColumnDefault {
    data object None : SchemaColumnDefault

    data object False : SchemaColumnDefault

    data object Zero : SchemaColumnDefault

    data class Expression(
        val value: String,
    ) : SchemaColumnDefault
}

data class SchemaColumn(
    val type: SchemaColumnType,
    val nullable: Boolean = false,
    val maximumLength: Int? = null,
    val default: SchemaColumnDefault = SchemaColumnDefault.None,
    val autoIncrement: Boolean = false,
    val generated: Boolean = false,
)

data class SchemaIndex(
    val table: String,
    val columns: List<String>,
    val unique: Boolean = false,
    val type: SchemaIndexType = SchemaIndexType.OTHER,
    val directions: List<SchemaIndexDirection> = List(columns.size) { SchemaIndexDirection.ASCENDING },
    val predicate: String? = null,
    val constraint: SchemaIndexConstraint = if (unique) SchemaIndexConstraint.UNIQUE else SchemaIndexConstraint.NONE,
) {
    init {
        require(columns.isNotEmpty()) { "an index must contain at least one column" }
        require(directions.size == columns.size) { "an index must define one direction per column" }
    }
}

enum class SchemaIndexType {
    CLUSTERED,
    HASHED,
    OTHER,
}

enum class SchemaIndexDirection {
    ASCENDING,
    DESCENDING,
    NOT_ORDERED,
}

enum class SchemaIndexConstraint {
    NONE,
    PRIMARY_KEY,
    UNIQUE,
}

data class SchemaForeignKey(
    val table: String,
    val columns: List<String>,
    val referencedTable: String,
    val referencedColumns: List<String>,
    val deleteRule: SchemaReferentialAction,
    val updateRule: SchemaReferentialAction,
    val deferrability: SchemaForeignKeyDeferrability = SchemaForeignKeyDeferrability.NOT_DEFERRABLE,
)

data class SchemaCheck(
    val table: String,
    val name: String,
    val expression: String,
)

enum class SchemaReferentialAction {
    CASCADE,
    NO_ACTION,
    RESTRICT,
    SET_DEFAULT,
    SET_NULL,
}

enum class SchemaForeignKeyDeferrability {
    INITIALLY_DEFERRED,
    INITIALLY_IMMEDIATE,
    NOT_DEFERRABLE,
}

enum class SchemaIdentifierCase {
    LOWER,
    UPPER,
}

enum class SchemaDatabase {
    H2,
    POSTGRESQL,
}

data class SchemaMetadataDialect(
    val schema: String,
    val identifierCase: SchemaIdentifierCase,
    val database: SchemaDatabase,
) {
    fun physicalIdentifier(logicalIdentifier: String): String =
        when (identifierCase) {
            SchemaIdentifierCase.LOWER -> logicalIdentifier.lowercase()
            SchemaIdentifierCase.UPPER -> logicalIdentifier.uppercase()
        }

    fun columnType(
        jdbcType: Int,
        typeName: String,
        columnSize: Int?,
    ): SchemaColumnType =
        when (jdbcType) {
            Types.BIGINT -> {
                SchemaColumnType.BIGINT
            }

            Types.BIT, Types.BOOLEAN -> {
                SchemaColumnType.BOOLEAN
            }

            Types.INTEGER -> {
                SchemaColumnType.INTEGER
            }

            Types.CLOB, Types.LONGNVARCHAR, Types.LONGVARCHAR, Types.NCLOB -> {
                SchemaColumnType.TEXT
            }

            Types.NVARCHAR, Types.VARCHAR -> {
                if (isText(typeName, columnSize)) SchemaColumnType.TEXT else SchemaColumnType.VARCHAR
            }

            else -> {
                error("unsupported JDBC type $jdbcType ($typeName)")
            }
        }

    private fun isText(
        typeName: String,
        columnSize: Int?,
    ): Boolean =
        when (database) {
            SchemaDatabase.H2 -> {
                typeName.equals("CHARACTER VARYING", ignoreCase = true) &&
                    columnSize != null &&
                    columnSize >= H2_TEXT_CAPACITY
            }

            SchemaDatabase.POSTGRESQL -> {
                typeName.equals("text", ignoreCase = true)
            }
        }

    private companion object {
        const val H2_TEXT_CAPACITY = 1_000_000_000
    }
}

object DatabaseSchemaContract {
    private val BIGINT = SchemaColumn(SchemaColumnType.BIGINT)
    private val BIGINT_NULLABLE = BIGINT.copy(nullable = true)
    private val BIGINT_ZERO = BIGINT.copy(default = SchemaColumnDefault.Zero)
    private val BOOLEAN = SchemaColumn(SchemaColumnType.BOOLEAN)
    private val BOOLEAN_FALSE = BOOLEAN.copy(default = SchemaColumnDefault.False)
    private val INTEGER = SchemaColumn(SchemaColumnType.INTEGER)
    private val INTEGER_NULLABLE = INTEGER.copy(nullable = true)
    private val TEXT = SchemaColumn(SchemaColumnType.TEXT)
    private val TEXT_NULLABLE = TEXT.copy(nullable = true)

    private fun varchar(
        maximumLength: Int,
        nullable: Boolean = false,
    ) = SchemaColumn(
        type = SchemaColumnType.VARCHAR,
        nullable = nullable,
        maximumLength = maximumLength,
    )

    private fun columns(vararg columns: Pair<String, SchemaColumn>): Map<String, SchemaColumn> = mapOf(*columns)

    val columnsByTable =
        mapOf(
            "course_configs" to
                columns(
                    "course_id" to BIGINT,
                    "slug" to varchar(100),
                    "name" to varchar(100),
                    "languages" to TEXT,
                    "highlight_languages" to TEXT,
                    "lti_login_url" to TEXT_NULLABLE,
                    "listed" to BOOLEAN,
                    "search_text" to TEXT,
                    "schema_version" to INTEGER,
                    "revision" to BIGINT,
                    "configuration" to TEXT,
                ),
            "course_revision_states" to
                columns(
                    "course_id" to BIGINT,
                    "last_revision" to BIGINT_ZERO,
                ),
            "course_graders" to columns("course_id" to BIGINT, "user_id" to BIGINT),
            "course_manual_grading_exercises" to
                columns(
                    "exercise_id" to BIGINT,
                    "course_id" to BIGINT,
                ),
            "documents" to
                columns(
                    "id" to varchar(12),
                    "course_id" to BIGINT,
                    "student_id" to BIGINT,
                    "author_user_id" to BIGINT,
                    "content" to TEXT,
                    "title" to TEXT,
                    "comment_count" to INTEGER,
                    "student_comment_count" to INTEGER,
                    "has_content" to BOOLEAN,
                    "shared_with_student" to BOOLEAN,
                    "updated_at_millis" to BIGINT,
                ),
            "rubrics" to
                columns(
                    "course_id" to BIGINT,
                    "exercise_id" to BIGINT,
                    "content" to TEXT,
                    "updated_by_user_id" to BIGINT,
                    "revision" to BIGINT,
                    "updated_at_millis" to BIGINT,
                ),
            "rubric_revision_states" to
                columns(
                    "course_id" to BIGINT,
                    "exercise_id" to BIGINT,
                    "last_revision" to BIGINT_ZERO,
                ),
            "assessments" to
                columns(
                    "course_id" to BIGINT,
                    "exercise_id" to BIGINT,
                    "student_id" to BIGINT,
                    "content" to TEXT,
                    "status" to varchar(10),
                    "grader_user_id" to BIGINT,
                    "sent_at_millis" to BIGINT_NULLABLE,
                    "sent_by_user_id" to BIGINT_NULLABLE,
                    "revision" to varchar(36),
                    "sending" to BOOLEAN_FALSE,
                    "claimed_at_millis" to BIGINT_NULLABLE,
                    "claim_owner" to varchar(64, nullable = true),
                ),
            "assessment_members" to
                columns(
                    "course_id" to BIGINT,
                    "exercise_id" to BIGINT,
                    "student_id" to BIGINT,
                    "member_id" to BIGINT,
                ),
            "grading_assignments" to
                columns(
                    "course_id" to BIGINT,
                    "exercise_id" to BIGINT,
                    "student_id" to BIGINT,
                    "assignee_user_id" to BIGINT,
                    "assigned_by_user_id" to BIGINT,
                    "updated_at_millis" to BIGINT,
                    "revision" to varchar(36),
                ),
            "auto_assignment_plans" to
                columns(
                    "run_id" to varchar(36),
                    "course_id" to BIGINT,
                    "exercise_id" to BIGINT,
                    "created_at_millis" to BIGINT,
                ),
            "auto_assignment_plan_rows" to
                columns(
                    "run_id" to varchar(36),
                    "student_id" to BIGINT,
                    "expected_revision" to varchar(36, nullable = true),
                    "eligible_assignee_count" to INTEGER_NULLABLE,
                    "assignee_user_id" to BIGINT_NULLABLE,
                    "write_required" to BOOLEAN,
                ),
            "auto_assignment_plan_eligibilities" to
                columns(
                    "run_id" to varchar(36),
                    "student_id" to BIGINT,
                    "assignee_user_id" to BIGINT,
                ),
            "user_preferences" to
                columns(
                    "user_id" to BIGINT,
                    "locale" to varchar(10, nullable = true),
                    "theme_mode" to varchar(10, nullable = true),
                    "code_theme_mode" to varchar(10, nullable = true),
                    "light_code_theme" to varchar(40, nullable = true),
                    "dark_code_theme" to varchar(40, nullable = true),
                    "filters" to TEXT,
                    "updated_at_millis" to BIGINT,
                ),
            "template_catalogs" to
                columns(
                    "course_id" to BIGINT,
                    "source_url" to TEXT,
                    "generation" to BIGINT,
                    "state" to varchar(24),
                    "last_checked_at" to BIGINT_NULLABLE,
                    "last_successful_check_at" to BIGINT_NULLABLE,
                    "error_code" to varchar(64, nullable = true),
                    "exercise_modules_json" to TEXT,
                ),
            "template_modules" to
                columns(
                    "course_id" to BIGINT,
                    "module_name" to varchar(255),
                    "desired_url" to TEXT,
                    "desired_version" to varchar(64),
                    "desired_descriptor_hash" to varchar(64),
                    "active_descriptor_hash" to varchar(64, nullable = true),
                    "state" to varchar(24),
                    "retry_at" to BIGINT_NULLABLE,
                    "error_code" to varchar(64, nullable = true),
                ),
            "template_files" to
                columns(
                    "course_id" to BIGINT,
                    "module_name" to varchar(255),
                    "descriptor_hash" to varchar(64),
                    "normalized_path_hash" to varchar(64),
                    "normalized_path" to TEXT,
                    "basename" to varchar(512),
                    "content" to TEXT,
                    "sha256" to varchar(64),
                ),
            "manual_grading_capabilities" to
                columns(
                    "registration_key" to varchar(128),
                    "course_id" to BIGINT,
                    "course_revision" to BIGINT,
                    "exercise_id" to BIGINT,
                    "submission_id" to BIGINT,
                    "callback_url" to TEXT,
                    "encrypted_capability" to TEXT,
                    "archive_sha256" to varchar(64),
                    "filename" to varchar(512),
                    "submitter_ids" to TEXT,
                    "origin" to varchar(32),
                    "state" to varchar(16),
                    "points" to INTEGER_NULLABLE,
                    "max_points" to INTEGER_NULLABLE,
                    "payload_digest" to varchar(64, nullable = true),
                    "delivery_lease_owner" to varchar(36, nullable = true),
                    "delivery_lease_expires_at_millis" to BIGINT_NULLABLE,
                    "expires_at_millis" to BIGINT,
                    "completed_at_millis" to BIGINT_NULLABLE,
                ),
            "frontend_sessions" to
                columns(
                    "digest" to varchar(64),
                    "encrypted_token" to TEXT,
                    "encryption_key_version" to varchar(64),
                    "user_id" to BIGINT,
                    "created_at_millis" to BIGINT,
                    "last_used_at_millis" to BIGINT,
                    "idle_expires_at_millis" to BIGINT,
                    "absolute_expires_at_millis" to BIGINT,
                    "revoked_at_millis" to BIGINT_NULLABLE,
                ),
            "lti_nonces" to
                columns(
                    "digest" to varchar(64),
                    "expires_at_millis" to BIGINT,
                ),
            "code_question_requests" to
                columns(
                    "id" to varchar(12),
                    "course_id" to BIGINT,
                    "student_user_id" to BIGINT,
                    "title" to varchar(120),
                    "file_count" to INTEGER,
                    "question_count" to INTEGER,
                    "content_bytes" to BIGINT,
                    "question_bytes" to BIGINT,
                    "created_at_millis" to BIGINT,
                    "updated_at_millis" to BIGINT,
                    "expires_at_millis" to BIGINT,
                ),
            "code_question_files" to
                columns(
                    "request_id" to varchar(12),
                    "id" to varchar(12),
                    "path" to varchar(500),
                    "content" to TEXT,
                    "byte_size" to INTEGER,
                    "line_count" to INTEGER,
                    "line_lengths" to TEXT,
                    "position" to INTEGER,
                ),
            "code_question_annotations" to
                columns(
                    "request_id" to varchar(12),
                    "id" to varchar(12),
                    "file_id" to varchar(12),
                    "start_line" to INTEGER,
                    "start_column" to INTEGER_NULLABLE,
                    "end_line" to INTEGER_NULLABLE,
                    "end_column" to INTEGER_NULLABLE,
                    "markdown" to TEXT,
                    "position" to INTEGER,
                ),
            "code_question_usage" to
                columns(
                    "course_id" to BIGINT,
                    "student_user_id" to BIGINT,
                    "active_file_bytes" to BIGINT,
                    "active_question_bytes" to BIGINT,
                    "active_requests" to INTEGER,
                    "upload_window_started_at_millis" to BIGINT,
                    "uploaded_bytes_in_window" to BIGINT,
                    "uploads_in_window" to INTEGER,
                ),
            "code_question_course_usage" to
                columns(
                    "course_id" to BIGINT,
                    "active_file_bytes" to BIGINT,
                    "active_question_bytes" to BIGINT,
                    "active_requests" to INTEGER,
                ),
        )

    val tables: Set<String> = columnsByTable.keys

    val quotedIdentifiers = setOf("name", "path", "position", "state")

    val primaryKeys =
        mapOf(
            "course_configs" to listOf("course_id"),
            "course_revision_states" to listOf("course_id"),
            "course_graders" to listOf("course_id", "user_id"),
            "course_manual_grading_exercises" to listOf("exercise_id"),
            "documents" to listOf("id"),
            "rubrics" to listOf("course_id", "exercise_id"),
            "rubric_revision_states" to listOf("course_id", "exercise_id"),
            "assessments" to listOf("course_id", "exercise_id", "student_id"),
            "assessment_members" to listOf("course_id", "exercise_id", "student_id", "member_id"),
            "grading_assignments" to listOf("course_id", "exercise_id", "student_id"),
            "auto_assignment_plans" to listOf("run_id"),
            "auto_assignment_plan_rows" to listOf("run_id", "student_id"),
            "auto_assignment_plan_eligibilities" to listOf("run_id", "student_id", "assignee_user_id"),
            "user_preferences" to listOf("user_id"),
            "template_catalogs" to listOf("course_id"),
            "template_modules" to listOf("course_id", "module_name"),
            "template_files" to listOf("course_id", "module_name", "descriptor_hash", "normalized_path_hash"),
            "manual_grading_capabilities" to listOf("registration_key"),
            "frontend_sessions" to listOf("digest"),
            "lti_nonces" to listOf("digest"),
            "code_question_requests" to listOf("id"),
            "code_question_files" to listOf("request_id", "id"),
            "code_question_annotations" to listOf("request_id", "id"),
            "code_question_usage" to listOf("course_id", "student_user_id"),
            "code_question_course_usage" to listOf("course_id"),
        )

    val checks =
        listOf(
            nonnegativeCheck("code_question_usage", "active_file_bytes"),
            nonnegativeCheck("code_question_usage", "active_question_bytes"),
            nonnegativeCheck("code_question_usage", "active_requests"),
            nonnegativeCheck("code_question_course_usage", "active_file_bytes"),
            nonnegativeCheck("code_question_course_usage", "active_question_bytes"),
            nonnegativeCheck("code_question_course_usage", "active_requests"),
        )

    val indexes =
        listOf(
            SchemaIndex("course_configs", listOf("slug"), unique = true),
            SchemaIndex("course_configs", listOf("listed", "course_id")),
            SchemaIndex("course_manual_grading_exercises", listOf("course_id")),
            SchemaIndex("documents", listOf("course_id", "student_id", "updated_at_millis")),
            SchemaIndex("documents", listOf("course_id", "updated_at_millis")),
            SchemaIndex(
                "documents",
                listOf("course_id", "student_id", "shared_with_student", "updated_at_millis", "id"),
            ),
            SchemaIndex("documents", listOf("course_id", "has_content", "updated_at_millis", "id")),
            SchemaIndex("documents", listOf("course_id", "has_content", "title", "id")),
            SchemaIndex("documents", listOf("course_id", "has_content", "comment_count", "id")),
            SchemaIndex(
                "documents",
                listOf("course_id", "author_user_id", "has_content", "updated_at_millis", "id"),
            ),
            SchemaIndex("documents", listOf("course_id", "author_user_id", "has_content", "title", "id")),
            SchemaIndex(
                "documents",
                listOf("course_id", "author_user_id", "has_content", "comment_count", "id"),
            ),
            SchemaIndex("assessment_members", listOf("course_id", "member_id")),
            SchemaIndex(
                "assessments",
                listOf("course_id", "grader_user_id", "exercise_id", "student_id"),
            ),
            SchemaIndex(
                "grading_assignments",
                listOf("course_id", "assignee_user_id", "exercise_id", "student_id"),
            ),
            SchemaIndex(
                "auto_assignment_plan_rows",
                listOf("run_id", "eligible_assignee_count", "student_id"),
            ),
            SchemaIndex("auto_assignment_plans", listOf("created_at_millis")),
            SchemaIndex("template_files", listOf("course_id", "module_name", "descriptor_hash", "basename")),
            SchemaIndex("manual_grading_capabilities", listOf("course_id", "exercise_id", "submission_id"), unique = true),
            SchemaIndex("manual_grading_capabilities", listOf("state", "expires_at_millis")),
            SchemaIndex("manual_grading_capabilities", listOf("course_id", "submission_id", "registration_key")),
            SchemaIndex(
                "manual_grading_capabilities",
                listOf("course_id", "exercise_id", "submission_id", "registration_key"),
            ),
            SchemaIndex("frontend_sessions", listOf("user_id", "revoked_at_millis", "created_at_millis")),
            SchemaIndex("frontend_sessions", listOf("idle_expires_at_millis")),
            SchemaIndex("frontend_sessions", listOf("absolute_expires_at_millis")),
            SchemaIndex("lti_nonces", listOf("expires_at_millis")),
            SchemaIndex("code_question_requests", listOf("course_id", "title", "id")),
            SchemaIndex("code_question_requests", listOf("course_id", "file_count", "id")),
            SchemaIndex("code_question_requests", listOf("course_id", "question_count", "id")),
            SchemaIndex("code_question_requests", listOf("course_id", "expires_at_millis", "id")),
            SchemaIndex("code_question_requests", listOf("course_id", "student_user_id", "created_at_millis")),
            SchemaIndex("code_question_requests", listOf("expires_at_millis")),
            SchemaIndex("code_question_files", listOf("request_id", "path"), unique = true),
            SchemaIndex("code_question_annotations", listOf("request_id", "position")),
        )

    val foreignKeys =
        listOf(
            foreignKey("course_graders", "course_id", "course_configs", "course_id"),
            foreignKey("course_manual_grading_exercises", "course_id", "course_configs", "course_id"),
            foreignKey("documents", "course_id", "course_configs", "course_id"),
            foreignKey("rubrics", "course_id", "course_configs", "course_id"),
            foreignKey("assessments", "course_id", "course_configs", "course_id"),
            foreignKey(
                table = "assessment_members",
                columns = listOf("course_id", "exercise_id", "student_id"),
                referencedTable = "assessments",
                referencedColumns = listOf("course_id", "exercise_id", "student_id"),
            ),
            foreignKey("grading_assignments", "course_id", "course_configs", "course_id"),
            foreignKey(
                table = "grading_assignments",
                columns = listOf("course_id", "assignee_user_id"),
                referencedTable = "course_graders",
                referencedColumns = listOf("course_id", "user_id"),
            ),
            foreignKey("auto_assignment_plans", "course_id", "course_configs", "course_id"),
            foreignKey("auto_assignment_plan_rows", "run_id", "auto_assignment_plans", "run_id"),
            foreignKey(
                table = "auto_assignment_plan_eligibilities",
                columns = listOf("run_id", "student_id"),
                referencedTable = "auto_assignment_plan_rows",
                referencedColumns = listOf("run_id", "student_id"),
            ),
            foreignKey("template_catalogs", "course_id", "course_configs", "course_id"),
            foreignKey("template_modules", "course_id", "course_configs", "course_id"),
            foreignKey("template_files", "course_id", "course_configs", "course_id"),
            foreignKey("manual_grading_capabilities", "course_id", "course_configs", "course_id"),
            foreignKey("code_question_requests", "course_id", "course_configs", "course_id"),
            foreignKey("code_question_files", "request_id", "code_question_requests", "id"),
            foreignKey(
                table = "code_question_annotations",
                columns = listOf("request_id", "file_id"),
                referencedTable = "code_question_files",
                referencedColumns = listOf("request_id", "id"),
            ),
            foreignKey("code_question_usage", "course_id", "course_configs", "course_id"),
            foreignKey("code_question_course_usage", "course_id", "course_configs", "course_id"),
        )

    private fun foreignKey(
        table: String,
        column: String,
        referencedTable: String,
        referencedColumn: String,
    ) = foreignKey(table, listOf(column), referencedTable, listOf(referencedColumn))

    private fun foreignKey(
        table: String,
        columns: List<String>,
        referencedTable: String,
        referencedColumns: List<String>,
    ) = SchemaForeignKey(
        table = table,
        columns = columns,
        referencedTable = referencedTable,
        referencedColumns = referencedColumns,
        deleteRule = SchemaReferentialAction.CASCADE,
        updateRule = SchemaReferentialAction.RESTRICT,
    )

    private fun nonnegativeCheck(
        table: String,
        column: String,
    ) = SchemaCheck(
        table = table,
        name = "${table}_${column}_nonnegative",
        expression = "$column>=0",
    )
}

fun assertDatabaseSchemaMatchesContract(
    connection: Connection,
    dialect: SchemaMetadataDialect,
) {
    val identifiers = PhysicalIdentifierPolicy(dialect, DatabaseSchemaContract.quotedIdentifiers)
    val actualTables = tables(connection, dialect, identifiers)
    assertEquals(DatabaseSchemaContract.tables, actualTables, "tables")

    DatabaseSchemaContract.tables.forEach { table ->
        val physicalTable = identifiers.expectedPhysicalIdentifier(table)
        assertEquals(
            DatabaseSchemaContract.columnsByTable.getValue(table),
            columns(connection, dialect, identifiers, physicalTable),
            "$table columns",
        )
        val primaryKey = primaryKeyColumns(connection, dialect, identifiers, physicalTable)
        assertEquals(DatabaseSchemaContract.primaryKeys.getValue(table), primaryKey, "$table primary key")

        assertEquals(
            DatabaseSchemaContract.checks.filter { it.table == table }.sortedBy(SchemaCheck::name),
            checkConstraints(connection, dialect, identifiers, physicalTable, table).sortedBy(SchemaCheck::name),
            "$table check constraints",
        )

        val foreignKeys = importedForeignKeys(connection, dialect, identifiers, physicalTable, table)
        assertEquals(
            counts(DatabaseSchemaContract.foreignKeys.filter { it.table == table }),
            counts(foreignKeys.map(InspectedForeignKey::definition)),
            "$table foreign keys; physical foreign keys: $foreignKeys",
        )

        val inspectedIndexes = indexes(connection, dialect, identifiers, physicalTable, table)
        val remainingIndexes = inspectedIndexes.toMutableList()
        removeRequiredIndex(
            remainingIndexes,
            SchemaIndex(
                table = table,
                columns = primaryKey,
                unique = true,
                constraint = SchemaIndexConstraint.PRIMARY_KEY,
            ),
            "$table primary-key index",
        )

        DatabaseSchemaContract.indexes
            .filter { it.table == table }
            .forEach { expected ->
                removeRequiredIndex(remainingIndexes, expected, "$table declared index")
            }

        when (dialect.database) {
            SchemaDatabase.POSTGRESQL -> {
                assertEquals(emptyList(), remainingIndexes, "$table unexpected indexes")
            }

            SchemaDatabase.H2 -> {
                remainingIndexes.removeH2ForeignKeySupportIndexes(
                    connection = connection,
                    dialect = dialect,
                    physicalTable = physicalTable,
                    logicalTable = table,
                    foreignKeys = foreignKeys,
                    allIndexes = inspectedIndexes,
                )
                assertEquals(emptyList(), remainingIndexes, "$table unexpected indexes")
            }
        }
    }
}

private class PhysicalIdentifierPolicy(
    private val dialect: SchemaMetadataDialect,
    private val quotedIdentifiers: Set<String>,
) {
    fun logicalIdentifier(
        physicalIdentifier: String,
        description: String,
    ): String {
        val logicalIdentifier = physicalIdentifier.lowercase()
        val expectedPhysicalIdentifier = expectedPhysicalIdentifier(logicalIdentifier)
        assertEquals(expectedPhysicalIdentifier, physicalIdentifier, "$description physical identifier")
        return logicalIdentifier
    }

    fun expectedPhysicalIdentifier(logicalIdentifier: String): String =
        if (logicalIdentifier in quotedIdentifiers) {
            logicalIdentifier
        } else {
            dialect.physicalIdentifier(logicalIdentifier)
        }
}

private fun assertTableNamespace(
    rows: ResultSet,
    connection: Connection,
    dialect: SchemaMetadataDialect,
    description: String,
) {
    assertEquals(connection.catalog, rows.getString("TABLE_CAT"), "$description table catalog")
    assertEquals(dialect.schema, rows.getString("TABLE_SCHEM"), "$description table schema")
}

private fun tables(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    identifiers: PhysicalIdentifierPolicy,
): Set<String> =
    connection.metaData.getTables(null, dialect.schema, "%", arrayOf("BASE TABLE", "TABLE")).use { rows ->
        buildSet {
            while (rows.next()) {
                assertTableNamespace(rows, connection, dialect, "table")
                add(identifiers.logicalIdentifier(rows.getString("TABLE_NAME"), "table"))
            }
        }
    }

private fun columns(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    identifiers: PhysicalIdentifierPolicy,
    table: String,
): Map<String, SchemaColumn> =
    connection.metaData.getColumns(null, dialect.schema, table, "%").use { rows ->
        buildMap {
            while (rows.next()) {
                assertTableNamespace(rows, connection, dialect, "column")
                assertEquals(table, rows.getString("TABLE_NAME"), "column table")
                val name = identifiers.logicalIdentifier(rows.getString("COLUMN_NAME"), "column")
                val columnSize = rows.getInt("COLUMN_SIZE").let { if (rows.wasNull()) null else it }
                val type =
                    dialect.columnType(
                        jdbcType = rows.getInt("DATA_TYPE"),
                        typeName = rows.getString("TYPE_NAME"),
                        columnSize = columnSize,
                    )
                val previous =
                    put(
                        name,
                        SchemaColumn(
                            type = type,
                            nullable = columnNullable(rows.getInt("NULLABLE")),
                            maximumLength = columnSize.takeIf { type == SchemaColumnType.VARCHAR },
                            default = columnDefault(rows.getString("COLUMN_DEF")),
                            autoIncrement = metadataBoolean(rows.getString("IS_AUTOINCREMENT"), "auto-increment"),
                            generated = metadataBoolean(rows.getString("IS_GENERATEDCOLUMN"), "generated-column"),
                        ),
                    )
                check(previous == null) { "duplicate column metadata for $table.$name" }
            }
        }
    }

private fun columnNullable(value: Int): Boolean =
    when (value) {
        DatabaseMetaData.columnNoNulls -> false
        DatabaseMetaData.columnNullable -> true
        else -> error("database did not report column nullability")
    }

private fun columnDefault(raw: String?): SchemaColumnDefault {
    if (raw == null) return SchemaColumnDefault.None
    var normalized = raw.trim()
    while (normalized.startsWith("(") && normalized.endsWith(")")) {
        normalized = normalized.drop(1).dropLast(1).trim()
    }
    normalized = normalized.substringBefore("::").trim()
    return when (normalized.lowercase()) {
        "0" -> SchemaColumnDefault.Zero
        "false" -> SchemaColumnDefault.False
        else -> SchemaColumnDefault.Expression(normalized)
    }
}

private fun metadataBoolean(
    raw: String?,
    field: String,
): Boolean =
    when (raw?.uppercase()) {
        "YES" -> true
        "NO" -> false
        else -> error("database did not report $field metadata")
    }

private fun <T> counts(values: Iterable<T>): Map<T, Int> = values.groupingBy { it }.eachCount()

private fun MutableList<InspectedIndex>.removeH2ForeignKeySupportIndexes(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    physicalTable: String,
    logicalTable: String,
    foreignKeys: List<InspectedForeignKey>,
    allIndexes: List<InspectedIndex>,
) {
    val supportIndexNames = h2ForeignKeySupportIndexNames(connection, dialect, physicalTable)
    assertEquals(
        foreignKeys.map(InspectedForeignKey::name).toSet(),
        supportIndexNames.keys,
        "$logicalTable H2 foreign-key support indexes",
    )
    foreignKeys.forEach { foreignKey ->
        val indexName =
            assertNotNull(
                supportIndexNames.getValue(foreignKey.name),
                "${foreignKey.name} has no H2 support index",
            )
        val inspected =
            assertNotNull(
                allIndexes.singleOrNull { it.name == indexName },
                "${foreignKey.name} references missing H2 index $indexName",
            )
        assertEquals(
            foreignKey.definition.columns,
            inspected.definition.columns.take(foreignKey.definition.columns.size),
            "${foreignKey.name} H2 support-index prefix",
        )
        if (inspected in this) {
            assertEquals(
                SchemaIndex(table = logicalTable, columns = foreignKey.definition.columns),
                inspected.definition,
                "${foreignKey.name} implicit H2 support index",
            )
            assertTrue(
                remove(inspected),
                "${foreignKey.name} H2 support index $indexName was already consumed",
            )
        }
    }
}

private fun h2ForeignKeySupportIndexNames(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    physicalTable: String,
): Map<String, String?> =
    connection
        .prepareStatement(
            """
            SELECT CONSTRAINT_NAME, INDEX_CATALOG, INDEX_SCHEMA, INDEX_NAME
            FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
            WHERE TABLE_SCHEMA = ?
              AND TABLE_NAME = ?
              AND CONSTRAINT_TYPE = 'FOREIGN KEY'
            """.trimIndent(),
        ).use { statement ->
            statement.setString(1, dialect.schema)
            statement.setString(2, physicalTable)
            statement.executeQuery().use { rows ->
                buildMap {
                    while (rows.next()) {
                        val constraintName = rows.getString("CONSTRAINT_NAME")
                        val indexName = rows.getString("INDEX_NAME")
                        if (indexName != null) {
                            assertEquals(
                                connection.catalog,
                                rows.getString("INDEX_CATALOG"),
                                "$constraintName support-index catalog",
                            )
                            assertEquals(
                                dialect.schema,
                                rows.getString("INDEX_SCHEMA"),
                                "$constraintName support-index schema",
                            )
                        }
                        check(constraintName !in this) { "duplicate H2 foreign-key constraint $constraintName" }
                        put(constraintName, indexName)
                    }
                }
            }
        }

private fun primaryKeyColumns(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    identifiers: PhysicalIdentifierPolicy,
    table: String,
): List<String> =
    connection.metaData.getPrimaryKeys(null, dialect.schema, table).use { rows ->
        buildList {
            val columns = mutableListOf<Pair<Int, String>>()
            while (rows.next()) {
                assertTableNamespace(rows, connection, dialect, "primary key")
                assertEquals(table, rows.getString("TABLE_NAME"), "primary-key table")
                columns +=
                    rows.getInt("KEY_SEQ") to
                    identifiers.logicalIdentifier(rows.getString("COLUMN_NAME"), "primary-key column")
            }
            addAll(columns.sortedBy(Pair<Int, String>::first).map(Pair<Int, String>::second))
        }
    }

private fun checkConstraints(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    identifiers: PhysicalIdentifierPolicy,
    physicalTable: String,
    logicalTable: String,
): List<SchemaCheck> {
    val query =
        when (dialect.database) {
            SchemaDatabase.H2 -> {
                """
                SELECT table_constraint.CONSTRAINT_CATALOG,
                       table_constraint.CONSTRAINT_SCHEMA,
                       table_constraint.CONSTRAINT_NAME,
                       table_constraint.TABLE_CATALOG,
                       table_constraint.TABLE_SCHEMA,
                       table_constraint.TABLE_NAME,
                       check_constraint.CHECK_CLAUSE
                FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS AS table_constraint
                JOIN INFORMATION_SCHEMA.CHECK_CONSTRAINTS AS check_constraint
                  ON check_constraint.CONSTRAINT_CATALOG = table_constraint.CONSTRAINT_CATALOG
                 AND check_constraint.CONSTRAINT_SCHEMA = table_constraint.CONSTRAINT_SCHEMA
                 AND check_constraint.CONSTRAINT_NAME = table_constraint.CONSTRAINT_NAME
                WHERE table_constraint.TABLE_SCHEMA = ?
                  AND table_constraint.TABLE_NAME = ?
                  AND table_constraint.CONSTRAINT_TYPE = 'CHECK'
                """.trimIndent()
            }

            SchemaDatabase.POSTGRESQL -> {
                """
                SELECT current_database() AS constraint_catalog,
                       namespace.nspname AS constraint_schema,
                       constraint_row.conname AS constraint_name,
                       current_database() AS table_catalog,
                       namespace.nspname AS table_schema,
                       table_class.relname AS table_name,
                       pg_catalog.pg_get_expr(
                           constraint_row.conbin,
                           constraint_row.conrelid,
                           true
                       ) AS check_clause
                FROM pg_catalog.pg_constraint AS constraint_row
                JOIN pg_catalog.pg_class AS table_class
                  ON table_class.oid = constraint_row.conrelid
                JOIN pg_catalog.pg_namespace AS namespace
                  ON namespace.oid = table_class.relnamespace
                WHERE namespace.nspname = ?
                  AND table_class.relname = ?
                  AND constraint_row.contype = 'c'
                """.trimIndent()
            }
        }

    return connection.prepareStatement(query).use { statement ->
        statement.setString(1, dialect.schema)
        statement.setString(2, physicalTable)
        statement.executeQuery().use { rows ->
            buildList {
                val names = mutableSetOf<String>()
                while (rows.next()) {
                    val physicalName = rows.getString("CONSTRAINT_NAME")
                    val name = identifiers.logicalIdentifier(physicalName, "check-constraint")
                    assertEquals(connection.catalog, rows.getString("CONSTRAINT_CATALOG"), "$name constraint catalog")
                    assertEquals(dialect.schema, rows.getString("CONSTRAINT_SCHEMA"), "$name constraint schema")
                    assertEquals(connection.catalog, rows.getString("TABLE_CATALOG"), "$name table catalog")
                    assertEquals(dialect.schema, rows.getString("TABLE_SCHEMA"), "$name table schema")
                    assertEquals(physicalTable, rows.getString("TABLE_NAME"), "$name table")
                    check(names.add(name)) { "duplicate check constraint $name on $logicalTable" }
                    add(
                        SchemaCheck(
                            table = logicalTable,
                            name = name,
                            expression = canonicalCheckExpression(rows.getString("CHECK_CLAUSE")),
                        ),
                    )
                }
            }
        }
    }
}

private fun canonicalCheckExpression(raw: String): String {
    var expression =
        raw
            .lowercase()
            .replace("\"", "")
            .replace(Regex("""\s+"""), "")
            .replace(Regex("""cast\(0as(?:bigint|integer)\)"""), "0")
            .replace(Regex("""(?:\(0\)|0)::(?:bigint|integer)"""), "0")
    while (hasSingleEnclosingParentheses(expression)) {
        expression = expression.drop(1).dropLast(1)
    }
    return expression
}

private fun hasSingleEnclosingParentheses(expression: String): Boolean {
    if (expression.length < 2 || expression.first() != '(' || expression.last() != ')') return false
    var depth = 0
    expression.forEachIndexed { index, character ->
        when (character) {
            '(' -> depth += 1
            ')' -> depth -= 1
        }
        if (depth == 0 && index != expression.lastIndex) return false
        if (depth < 0) return false
    }
    return depth == 0
}

private data class InspectedIndex(
    val name: String,
    val definition: SchemaIndex,
)

private data class InspectedIndexColumn(
    val position: Int,
    val column: String,
    val direction: SchemaIndexDirection,
)

private fun indexType(value: Short): SchemaIndexType =
    when (value) {
        DatabaseMetaData.tableIndexClustered -> SchemaIndexType.CLUSTERED
        DatabaseMetaData.tableIndexHashed -> SchemaIndexType.HASHED
        DatabaseMetaData.tableIndexOther -> SchemaIndexType.OTHER
        else -> error("unsupported index type $value")
    }

private fun indexDirection(value: String?): SchemaIndexDirection =
    when (value) {
        "A" -> SchemaIndexDirection.ASCENDING
        "D" -> SchemaIndexDirection.DESCENDING
        null -> SchemaIndexDirection.NOT_ORDERED
        else -> error("unsupported index direction $value")
    }

private fun indexConstraints(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    physicalTable: String,
): Map<String, SchemaIndexConstraint> =
    when (dialect.database) {
        SchemaDatabase.H2 -> {
            connection
                .prepareStatement(
                    """
                    SELECT TABLE_CATALOG, TABLE_SCHEMA, TABLE_NAME, INDEX_NAME, CONSTRAINT_TYPE
                    FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
                    WHERE TABLE_SCHEMA = ?
                      AND TABLE_NAME = ?
                      AND CONSTRAINT_TYPE IN ('PRIMARY KEY', 'UNIQUE')
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, dialect.schema)
                    statement.setString(2, physicalTable)
                    statement.executeQuery().use { rows ->
                        buildMap {
                            while (rows.next()) {
                                assertEquals(connection.catalog, rows.getString("TABLE_CATALOG"), "index-constraint catalog")
                                assertEquals(dialect.schema, rows.getString("TABLE_SCHEMA"), "index-constraint schema")
                                assertEquals(physicalTable, rows.getString("TABLE_NAME"), "index-constraint table")
                                putIndexConstraint(
                                    rows.getString("INDEX_NAME"),
                                    indexConstraint(rows.getString("CONSTRAINT_TYPE")),
                                )
                            }
                        }
                    }
                }
        }

        SchemaDatabase.POSTGRESQL -> {
            connection
                .prepareStatement(
                    """
                    SELECT current_database() AS table_catalog,
                           namespace.nspname AS table_schema,
                           table_class.relname AS table_name,
                           index_class.relname AS index_name,
                           CASE constraint_row.contype
                               WHEN 'p' THEN 'PRIMARY KEY'
                               WHEN 'u' THEN 'UNIQUE'
                           END AS constraint_type
                    FROM pg_catalog.pg_constraint AS constraint_row
                    JOIN pg_catalog.pg_class AS table_class
                      ON table_class.oid = constraint_row.conrelid
                    JOIN pg_catalog.pg_namespace AS namespace
                      ON namespace.oid = table_class.relnamespace
                    JOIN pg_catalog.pg_class AS index_class
                      ON index_class.oid = constraint_row.conindid
                    WHERE namespace.nspname = ?
                      AND table_class.relname = ?
                      AND constraint_row.contype IN ('p', 'u')
                    """.trimIndent(),
                ).use { statement ->
                    statement.setString(1, dialect.schema)
                    statement.setString(2, physicalTable)
                    statement.executeQuery().use { rows ->
                        buildMap {
                            while (rows.next()) {
                                assertEquals(connection.catalog, rows.getString("TABLE_CATALOG"), "index-constraint catalog")
                                assertEquals(dialect.schema, rows.getString("TABLE_SCHEMA"), "index-constraint schema")
                                assertEquals(physicalTable, rows.getString("TABLE_NAME"), "index-constraint table")
                                putIndexConstraint(
                                    rows.getString("INDEX_NAME"),
                                    indexConstraint(rows.getString("CONSTRAINT_TYPE")),
                                )
                            }
                        }
                    }
                }
        }
    }

private fun MutableMap<String, SchemaIndexConstraint>.putIndexConstraint(
    indexName: String,
    constraint: SchemaIndexConstraint,
) {
    val previous = put(indexName, constraint)
    check(previous == null || previous == constraint) {
        "index $indexName backs both $previous and $constraint constraints"
    }
}

private fun indexConstraint(value: String): SchemaIndexConstraint =
    when (value) {
        "PRIMARY KEY" -> SchemaIndexConstraint.PRIMARY_KEY
        "UNIQUE" -> SchemaIndexConstraint.UNIQUE
        else -> error("unsupported index constraint $value")
    }

private fun removeRequiredIndex(
    indexes: MutableList<InspectedIndex>,
    expected: SchemaIndex,
    description: String,
): InspectedIndex {
    val match = indexes.indexOfFirst { it.definition == expected }
    assertTrue(match >= 0, "$description missing $expected; physical indexes: $indexes")
    return indexes.removeAt(match)
}

private fun indexes(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    identifiers: PhysicalIdentifierPolicy,
    physicalTable: String,
    logicalTable: String,
): List<InspectedIndex> {
    val constraintsByIndex = indexConstraints(connection, dialect, physicalTable)
    return connection.metaData.getIndexInfo(null, dialect.schema, physicalTable, false, false).use { rows ->
        val columnsByIndex = mutableMapOf<String, MutableList<InspectedIndexColumn>>()
        val uniquenessByIndex = mutableMapOf<String, Boolean>()
        val typeByIndex = mutableMapOf<String, SchemaIndexType>()
        val predicateByIndex = mutableMapOf<String, String?>()
        while (rows.next()) {
            if (rows.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic) continue
            assertTableNamespace(rows, connection, dialect, "index")
            assertEquals(physicalTable, rows.getString("TABLE_NAME"), "index table")
            val name = requireNotNull(rows.getString("INDEX_NAME")) { "unnamed index on $logicalTable" }
            val physicalColumn = requireNotNull(rows.getString("COLUMN_NAME")) { "expression index $name on $logicalTable" }
            columnsByIndex.getOrPut(name) { mutableListOf() } +=
                InspectedIndexColumn(
                    position = rows.getInt("ORDINAL_POSITION"),
                    column = identifiers.logicalIdentifier(physicalColumn, "index column"),
                    direction = indexDirection(rows.getString("ASC_OR_DESC")),
                )
            val unique = !rows.getBoolean("NON_UNIQUE")
            check(uniquenessByIndex.putIfAbsent(name, unique) in setOf(null, unique)) {
                "inconsistent uniqueness metadata for $logicalTable index $name"
            }
            val type = indexType(rows.getShort("TYPE"))
            check(typeByIndex.putIfAbsent(name, type) in setOf(null, type)) {
                "inconsistent type metadata for $logicalTable index $name"
            }
            val predicate = rows.getString("FILTER_CONDITION")?.trim()?.takeIf(String::isNotEmpty)
            if (name in predicateByIndex) {
                check(predicateByIndex.getValue(name) == predicate) {
                    "inconsistent predicate metadata for $logicalTable index $name"
                }
            } else {
                predicateByIndex[name] = predicate
            }
        }
        columnsByIndex.map { (name, columns) ->
            val ordered = columns.sortedBy(InspectedIndexColumn::position)
            InspectedIndex(
                name = name,
                definition =
                    SchemaIndex(
                        table = logicalTable,
                        columns = ordered.map(InspectedIndexColumn::column),
                        unique = uniquenessByIndex.getValue(name),
                        type = typeByIndex.getValue(name),
                        directions = ordered.map(InspectedIndexColumn::direction),
                        predicate = predicateByIndex.getValue(name),
                        constraint = constraintsByIndex[name] ?: SchemaIndexConstraint.NONE,
                    ),
            )
        }
    }
}

private data class InspectedForeignKey(
    val name: String,
    val definition: SchemaForeignKey,
)

private data class ForeignKeyColumn(
    val sequence: Int,
    val column: String,
    val referencedColumn: String,
    val referencedTable: String,
    val deleteRule: SchemaReferentialAction,
    val updateRule: SchemaReferentialAction,
    val deferrability: SchemaForeignKeyDeferrability,
)

private fun importedForeignKeys(
    connection: Connection,
    dialect: SchemaMetadataDialect,
    identifiers: PhysicalIdentifierPolicy,
    physicalTable: String,
    logicalTable: String,
): List<InspectedForeignKey> =
    connection.metaData.getImportedKeys(null, dialect.schema, physicalTable).use { rows ->
        val columnsByForeignKey = mutableMapOf<String, MutableList<ForeignKeyColumn>>()
        while (rows.next()) {
            val name = requireNotNull(rows.getString("FK_NAME")) { "unnamed foreign key on $logicalTable" }
            assertEquals(connection.catalog, rows.getString("FKTABLE_CAT"), "$name foreign-key catalog")
            assertEquals(dialect.schema, rows.getString("FKTABLE_SCHEM"), "$name foreign-key schema")
            assertEquals(physicalTable, rows.getString("FKTABLE_NAME"), "$name foreign-key table")
            assertEquals(connection.catalog, rows.getString("PKTABLE_CAT"), "$name referenced catalog")
            assertEquals(dialect.schema, rows.getString("PKTABLE_SCHEM"), "$name referenced schema")
            columnsByForeignKey.getOrPut(name) { mutableListOf() } +=
                ForeignKeyColumn(
                    sequence = rows.getInt("KEY_SEQ"),
                    column = identifiers.logicalIdentifier(rows.getString("FKCOLUMN_NAME"), "foreign-key column"),
                    referencedColumn =
                        identifiers.logicalIdentifier(rows.getString("PKCOLUMN_NAME"), "referenced column"),
                    referencedTable =
                        identifiers.logicalIdentifier(rows.getString("PKTABLE_NAME"), "referenced table"),
                    deleteRule = referentialAction(rows.getInt("DELETE_RULE")),
                    updateRule = referentialAction(rows.getInt("UPDATE_RULE")),
                    deferrability = foreignKeyDeferrability(rows.getInt("DEFERRABILITY")),
                )
        }
        columnsByForeignKey.map { (name, columns) ->
            val ordered = columns.sortedBy(ForeignKeyColumn::sequence)
            val referencedTables = ordered.map(ForeignKeyColumn::referencedTable).distinct()
            val deleteRules = ordered.map(ForeignKeyColumn::deleteRule).distinct()
            val updateRules = ordered.map(ForeignKeyColumn::updateRule).distinct()
            val deferrabilities = ordered.map(ForeignKeyColumn::deferrability).distinct()
            check(referencedTables.size == 1) { "foreign key $name references multiple tables" }
            check(deleteRules.size == 1) { "foreign key $name has inconsistent delete rules" }
            check(updateRules.size == 1) { "foreign key $name has inconsistent update rules" }
            check(deferrabilities.size == 1) { "foreign key $name has inconsistent deferrability" }
            InspectedForeignKey(
                name = name,
                definition =
                    SchemaForeignKey(
                        table = logicalTable,
                        columns = ordered.map(ForeignKeyColumn::column),
                        referencedTable = referencedTables.single(),
                        referencedColumns = ordered.map(ForeignKeyColumn::referencedColumn),
                        deleteRule = deleteRules.single(),
                        updateRule = updateRules.single(),
                        deferrability = deferrabilities.single(),
                    ),
            )
        }
    }

private fun referentialAction(value: Int): SchemaReferentialAction =
    when (value) {
        DatabaseMetaData.importedKeyCascade -> SchemaReferentialAction.CASCADE
        DatabaseMetaData.importedKeyNoAction -> SchemaReferentialAction.NO_ACTION
        DatabaseMetaData.importedKeyRestrict -> SchemaReferentialAction.RESTRICT
        DatabaseMetaData.importedKeySetDefault -> SchemaReferentialAction.SET_DEFAULT
        DatabaseMetaData.importedKeySetNull -> SchemaReferentialAction.SET_NULL
        else -> error("unsupported foreign-key action $value")
    }

private fun foreignKeyDeferrability(value: Int): SchemaForeignKeyDeferrability =
    when (value) {
        DatabaseMetaData.importedKeyInitiallyDeferred -> SchemaForeignKeyDeferrability.INITIALLY_DEFERRED
        DatabaseMetaData.importedKeyInitiallyImmediate -> SchemaForeignKeyDeferrability.INITIALLY_IMMEDIATE
        DatabaseMetaData.importedKeyNotDeferrable -> SchemaForeignKeyDeferrability.NOT_DEFERRABLE
        else -> error("unsupported foreign-key deferrability $value")
    }
