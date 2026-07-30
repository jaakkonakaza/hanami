package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.validation.validateInput
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert

internal class CodeQuestionUsage(
    private val settings: CodeQuestionSettings,
    private val metrics: CodeQuestionMetrics,
) {
    data class Locked(
        val course: ResultRow,
        val student: ResultRow,
        val now: Long,
    )

    data class Change(
        val fileBytes: Long = 0,
        val questionBytes: Long = 0,
        val requests: Int = 0,
        val uploadedBytes: Long = 0,
        val uploadEvents: Int = 0,
        val atMillis: Long,
    )

    fun lock(
        courseId: Long,
        studentUserId: Long,
        now: Long,
    ): Locked =
        Locked(
            course = lockCourse(courseId),
            student = lockStudent(courseId, studentUserId, now),
            now = now,
        )

    fun enforceCreateAdmission(
        usage: Locked,
        fileBytes: Long,
    ) {
        enforceFileAdmission(usage, fileBytes)
        admit(
            usage.student[CodeQuestionUsageTable.activeRequests] + 1 <=
                CodeQuestionLimits.MAX_ACTIVE_REQUESTS_PER_STUDENT,
            "student_requests",
            "active request limit exceeded",
        )
        admit(
            usage.course[CodeQuestionCourseUsageTable.activeRequests] + 1 <=
                settings.maxActiveRequestsPerCourse,
            "course_requests",
            "course code-question capacity exceeded",
        )
    }

    fun enforceFileAdmission(
        usage: Locked,
        fileBytes: Long,
    ) {
        admit(
            usage.student[CodeQuestionUsageTable.activeFileBytes] + fileBytes <=
                CodeQuestionLimits.MAX_ACTIVE_BYTES_PER_STUDENT,
            "student_file_bytes",
            "active content quota exceeded",
        )
        admit(
            usage.course[CodeQuestionCourseUsageTable.activeFileBytes] + fileBytes <=
                settings.maxActiveFileBytesPerCourse,
            "course_file_bytes",
            "course code-question capacity exceeded",
        )
        val currentWindowBytes =
            if (windowExpired(usage.student, usage.now)) {
                0
            } else {
                usage.student[CodeQuestionUsageTable.uploadedBytesInWindow]
            }
        val currentWindowUploads =
            if (windowExpired(usage.student, usage.now)) {
                0
            } else {
                usage.student[CodeQuestionUsageTable.uploadsInWindow]
            }
        admit(
            currentWindowBytes + fileBytes <= settings.maxUploadedBytesPerStudentHour,
            "student_upload_rate_bytes",
            "hourly upload limit exceeded",
        )
        admit(
            currentWindowUploads + 1 <= settings.maxUploadsPerStudentHour,
            "student_upload_rate_count",
            "hourly upload limit exceeded",
        )
    }

    fun enforceQuestionAdmission(
        usage: Locked,
        questionDelta: Long,
    ) {
        if (questionDelta <= 0) return
        admit(
            usage.student[CodeQuestionUsageTable.activeQuestionBytes] + questionDelta <=
                CodeQuestionLimits.MAX_ACTIVE_QUESTION_BYTES_PER_STUDENT,
            "student_question_bytes",
            "active question quota exceeded",
        )
        admit(
            usage.course[CodeQuestionCourseUsageTable.activeQuestionBytes] + questionDelta <=
                settings.maxActiveQuestionBytesPerCourse,
            "course_question_bytes",
            "course code-question capacity exceeded",
        )
    }

    fun update(
        usage: Locked,
        change: Change,
    ) {
        adjustCourse(usage.course, change)
        adjustStudent(usage.student, change)
    }

    fun release(
        requests: List<ResultRow>,
        now: Long,
    ) {
        if (requests.isEmpty()) return
        if (currentDialect is PostgreSQLDialect) {
            releaseSetBased(requests)
            return
        }
        requests
            .groupBy { it[CodeQuestionRequestsTable.courseId] }
            .toSortedMap()
            .forEach { (courseId, courseRequests) ->
                adjustCourse(
                    lockCourse(courseId),
                    Change(
                        fileBytes = -courseRequests.sumOf { it[CodeQuestionRequestsTable.contentBytes] },
                        questionBytes = -courseRequests.sumOf { it[CodeQuestionRequestsTable.questionBytes] },
                        requests = -courseRequests.size,
                        atMillis = now,
                    ),
                )
            }
        requests
            .groupBy {
                it[CodeQuestionRequestsTable.courseId] to it[CodeQuestionRequestsTable.studentUserId]
            }.toSortedMap(compareBy<Pair<Long, Long>> { it.first }.thenBy { it.second })
            .forEach { (owner, ownerRequests) ->
                adjustStudent(
                    lockStudent(owner.first, owner.second, now),
                    Change(
                        fileBytes = -ownerRequests.sumOf { it[CodeQuestionRequestsTable.contentBytes] },
                        questionBytes = -ownerRequests.sumOf { it[CodeQuestionRequestsTable.questionBytes] },
                        requests = -ownerRequests.size,
                        atMillis = now,
                    ),
                )
            }
    }

    private fun admit(
        allowed: Boolean,
        reason: String,
        message: String,
    ) {
        if (!allowed) metrics.rejected(reason)
        validateInput(allowed) { message }
    }

    private fun lockCourse(courseId: Long): ResultRow {
        CodeQuestionCourseUsageTable.upsert(
            onUpdateExclude =
                listOf(
                    CodeQuestionCourseUsageTable.activeFileBytes,
                    CodeQuestionCourseUsageTable.activeQuestionBytes,
                    CodeQuestionCourseUsageTable.activeRequests,
                ),
        ) {
            it[CodeQuestionCourseUsageTable.courseId] = courseId
            it[activeFileBytes] = 0
            it[activeQuestionBytes] = 0
            it[activeRequests] = 0
        }
        return CodeQuestionCourseUsageTable
            .selectAll()
            .where { CodeQuestionCourseUsageTable.courseId eq courseId }
            .forUpdate()
            .single()
    }

    private fun lockStudent(
        courseId: Long,
        studentUserId: Long,
        now: Long,
    ): ResultRow {
        CodeQuestionUsageTable.upsert(
            onUpdateExclude =
                listOf(
                    CodeQuestionUsageTable.activeFileBytes,
                    CodeQuestionUsageTable.activeQuestionBytes,
                    CodeQuestionUsageTable.activeRequests,
                    CodeQuestionUsageTable.uploadWindowStartedAtMillis,
                    CodeQuestionUsageTable.uploadedBytesInWindow,
                    CodeQuestionUsageTable.uploadsInWindow,
                ),
        ) {
            it[CodeQuestionUsageTable.courseId] = courseId
            it[CodeQuestionUsageTable.studentUserId] = studentUserId
            it[activeFileBytes] = 0
            it[activeQuestionBytes] = 0
            it[activeRequests] = 0
            it[uploadWindowStartedAtMillis] = now
            it[uploadedBytesInWindow] = 0
            it[uploadsInWindow] = 0
        }
        return CodeQuestionUsageTable
            .selectAll()
            .where {
                (CodeQuestionUsageTable.courseId eq courseId) and
                    (CodeQuestionUsageTable.studentUserId eq studentUserId)
            }.forUpdate()
            .single()
    }

    private fun adjustCourse(
        row: ResultRow,
        change: Change,
    ) {
        val courseId = row[CodeQuestionCourseUsageTable.courseId]
        CodeQuestionCourseUsageTable.update({ CodeQuestionCourseUsageTable.courseId eq courseId }) {
            it[activeFileBytes] = requireNonNegative(row[activeFileBytes] + change.fileBytes)
            it[activeQuestionBytes] = requireNonNegative(row[activeQuestionBytes] + change.questionBytes)
            it[activeRequests] = requireNonNegative(row[activeRequests] + change.requests)
        }
    }

    private fun adjustStudent(
        row: ResultRow,
        change: Change,
    ) {
        val courseId = row[CodeQuestionUsageTable.courseId]
        val studentUserId = row[CodeQuestionUsageTable.studentUserId]
        val resetWindow = windowExpired(row, change.atMillis)
        CodeQuestionUsageTable.update({
            (CodeQuestionUsageTable.courseId eq courseId) and
                (CodeQuestionUsageTable.studentUserId eq studentUserId)
        }) {
            it[activeFileBytes] = requireNonNegative(row[activeFileBytes] + change.fileBytes)
            it[activeQuestionBytes] = requireNonNegative(row[activeQuestionBytes] + change.questionBytes)
            it[activeRequests] = requireNonNegative(row[activeRequests] + change.requests)
            it[uploadWindowStartedAtMillis] = if (resetWindow) change.atMillis else row[uploadWindowStartedAtMillis]
            it[uploadedBytesInWindow] =
                (if (resetWindow) 0 else row[uploadedBytesInWindow]) + change.uploadedBytes
            it[uploadsInWindow] =
                (if (resetWindow) 0 else row[uploadsInWindow]) + change.uploadEvents
        }
    }

    private fun windowExpired(
        row: ResultRow,
        now: Long,
    ): Boolean = now - row[CodeQuestionUsageTable.uploadWindowStartedAtMillis] >= ONE_HOUR_MILLIS

    private fun releaseSetBased(requests: List<ResultRow>) {
        val courses =
            requests
                .groupBy { it[CodeQuestionRequestsTable.courseId] }
                .entries
                .map { (courseId, rows) ->
                    CourseRelease(
                        courseId = courseId,
                        fileBytes = rows.sumOf { it[CodeQuestionRequestsTable.contentBytes] },
                        questionBytes = rows.sumOf { it[CodeQuestionRequestsTable.questionBytes] },
                        requests = rows.size,
                    )
                }.sortedBy(CourseRelease::courseId)
        val students =
            requests
                .groupBy {
                    it[CodeQuestionRequestsTable.courseId] to it[CodeQuestionRequestsTable.studentUserId]
                }.map { (owner, rows) ->
                    StudentRelease(
                        courseId = owner.first,
                        studentUserId = owner.second,
                        fileBytes = rows.sumOf { it[CodeQuestionRequestsTable.contentBytes] },
                        questionBytes = rows.sumOf { it[CodeQuestionRequestsTable.questionBytes] },
                        requests = rows.size,
                    )
                }.sortedWith(compareBy(StudentRelease::courseId, StudentRelease::studentUserId))

        lockCourseReleaseRows(courses)
        lockStudentReleaseRows(students)
        courses.chunked(RELEASE_SQL_CHUNK_SIZE).forEach(::releaseCourses)
        students.chunked(RELEASE_SQL_CHUNK_SIZE).forEach(::releaseStudents)
    }

    private fun lockCourseReleaseRows(courses: List<CourseRelease>) {
        courses.chunked(RELEASE_SQL_CHUNK_SIZE).forEach { chunk ->
            val ids = chunk.joinToString(",") { it.courseId.toString() }
            check(
                lockRows(
                    """
                    SELECT course_id
                    FROM code_question_course_usage
                    WHERE course_id IN ($ids)
                    ORDER BY course_id
                    FOR UPDATE
                    """.trimIndent(),
                ) == chunk.size,
            ) { "missing code-question course usage row" }
        }
    }

    private fun lockStudentReleaseRows(students: List<StudentRelease>) {
        students.chunked(RELEASE_SQL_CHUNK_SIZE).forEach { chunk ->
            val owners = chunk.joinToString(",") { "(${it.courseId},${it.studentUserId})" }
            check(
                lockRows(
                    """
                    SELECT course_id, student_user_id
                    FROM code_question_usage
                    WHERE (course_id, student_user_id) IN (VALUES $owners)
                    ORDER BY course_id, student_user_id
                    FOR UPDATE
                    """.trimIndent(),
                ) == chunk.size,
            ) { "missing code-question student usage row" }
        }
    }

    private fun lockRows(statement: String): Int =
        TransactionManager.current().exec(statement) { rows ->
            var count = 0
            while (rows.next()) {
                count += 1
            }
            count
        } ?: 0

    private fun releaseCourses(courses: List<CourseRelease>) {
        val values =
            courses.joinToString(",") {
                "(${it.courseId},${it.fileBytes},${it.questionBytes},${it.requests})"
            }
        TransactionManager.current().exec(
            """
            UPDATE code_question_course_usage AS usage
            SET active_file_bytes = usage.active_file_bytes - released.file_bytes,
                active_question_bytes = usage.active_question_bytes - released.question_bytes,
                active_requests = usage.active_requests - released.requests
            FROM (VALUES $values) AS released(course_id, file_bytes, question_bytes, requests)
            WHERE usage.course_id = released.course_id
            """.trimIndent(),
        )
    }

    private fun releaseStudents(students: List<StudentRelease>) {
        val values =
            students.joinToString(",") {
                "(${it.courseId},${it.studentUserId},${it.fileBytes},${it.questionBytes},${it.requests})"
            }
        TransactionManager.current().exec(
            """
            UPDATE code_question_usage AS usage
            SET active_file_bytes = usage.active_file_bytes - released.file_bytes,
                active_question_bytes = usage.active_question_bytes - released.question_bytes,
                active_requests = usage.active_requests - released.requests
            FROM (VALUES $values) AS released(course_id, student_user_id, file_bytes, question_bytes, requests)
            WHERE usage.course_id = released.course_id
              AND usage.student_user_id = released.student_user_id
            """.trimIndent(),
        )
    }

    private companion object {
        const val ONE_HOUR_MILLIS = 60 * 60_000L
        const val RELEASE_SQL_CHUNK_SIZE = 500

        fun requireNonNegative(value: Long): Long = value.also { check(it >= 0) { "code-question usage underflow" } }

        fun requireNonNegative(value: Int): Int = value.also { check(it >= 0) { "code-question usage underflow" } }
    }

    private data class CourseRelease(
        val courseId: Long,
        val fileBytes: Long,
        val questionBytes: Long,
        val requests: Int,
    )

    private data class StudentRelease(
        val courseId: Long,
        val studentUserId: Long,
        val fileBytes: Long,
        val questionBytes: Long,
        val requests: Int,
    )
}
