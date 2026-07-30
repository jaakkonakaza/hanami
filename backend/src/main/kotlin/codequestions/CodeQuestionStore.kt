package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.ids.isUniqueViolation
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.batchUpsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

internal class CodeQuestionStore(
    private val database: Database,
    private val dispatcher: CoroutineDispatcher,
    private val settings: CodeQuestionSettings = CodeQuestionSettings(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = HanamiIds::generate,
    private val metrics: CodeQuestionMetrics = CodeQuestionMetrics(),
) {
    private val usage = CodeQuestionUsage(settings, metrics)
    private val files =
        CodeQuestionFileStore(
            database = database,
            dispatcher = dispatcher,
            usage = usage,
            nowMillis = nowMillis,
            newId = newId,
        )
    private val reader = CodeQuestionReadStore(database, dispatcher, nowMillis)

    suspend fun create(
        courseId: Long,
        identity: Identity,
        command: CreateCodeQuestionCommand,
        expectedCourseRevision: Long,
    ): CreatedCodeQuestion =
        withContext(dispatcher) {
            val title = validateCodeQuestionTitle(command.title)
            validateInput(command.retentionDays in CodeQuestionLimits.retentionDays) {
                "retentionDays must be one of ${CodeQuestionLimits.retentionDays.sorted()}"
            }
            val fileBytes = validateUploadedCodeQuestionFiles(command.files)
            val now =
                nowMillis().also {
                    check(it.isJavaScriptSafePositiveInteger()) {
                        "code question clock is outside the JSON integer range"
                    }
                }
            repeat(HanamiIds.CREATE_ATTEMPTS) {
                val id = allocateCodeQuestionIds(1, newId).single()
                val fileIds = allocateCodeQuestionIds(command.files.size, newId, setOf(id))
                try {
                    transaction(database) {
                        CourseRevisionInvariant.requireCurrent(courseId, expectedCourseRevision)
                        purgeExpiredForOwner(courseId, identity.userId, now)
                        val lockedUsage = usage.lock(courseId, identity.userId, now)
                        usage.enforceCreateAdmission(lockedUsage, fileBytes)
                        CodeQuestionRequestsTable.insert {
                            it[CodeQuestionRequestsTable.id] = id
                            it[CodeQuestionRequestsTable.courseId] = courseId
                            it[studentUserId] = identity.userId
                            it[CodeQuestionRequestsTable.title] = title
                            it[fileCount] = command.files.size
                            it[questionCount] = 0
                            it[contentBytes] = fileBytes
                            it[questionBytes] = 0
                            it[createdAtMillis] = now
                            it[updatedAtMillis] = now
                            it[expiresAtMillis] = codeQuestionExpiry(now, command.retentionDays)
                        }
                        CodeQuestionFilesTable.batchInsert(command.files.withIndex()) { indexed ->
                            val file = indexed.value
                            this[CodeQuestionFilesTable.requestId] = id
                            this[CodeQuestionFilesTable.id] = fileIds[indexed.index]
                            this[CodeQuestionFilesTable.path] = file.path
                            this[CodeQuestionFilesTable.content] = file.content
                            this[CodeQuestionFilesTable.byteSize] = file.byteSize
                            this[CodeQuestionFilesTable.lineCount] = file.lineLengths.size
                            this[CodeQuestionFilesTable.lineLengths] = encodeCodeQuestionLineLengths(file.lineLengths)
                            this[CodeQuestionFilesTable.position] = indexed.index
                        }
                        usage.update(
                            lockedUsage,
                            CodeQuestionUsage.Change(
                                fileBytes = fileBytes,
                                requests = 1,
                                uploadedBytes = fileBytes,
                                uploadEvents = 1,
                                atMillis = now,
                            ),
                        )
                    }
                    metrics.created(fileBytes)
                    return@withContext CreatedCodeQuestion(id, now)
                } catch (error: ExposedSQLException) {
                    if (!error.isUniqueViolation()) throw error
                }
            }
            error("could not allocate a unique code question id in ${HanamiIds.CREATE_ATTEMPTS} attempts")
        }

    suspend fun listMine(
        courseId: Long,
        studentUserId: Long,
    ): List<CodeQuestionSummary> = reader.listMine(courseId, studentUserId)

    suspend fun listCourse(
        courseId: Long,
        cursor: String?,
        limit: Int,
        sort: CodeQuestionSort,
        search: String = "",
        matchingStudentUserIds: Set<Long> = emptySet(),
    ): CodeQuestionListResponse = reader.listCourse(courseId, cursor, limit, sort, search, matchingStudentUserIds)

    suspend fun detail(
        courseId: Long,
        requestId: String,
        allowedStudentUserId: Long? = null,
    ): StoredCodeQuestionDetail? = reader.detail(courseId, requestId, allowedStudentUserId)

    suspend fun file(
        courseId: Long,
        requestId: String,
        fileId: String,
        allowedStudentUserId: Long? = null,
    ): StoredCodeQuestionFile? = reader.file(courseId, requestId, fileId, allowedStudentUserId)

    suspend fun addFiles(
        courseId: Long,
        requestId: String,
        studentUserId: Long,
        expectedUpdatedAtMillis: Long,
        files: List<UploadedCodeQuestionFile>,
        expectedCourseRevision: Long,
    ): CodeQuestionFilesChanged? =
        this.files
            .add(
                courseId,
                requestId,
                studentUserId,
                expectedUpdatedAtMillis,
                files,
                expectedCourseRevision,
            )?.also { metrics.uploaded(files.sumOf { file -> file.byteSize.toLong() }) }

    suspend fun deleteFile(
        courseId: Long,
        requestId: String,
        fileId: String,
        studentUserId: Long,
        expectedUpdatedAtMillis: Long,
        expectedCourseRevision: Long,
    ): CodeQuestionFilesChanged? =
        files.delete(
            courseId,
            requestId,
            fileId,
            studentUserId,
            expectedUpdatedAtMillis,
            expectedCourseRevision,
        )

    suspend fun update(
        courseId: Long,
        requestId: String,
        studentUserId: Long,
        expectedUpdatedAtMillis: Long,
        update: UpdateCodeQuestionRequest,
        expectedCourseRevision: Long,
    ): Long? =
        withContext(dispatcher) {
            val title = validateCodeQuestionTitle(update.title)
            validateInput(update.retentionDays in CodeQuestionLimits.retentionDays) {
                "retentionDays must be one of ${CodeQuestionLimits.retentionDays.sorted()}"
            }
            val nextQuestionBytes = validateCodeQuestions(update.questions)
            val now = nowMillis()
            transaction(database) {
                CourseRevisionInvariant.requireCurrent(courseId, expectedCourseRevision)
                val request =
                    ownedActiveCodeQuestionForUpdate(courseId, requestId, studentUserId, now)
                        ?: return@transaction null
                requireCodeQuestionRevision(request, expectedUpdatedAtMillis)
                val files =
                    CodeQuestionFilesTable
                        .select(CodeQuestionFilesTable.id, CodeQuestionFilesTable.lineLengths)
                        .where { CodeQuestionFilesTable.requestId eq requestId }
                        .associate {
                            it[CodeQuestionFilesTable.id] to
                                decodeCodeQuestionLineLengths(it[CodeQuestionFilesTable.lineLengths])
                        }
                validateCodeQuestionFiles(update.questions, files)

                val oldQuestionBytes = request[CodeQuestionRequestsTable.questionBytes]
                val questionDelta = nextQuestionBytes - oldQuestionBytes
                val revision = nextCodeQuestionRevision(now, request)
                CodeQuestionRequestsTable.update({ CodeQuestionRequestsTable.id eq requestId }) {
                    it[CodeQuestionRequestsTable.title] = title
                    it[questionCount] = update.questions.size
                    it[questionBytes] = nextQuestionBytes
                    it[updatedAtMillis] = revision
                    it[expiresAtMillis] =
                        codeQuestionExpiry(request[CodeQuestionRequestsTable.createdAtMillis], update.retentionDays)
                }
                val storedQuestions =
                    CodeQuestionAnnotationsTable
                        .selectAll()
                        .where { CodeQuestionAnnotationsTable.requestId eq requestId }
                        .associate {
                            it[CodeQuestionAnnotationsTable.id] to
                                StoredCodeQuestionAnnotation(
                                    annotation = codeQuestionAnnotation(it),
                                    position = it[CodeQuestionAnnotationsTable.position],
                                )
                        }
                val nextIds = update.questions.mapTo(mutableSetOf()) { it.id }
                val removedIds = storedQuestions.keys - nextIds
                if (removedIds.isNotEmpty()) {
                    CodeQuestionAnnotationsTable.deleteWhere {
                        (CodeQuestionAnnotationsTable.requestId eq requestId) and
                            (CodeQuestionAnnotationsTable.id inList removedIds)
                    }
                }
                val changedQuestions =
                    update.questions.withIndex().filter { indexed ->
                        storedQuestions[indexed.value.id] !=
                            StoredCodeQuestionAnnotation(indexed.value, indexed.index)
                    }
                if (changedQuestions.isNotEmpty()) {
                    CodeQuestionAnnotationsTable.batchUpsert(changedQuestions) { indexed ->
                        val question = indexed.value
                        this[CodeQuestionAnnotationsTable.requestId] = requestId
                        this[CodeQuestionAnnotationsTable.id] = question.id
                        this[CodeQuestionAnnotationsTable.fileId] = question.fileId
                        this[CodeQuestionAnnotationsTable.startLine] = question.region.startLine
                        this[CodeQuestionAnnotationsTable.startColumn] = question.region.startColumn
                        this[CodeQuestionAnnotationsTable.endLine] = question.region.endLine
                        this[CodeQuestionAnnotationsTable.endColumn] = question.region.endColumn
                        this[CodeQuestionAnnotationsTable.markdown] = question.markdown
                        this[CodeQuestionAnnotationsTable.position] = indexed.index
                    }
                }
                if (questionDelta != 0L) {
                    val lockedUsage = usage.lock(courseId, studentUserId, now)
                    usage.enforceQuestionAdmission(lockedUsage, questionDelta)
                    usage.update(
                        lockedUsage,
                        CodeQuestionUsage.Change(
                            questionBytes = questionDelta,
                            atMillis = now,
                        ),
                    )
                }
                revision
            }
        }

    suspend fun delete(
        courseId: Long,
        requestId: String,
        allowedStudentUserId: Long?,
        expectedUpdatedAtMillis: Long,
        expectedCourseRevision: Long,
    ): Boolean =
        withContext(dispatcher) {
            transaction(database) {
                CourseRevisionInvariant.requireCurrent(courseId, expectedCourseRevision)
                val request =
                    codeQuestionUsageSelect()
                        .where {
                            (CodeQuestionRequestsTable.courseId eq courseId) and
                                (CodeQuestionRequestsTable.id eq requestId)
                        }.forUpdate()
                        .firstOrNull()
                        ?: return@transaction false
                if (allowedStudentUserId != null && request[CodeQuestionRequestsTable.studentUserId] != allowedStudentUserId) {
                    return@transaction false
                }
                requireCodeQuestionRevision(request, expectedUpdatedAtMillis)
                CodeQuestionRequestsTable.deleteWhere { id eq requestId }
                usage.release(listOf(request), nowMillis())
                true
            }
        }

    suspend fun deleteExpired(
        limit: Int,
        maxBytes: Long,
    ): CodeQuestionCleanupBatch =
        withContext(dispatcher) {
            validateInput(limit > 0) { "cleanup limit must be positive" }
            validateInput(maxBytes > 0) { "cleanup byte limit must be positive" }
            val now = nowMillis()
            transaction(database) {
                val available =
                    codeQuestionUsageSelect()
                        .where { CodeQuestionRequestsTable.expiresAtMillis lessEq now }
                        .orderBy(CodeQuestionRequestsTable.expiresAtMillis to SortOrder.ASC)
                        .limit(limit + 1)
                        .lockForCleanup()
                        .toList()
                val rows = mutableListOf<ResultRow>()
                var bytes = 0L
                for (row in available.take(limit)) {
                    val rowBytes =
                        row[CodeQuestionRequestsTable.contentBytes] +
                            row[CodeQuestionRequestsTable.questionBytes]
                    if (rows.isNotEmpty() && bytes + rowBytes > maxBytes) break
                    rows += row
                    bytes += rowBytes
                }
                val ids = rows.map { it[CodeQuestionRequestsTable.id] }
                if (ids.isNotEmpty()) CodeQuestionRequestsTable.deleteWhere { id inList ids }
                usage.release(rows, now)
                CodeQuestionCleanupBatch(
                    deleted = ids.size,
                    bytes = bytes,
                    hasMore = available.size > rows.size,
                    oldestExpiredAtMillis =
                        available.getOrNull(rows.size)?.get(CodeQuestionRequestsTable.expiresAtMillis),
                )
            }
        }

    suspend fun refreshActiveMetrics() {
        val totals =
            withContext(dispatcher) {
                transaction(database) {
                    CodeQuestionCourseUsageTable
                        .selectAll()
                        .fold(Triple(0L, 0L, 0L)) { current, row ->
                            Triple(
                                current.first + row[CodeQuestionCourseUsageTable.activeFileBytes],
                                current.second + row[CodeQuestionCourseUsageTable.activeQuestionBytes],
                                current.third + row[CodeQuestionCourseUsageTable.activeRequests],
                            )
                        }
                }
            }
        metrics.active(totals.first, totals.second, totals.third)
    }

    fun recordCleanup(
        batch: CodeQuestionCleanupBatch,
        durationNanos: Long,
    ) {
        metrics.cleanup(batch, durationNanos, nowMillis())
    }

    fun recordCleanupFailure() {
        metrics.cleanupFailed()
    }

    private fun purgeExpiredForOwner(
        courseId: Long,
        studentUserId: Long,
        now: Long,
    ) {
        val expired =
            codeQuestionUsageSelect()
                .where {
                    (CodeQuestionRequestsTable.courseId eq courseId) and
                        (CodeQuestionRequestsTable.studentUserId eq studentUserId) and
                        (CodeQuestionRequestsTable.expiresAtMillis lessEq now)
                }.forUpdate()
                .toList()
        val ids = expired.map { it[CodeQuestionRequestsTable.id] }
        if (ids.isNotEmpty()) CodeQuestionRequestsTable.deleteWhere { id inList ids }
        usage.release(expired, now)
    }
}
