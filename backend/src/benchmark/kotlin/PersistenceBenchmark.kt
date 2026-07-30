package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfiguration
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.CourseGrader
import fi.aalto.cs.hanami.courses.CourseTemplateSettings
import fi.aalto.cs.hanami.feedback.DEFAULT_STAFF_DOCUMENT_PAGE_SIZE
import fi.aalto.cs.hanami.feedback.DocumentStore
import fi.aalto.cs.hanami.feedback.StaffDocumentDirection
import fi.aalto.cs.hanami.feedback.StaffDocumentPageQuery
import fi.aalto.cs.hanami.feedback.StaffDocumentSort
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.grading.GradingAssignmentStore
import fi.aalto.cs.hanami.grading.MAX_GRADING_PAGE_SIZE
import fi.aalto.cs.hanami.grading.Rubric
import fi.aalto.cs.hanami.grading.RubricStore
import fi.aalto.cs.hanami.manualgrading.CapabilityCipher
import fi.aalto.cs.hanami.manualgrading.MAX_MANUAL_GRADING_PAGE_SIZE
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityStore
import fi.aalto.cs.hanami.persistence.DatabaseSettings
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.preferences.UserPreferencesStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.Locale
import kotlin.math.ceil
import kotlin.system.measureNanoTime

private const val BENCHMARK_COURSE_ID = 9_000_000_001L
private const val SYNTHETIC_BASE_TIME_MILLIS = 1_750_000_000_000L
private const val FUTURE_EXPIRY_MILLIS = 4_000_000_000_000L
private val reportJson = Json { prettyPrint = true }

@Volatile
private var benchmarkSink = 0

@Serializable
private data class BenchmarkConfig(
    val students: Int,
    val exercises: Int,
    val documentsPerStudent: Int,
    val documentBytes: Int,
    val manualCapabilities: Int,
    val warmups: Int,
    val repetitions: Int,
    val poolSize: Int,
    val verifyPlans: Boolean,
)

@Serializable
private data class BenchmarkMetric(
    val name: String,
    val rows: Int,
    val repetitions: Int,
    val minimumMs: Double,
    val p50Ms: Double,
    val p95Ms: Double,
    val maximumMs: Double,
)

@Serializable
private data class RelationSize(
    val relation: String,
    val rows: Long,
    val totalBytes: Long,
)

@Serializable
private data class BenchmarkReport(
    val config: BenchmarkConfig,
    val seedMs: Double,
    val relationSizes: List<RelationSize>,
    val metrics: List<BenchmarkMetric>,
    val queryPlans: Map<String, List<String>>,
)

fun main() {
    Locale.setDefault(Locale.ROOT)
    val config =
        BenchmarkConfig(
            students = envInt("BENCHMARK_STUDENTS", 20_000, 100, 250_000),
            exercises = envInt("BENCHMARK_EXERCISES", 20, 1, 100),
            documentsPerStudent = envInt("BENCHMARK_DOCUMENTS_PER_STUDENT", 3, 1, 20),
            documentBytes = envInt("BENCHMARK_DOCUMENT_BYTES", 4_096, 64, 65_536),
            manualCapabilities = envInt("BENCHMARK_MANUAL_CAPABILITIES", 100_000, 0, 5_000_000),
            warmups = envInt("BENCHMARK_WARMUPS", 2, 0, 20),
            repetitions = envInt("BENCHMARK_REPETITIONS", 8, 1, 100),
            poolSize = envInt("POSTGRES_POOL_SIZE", 10, 1, 100),
            verifyPlans = verifyPlans(),
        )
    require(config.students.toLong() * config.documentsPerStudent < 100_000_000_000) {
        "document count must fit the synthetic twelve-character document id"
    }

    val jdbcUrl = requireEnv("POSTGRES_URL")
    val databaseUser = requireEnv("POSTGRES_USER")
    val databasePassword = requireEnv("POSTGRES_PASSWORD")
    val databaseSettings =
        DatabaseSettings(
            jdbcUrl = jdbcUrl,
            user = databaseUser,
            password = databasePassword,
            poolSize = config.poolSize,
            allowInMemory = false,
        )

    Persistence.connect(databaseSettings).use { persistence ->
        val database = persistence.database

        fun connection(): Connection = DriverManager.getConnection(jdbcUrl, databaseUser, databasePassword)

        val courseRevision = resetBenchmarkCourse(database)
        val documents = DocumentStore(database)
        val assessments = AssessmentStore(database)
        val assignments = GradingAssignmentStore(database)
        val rubrics = RubricStore(database)
        val preferences = UserPreferencesStore(database)
        val manual =
            ManualGradingCapabilityStore(
                database,
                CapabilityCipher.fromSecret("benchmark-only-encryption-key-32-chars"),
            )

        val seedNanos =
            measureNanoTime {
                connection().use { connection -> seed(connection, config, courseRevision) }
                seedRubrics(rubrics, config.exercises, courseRevision)
            }
        val seedMs = seedNanos / 1_000_000.0
        val targetStudent = (config.students / 2).toLong().coerceAtLeast(1)
        val targetExercise = (config.exercises / 2).toLong().coerceAtLeast(1)
        val courseWideRepetitions = maxOf(3, config.repetitions / 2)

        val metrics =
            listOf(
                measure("documents.listStudentPage", config.warmups, config.repetitions) {
                    documents
                        .listStaffPage(
                            StaffDocumentPageQuery(
                                courseId = BENCHMARK_COURSE_ID,
                                ownerUserId = null,
                                studentId = targetStudent,
                                hasContent = null,
                                sort = StaffDocumentSort.MODIFIED,
                                direction = StaffDocumentDirection.DESC,
                                limit = DEFAULT_STAFF_DOCUMENT_PAGE_SIZE,
                                cursor = null,
                            ),
                        ).items.size
                },
                measure("documents.listStaffPage", config.warmups, config.repetitions) {
                    documents
                        .listStaffPage(
                            StaffDocumentPageQuery(
                                courseId = BENCHMARK_COURSE_ID,
                                ownerUserId = 1,
                                studentId = null,
                                hasContent = true,
                                sort = StaffDocumentSort.MODIFIED,
                                direction = StaffDocumentDirection.DESC,
                                limit = DEFAULT_STAFF_DOCUMENT_PAGE_SIZE,
                                cursor = null,
                            ),
                        ).items.size
                },
                measure("assessments.listReadyPage", config.warmups, config.repetitions) {
                    assessments.listReadyPage(BENCHMARK_COURSE_ID, targetExercise, null).items.size
                },
                measure("assignments.overviewSnapshot", 1, courseWideRepetitions) {
                    assignments
                        .overviewSnapshot(BENCHMARK_COURSE_ID)
                        .snapshot
                        .summary
                        .assigned
                },
                measure("assessments.listSentForStudentSummaryPage", config.warmups, config.repetitions) {
                    assessments.listSentForStudentSummaryPage(BENCHMARK_COURSE_ID, targetStudent, null).items.size
                },
                measure("assignments.listPage", config.warmups, config.repetitions) {
                    assignments
                        .listPage(BENCHMARK_COURSE_ID, targetExercise, MAX_GRADING_PAGE_SIZE, null)
                        .items
                        .size
                },
                measure("rubrics.get", config.warmups, config.repetitions) {
                    (1L..config.exercises.toLong()).count { rubrics.get(BENCHMARK_COURSE_ID, it) != null }
                },
                measure("manualGrading.listPage", config.warmups, config.repetitions) {
                    manual
                        .listPage(
                            BENCHMARK_COURSE_ID,
                            targetExercise,
                            cursor = null,
                            limit = MAX_MANUAL_GRADING_PAGE_SIZE,
                        ).items.size
                },
                measure("preferences.get", config.warmups, config.repetitions) {
                    preferences.get(targetStudent)
                    1
                },
                measure("assignments.bulkSet1000", 1, courseWideRepetitions) {
                    val count = minOf(config.students, 1_000)
                    assignments.bulkSet(
                        BENCHMARK_COURSE_ID,
                        targetExercise,
                        (1L..count.toLong()).map { it to (100L + it % 50) },
                        byUserId = 1,
                        expectedCourseRevision = courseRevision,
                    )
                    count
                },
            )

        val plans =
            connection().use { connection ->
                queryPlans(connection, targetStudent, targetExercise)
            }
        if (config.verifyPlans) {
            requirePlan(plans, "documents.student", "documents_course_student_updated")
            requirePlan(plans, "documents.staff", "documents_owner_modified_page")
            requirePlan(plans, "assessment.member", "assessment_members_course_id_member_id")
            requirePlan(plans, "assignments.grader", "grading_assignments_assignee_page_idx")
            requirePlan(plans, "manual.expiry", "manual_grading_capabilities_state_expires_at_millis")
            requirePlan(plans, "manual.page", "manual_grading_exercise_page_idx")
        }

        val relationSizes = connection().use(::relationSizes)
        val report = BenchmarkReport(config, seedMs, relationSizes, metrics, plans)
        val output = Path.of(System.getenv("BENCHMARK_REPORT") ?: "build/reports/persistence-benchmark.json")
        Files.createDirectories(output.toAbsolutePath().parent)
        Files.writeString(output, reportJson.encodeToString(report) + "\n")
        printSummary(report, output.toAbsolutePath())
    }
}

private fun resetBenchmarkCourse(database: org.jetbrains.exposed.v1.jdbc.Database): Long {
    val courses = CourseConfigurationRepository(database)
    courses.find(BENCHMARK_COURSE_ID)?.let { check(courses.delete(BENCHMARK_COURSE_ID, it.revision)) }
    return courses
        .create(
            CourseConfiguration(
                id = BENCHMARK_COURSE_ID,
                slug = "persistence-benchmark",
                name = "Persistence benchmark",
                languages = listOf("en"),
                highlightLanguages = emptyList(),
                templates = CourseTemplateSettings.automatic(),
                graders =
                    (100L..149L).map { userId ->
                        CourseGrader(userId = userId, languages = listOf("en"))
                    },
            ),
        ).revision
}

private fun seed(
    connection: Connection,
    config: BenchmarkConfig,
    courseRevision: Long,
) {
    connection.autoCommit = false
    try {
        connection.createStatement().use { statement ->
            statement.execute(
                "TRUNCATE documents, assessment_members, assessments, " +
                    "grading_assignments, rubrics, manual_grading_capabilities, user_preferences",
            )
            val documentCount = config.students.toLong() * config.documentsPerStudent
            statement.executeUpdate(
                """
                INSERT INTO documents
                    (id, course_id, student_id, author_user_id, content, title, comment_count,
                     student_comment_count, has_content, shared_with_student, updated_at_millis)
                SELECT 'D' || lpad(n::text, 11, '0'), $BENCHMARK_COURSE_ID,
                    ((n - 1) % ${config.students}) + 1, 100 + (n % 50),
                    repeat('x', ${config.documentBytes}),
                    'Synthetic document ' || n, (n % 12)::integer,
                    (n % 12)::integer, true, n % 4 = 0,
                    $SYNTHETIC_BASE_TIME_MILLIS + n
                FROM generate_series(1, $documentCount) AS n
                """.trimIndent(),
            )
            val assessmentCount = config.students.toLong() * config.exercises
            statement.executeUpdate(
                """
                INSERT INTO assessments
                    (course_id, exercise_id, student_id, content, status, grader_user_id,
                     sent_at_millis, sent_by_user_id, revision, sending,
                     claimed_at_millis, claim_owner)
                SELECT $BENCHMARK_COURSE_ID, ((n - 1) / ${config.students}) + 1,
                    ((n - 1) % ${config.students}) + 1,
                    jsonb_build_object(
                        'submissionId', 10000000 + n,
                        'memberIds', jsonb_build_array(((n - 1) % ${config.students}) + 1),
                        'rubricSnapshot', jsonb_build_object(
                            'title', 'Synthetic rubric ' || (((n - 1) / ${config.students}) + 1),
                            'type', 'points',
                            'aggregation', 'sum',
                            'categories', jsonb_build_array(
                                jsonb_build_object(
                                    'id', 'Category0001',
                                    'title', jsonb_build_object('en', 'Correctness'),
                                    'maxPoints', 10
                                )
                            )
                        ),
                        'feedbackLanguage', 'en',
                        'selections', '{}'::jsonb,
                        'fileAnnotations', '{}'::jsonb,
                        'generalFeedback', 'Synthetic assessment',
                        'staffNotes', '',
                        'finalGrade', (n % 6)::integer
                    )::text,
                    CASE n % 3 WHEN 0 THEN 'SENT' WHEN 1 THEN 'READY' ELSE 'DRAFT' END,
                    100 + (n % 50),
                    CASE WHEN n % 3 = 0 THEN $SYNTHETIC_BASE_TIME_MILLIS + n END,
                    CASE WHEN n % 3 = 0 THEN 1 END,
                    gen_random_uuid()::text, false, NULL, NULL
                FROM generate_series(1, $assessmentCount) AS n
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                INSERT INTO assessment_members (course_id, exercise_id, student_id, member_id)
                SELECT course_id, exercise_id, student_id, student_id
                FROM assessments WHERE course_id = $BENCHMARK_COURSE_ID
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                INSERT INTO assessment_members (course_id, exercise_id, student_id, member_id)
                SELECT course_id, exercise_id, student_id,
                    CASE WHEN student_id = ${config.students} THEN 1 ELSE student_id + 1 END
                FROM assessments
                WHERE course_id = $BENCHMARK_COURSE_ID AND student_id % 10 = 0
                """.trimIndent(),
            )
            statement.executeUpdate(
                """
                INSERT INTO grading_assignments
                    (course_id, exercise_id, student_id, assignee_user_id,
                     assigned_by_user_id, updated_at_millis, revision)
                SELECT $BENCHMARK_COURSE_ID, ((n - 1) / ${config.students}) + 1,
                    ((n - 1) % ${config.students}) + 1,
                    100 + (n % 50), 1, $SYNTHETIC_BASE_TIME_MILLIS + n,
                    gen_random_uuid()::text
                FROM generate_series(1, $assessmentCount) AS n
                """.trimIndent(),
            )
            if (config.manualCapabilities > 0) {
                statement.executeUpdate(
                    """
                    INSERT INTO manual_grading_capabilities
                        (registration_key, course_id, course_revision, exercise_id, submission_id, callback_url,
                         encrypted_capability, archive_sha256, filename, submitter_ids, origin,
                         state, points, max_points, payload_digest, expires_at_millis,
                         completed_at_millis, delivery_lease_owner, delivery_lease_expires_at_millis)
                    SELECT 'benchmark-' || n, $BENCHMARK_COURSE_ID, $courseRevision,
                        ((n - 1) % ${config.exercises}) + 1, 20000000 + n,
                        'https://grader.invalid/callback', 'not-read-by-list-query',
                        repeat('a', 64), 'submission-' || n || '.zip',
                        jsonb_build_array(((n - 1) % ${config.students}) + 1)::text,
                        'LIVE', 'ACTIVE', NULL, NULL, NULL,
                        $FUTURE_EXPIRY_MILLIS + n, NULL, NULL, NULL
                    FROM generate_series(1, ${config.manualCapabilities}) AS n
                    """.trimIndent(),
                )
            }
            statement.executeUpdate(
                """
                INSERT INTO user_preferences
                    (user_id, locale, theme_mode, code_theme_mode, light_code_theme,
                     dark_code_theme, filters, updated_at_millis)
                SELECT n, CASE WHEN n % 2 = 0 THEN 'en' ELSE 'fi' END,
                    'system', 'system', 'vitesse-light', 'vitesse-black',
                    '{"course:benchmark":{"status":"all"}}', $SYNTHETIC_BASE_TIME_MILLIS + n
                FROM generate_series(1, ${config.students}) AS n
                """.trimIndent(),
            )
            statement.execute("ANALYZE")
        }
        connection.commit()
    } catch (error: Throwable) {
        connection.rollback()
        throw error
    } finally {
        connection.autoCommit = true
    }
}

private fun seedRubrics(
    store: RubricStore,
    exercises: Int,
    courseRevision: Long,
) {
    for (exercise in 1..exercises) {
        store.put(
            BENCHMARK_COURSE_ID,
            exercise.toLong(),
            Rubric(
                title = "Synthetic rubric $exercise",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories =
                    listOf(
                        Rubric.Category("Category0001", mapOf("en" to "Correctness"), 10),
                        Rubric.Category("Category0002", mapOf("en" to "Code quality"), 5),
                    ),
            ),
            updatedByUserId = 1,
            expectedRevision = null,
            expectedCourseRevision = courseRevision,
        )
    }
}

private fun measure(
    name: String,
    warmups: Int,
    repetitions: Int,
    block: () -> Int,
): BenchmarkMetric {
    repeat(warmups) { benchmarkSink = block() }
    var rows = 0
    val samples =
        List(repetitions) {
            measureNanoTime {
                rows = block()
                benchmarkSink = rows
            } / 1_000_000.0
        }.sorted()
    return BenchmarkMetric(
        name = name,
        rows = rows,
        repetitions = repetitions,
        minimumMs = samples.first(),
        p50Ms = percentile(samples, 0.50),
        p95Ms = percentile(samples, 0.95),
        maximumMs = samples.last(),
    )
}

private fun percentile(
    samples: List<Double>,
    percentile: Double,
): Double = samples[(ceil(samples.size * percentile).toInt() - 1).coerceIn(samples.indices)]

private fun queryPlans(
    connection: Connection,
    studentId: Long,
    exerciseId: Long,
): Map<String, List<String>> =
    linkedMapOf(
        "documents.student" to
            explain(
                connection,
                "SELECT id, student_id, author_user_id, title, comment_count, " +
                    "has_content, shared_with_student, updated_at_millis FROM documents " +
                    "WHERE course_id = $BENCHMARK_COURSE_ID " +
                    "AND student_id = $studentId ORDER BY updated_at_millis DESC",
            ),
        "documents.staff" to
            explain(
                connection,
                "SELECT id, student_id, title, comment_count, shared_with_student, updated_at_millis " +
                    "FROM documents WHERE course_id = $BENCHMARK_COURSE_ID " +
                    "AND author_user_id = 125 AND has_content = true " +
                    "ORDER BY updated_at_millis DESC, id DESC LIMIT ${DEFAULT_STAFF_DOCUMENT_PAGE_SIZE + 1}",
            ),
        "assessment.member" to
            explain(
                connection,
                "SELECT exercise_id, student_id FROM assessment_members WHERE course_id = $BENCHMARK_COURSE_ID " +
                    "AND member_id = $studentId",
            ),
        "assignments.grader" to
            explain(
                connection,
                "SELECT exercise_id, student_id FROM grading_assignments WHERE course_id = $BENCHMARK_COURSE_ID " +
                    "AND assignee_user_id = 125",
            ),
        "manual.expiry" to
            explain(
                connection,
                "SELECT registration_key FROM manual_grading_capabilities " +
                    "WHERE state = 'ACTIVE' AND expires_at_millis <= $SYNTHETIC_BASE_TIME_MILLIS",
            ),
        "manual.page" to
            explain(
                connection,
                "SELECT registration_key, submission_id FROM manual_grading_capabilities " +
                    "WHERE course_id = $BENCHMARK_COURSE_ID AND exercise_id = $exerciseId " +
                    "ORDER BY submission_id ASC, registration_key ASC " +
                    "LIMIT ${MAX_MANUAL_GRADING_PAGE_SIZE + 1}",
            ),
        "assessments.ready" to
            explain(
                connection,
                "SELECT * FROM assessments WHERE course_id = $BENCHMARK_COURSE_ID AND exercise_id = $exerciseId " +
                    "AND status = 'READY' AND sending = false",
            ),
    )

private fun explain(
    connection: Connection,
    sql: String,
): List<String> =
    connection.createStatement().use { statement ->
        statement.executeQuery("EXPLAIN (ANALYZE, BUFFERS) $sql").use { rows ->
            buildList { while (rows.next()) add(rows.getString(1)) }
        }
    }

private fun requirePlan(
    plans: Map<String, List<String>>,
    name: String,
    index: String,
) {
    check(plans.getValue(name).any { index in it }) {
        "$name did not use expected index $index:\n${plans.getValue(name).joinToString("\n")}"
    }
}

private fun relationSizes(connection: Connection): List<RelationSize> {
    val sql =
        """
        SELECT 'documents', count(*), pg_total_relation_size('documents'::regclass) FROM documents
        UNION ALL
        SELECT 'assessments', count(*), pg_total_relation_size('assessments'::regclass) FROM assessments
        UNION ALL
        SELECT 'assessment_members', count(*), pg_total_relation_size('assessment_members'::regclass) FROM assessment_members
        UNION ALL
        SELECT 'grading_assignments', count(*), pg_total_relation_size('grading_assignments'::regclass) FROM grading_assignments
        UNION ALL
        SELECT 'manual_grading_capabilities', count(*), pg_total_relation_size('manual_grading_capabilities'::regclass)
        FROM manual_grading_capabilities
        UNION ALL
        SELECT 'user_preferences', count(*), pg_total_relation_size('user_preferences'::regclass) FROM user_preferences
        """.trimIndent()
    return connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { rows ->
            buildList {
                while (rows.next()) {
                    add(RelationSize(rows.getString(1), rows.getLong(2), rows.getLong(3)))
                }
            }
        }
    }
}

private fun printSummary(
    report: BenchmarkReport,
    output: Path,
) {
    println()
    println("Hanami high-volume persistence benchmark")
    println("Seeded in ${format(report.seedMs)} ms")
    println("Operation                              rows       p50 ms       p95 ms       max ms")
    for (metric in report.metrics) {
        println(
            metric.name.padEnd(36) +
                metric.rows.toString().padStart(8) +
                format(metric.p50Ms).padStart(13) +
                format(metric.p95Ms).padStart(13) +
                format(metric.maximumMs).padStart(13),
        )
    }
    println()
    println("Relations: " + report.relationSizes.joinToString { "${it.relation}=${it.rows}" })
    if (report.config.verifyPlans) println("Expected selective indexes were used.")
    println("JSON report: $output")
}

private fun format(value: Double): String = "%.2f".format(value)

private fun envInt(
    name: String,
    default: Int,
    minimum: Int,
    maximum: Int,
): Int {
    val value = System.getenv(name)?.toIntOrNull() ?: default
    require(value in minimum..maximum) { "$name must be between $minimum and $maximum" }
    return value
}

private fun verifyPlans(): Boolean {
    val raw = System.getenv("BENCHMARK_VERIFY_PLANS") ?: return true
    return requireNotNull(raw.toBooleanStrictOrNull()) { "BENCHMARK_VERIFY_PLANS must be true or false" }
}

private fun requireEnv(name: String): String = requireNotNull(System.getenv(name)?.takeIf(String::isNotBlank)) { "$name must be set" }
