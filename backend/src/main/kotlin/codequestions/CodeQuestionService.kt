package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.auth.ForbiddenException
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.AuthorizedCourseRequest
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.courses.StudentDisplayLookupException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.milliseconds

class CodeQuestionService internal constructor(
    private val store: CodeQuestionStore,
    private val courses: CourseService,
    settings: CodeQuestionSettings = CodeQuestionSettings(),
    cleanupIntervalMillis: Long = settings.cleanupIntervalMillis,
    cleanupBatchSize: Int = settings.cleanupBatchSize,
    cleanupBatchBytes: Long = settings.cleanupBatchBytes,
) : AutoCloseable {
    private val cleanupInterval = cleanupIntervalMillis.also { require(it > 0) }
    private val cleanupLimit = cleanupBatchSize.also { require(it > 0) }
    private val cleanupByteLimit = cleanupBatchBytes.also { require(it > 0) }
    private val scope = CoroutineScope(SupervisorJob())
    private val cleanupJob =
        scope.launch {
            while (isActive) {
                var backlogRemaining = false
                runCatching {
                    store.refreshActiveMetrics()
                    var batches = 0
                    while (batches < MAX_CLEANUP_BATCHES_PER_RUN) {
                        batches += 1
                        val started = System.nanoTime()
                        val batch = store.deleteExpired(cleanupLimit, cleanupByteLimit)
                        store.recordCleanup(batch, System.nanoTime() - started)
                        backlogRemaining = batch.hasMore
                        if (!backlogRemaining) break
                        yield()
                    }
                    store.refreshActiveMetrics()
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    store.recordCleanupFailure()
                    logger.warn("Code-question cleanup failed", error)
                }
                delay(
                    (if (backlogRemaining) CLEANUP_BACKLOG_RETRY_MILLIS else cleanupInterval)
                        .milliseconds,
                )
            }
        }

    internal suspend fun create(
        request: AuthorizedCourseRequest,
        command: CreateCodeQuestionCommand,
    ): CreatedCodeQuestion {
        requireStudent(request)
        return store.create(request.entry.id, request.identity, command, request.entry.revision)
    }

    suspend fun listMine(request: AuthorizedCourseRequest): CodeQuestionListResponse {
        requireStudent(request)
        return CodeQuestionListResponse(
            items =
                store.listMine(request.entry.id, request.identity.userId).map { summary ->
                    summary.copy(
                        studentUsername = request.identity.username,
                        studentName = request.identity.fullName,
                    )
                },
            nextCursor = null,
        )
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun listCourse(
        request: AuthorizedCourseRequest,
        cursor: String?,
        limit: Int,
        sort: CodeQuestionSort,
        search: String = "",
    ): CodeQuestionListResponse {
        requireStaff(request)
        val normalizedSearch = search.trim().lowercase()
        val matchingStudentUserIds =
            if (normalizedSearch.isEmpty()) {
                emptySet()
            } else {
                try {
                    courses
                        .students(request)
                        .asSequence()
                        .filter { student ->
                            student.fullName?.lowercase()?.contains(normalizedSearch) == true ||
                                student.username?.lowercase()?.contains(normalizedSearch) == true ||
                                student.studentId?.lowercase()?.contains(normalizedSearch) == true
                        }.mapTo(linkedSetOf()) { it.id }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    logger.warn("Could not search code questions by student", error)
                    emptySet()
                }
            }
        val result =
            store.listCourse(
                request.entry.id,
                cursor,
                limit,
                sort,
                normalizedSearch,
                matchingStudentUserIds,
            )
        val studentIds = result.items.mapTo(linkedSetOf()) { it.studentUserId }
        val students =
            try {
                courses.resolveStudentDisplay(request, studentIds)
            } catch (error: CancellationException) {
                throw error
            } catch (error: StudentDisplayLookupException) {
                logger.warn("Could not complete code-question enrichment with A+ student data", error.cause)
                error.resolved
            } catch (error: Exception) {
                logger.warn("Could not enrich code questions with bounded A+ student data", error)
                emptyMap()
            }
        return result.copy(
            items =
                result.items.map { summary ->
                    val student = students[summary.studentUserId]
                    summary.copy(
                        studentUsername = student?.username,
                        studentName = student?.fullName,
                        participantPageUrl = student?.participantPageUrl,
                    )
                },
        )
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun detail(
        request: AuthorizedCourseRequest,
        requestId: String,
    ): CodeQuestionDetail? {
        val allowedStudentUserId =
            if (request.role >= Role.ASSISTANT) null else request.identity.userId
        val stored = store.detail(request.entry.id, requestId, allowedStudentUserId) ?: return null
        val summary = stored.summary
        val enriched =
            if (request.role >= Role.ASSISTANT) {
                try {
                    courses.resolveStudentDisplay(request, setOf(summary.studentUserId))[summary.studentUserId]
                } catch (error: CancellationException) {
                    throw error
                } catch (error: StudentDisplayLookupException) {
                    logger.warn("Could not complete code-question student enrichment from A+", error.cause)
                    error.resolved[summary.studentUserId]
                } catch (error: Exception) {
                    logger.warn("Could not enrich code-question student from A+", error)
                    null
                }?.let { student ->
                    summary.copy(
                        studentUsername = student.username,
                        studentName = student.fullName,
                        participantPageUrl = student.participantPageUrl,
                    )
                } ?: summary
            } else {
                summary.copy(
                    studentUsername = request.identity.username,
                    studentName = request.identity.fullName,
                )
            }
        return CodeQuestionDetail(
            summary = enriched,
            files = stored.files,
            questions = stored.questions,
            editable = request.role == Role.STUDENT && summary.studentUserId == request.identity.userId,
        )
    }

    suspend fun file(
        request: AuthorizedCourseRequest,
        requestId: String,
        fileId: String,
    ): CodeQuestionFileResponse? {
        val allowedStudentUserId =
            if (request.role >= Role.ASSISTANT) null else request.identity.userId
        val stored =
            store.file(request.entry.id, requestId, fileId, allowedStudentUserId) ?: return null
        return CodeQuestionFileResponse(
            id = stored.id,
            path = stored.path,
            content = stored.content,
            highlightLanguages = request.entry.highlightLanguages,
        )
    }

    internal suspend fun addFiles(
        request: AuthorizedCourseRequest,
        requestId: String,
        expectedUpdatedAtMillis: Long,
        files: List<UploadedCodeQuestionFile>,
    ): CodeQuestionFilesChanged? {
        requireStudent(request)
        return store.addFiles(
            request.entry.id,
            requestId,
            request.identity.userId,
            expectedUpdatedAtMillis,
            files,
            request.entry.revision,
        )
    }

    internal suspend fun deleteFile(
        request: AuthorizedCourseRequest,
        requestId: String,
        fileId: String,
        expectedUpdatedAtMillis: Long,
    ): CodeQuestionFilesChanged? {
        requireStudent(request)
        return store.deleteFile(
            request.entry.id,
            requestId,
            fileId,
            request.identity.userId,
            expectedUpdatedAtMillis,
            request.entry.revision,
        )
    }

    suspend fun update(
        request: AuthorizedCourseRequest,
        requestId: String,
        expectedUpdatedAtMillis: Long,
        update: UpdateCodeQuestionRequest,
    ): Long? {
        requireStudent(request)
        return store.update(
            request.entry.id,
            requestId,
            request.identity.userId,
            expectedUpdatedAtMillis,
            update,
            request.entry.revision,
        )
    }

    suspend fun delete(
        request: AuthorizedCourseRequest,
        requestId: String,
        expectedUpdatedAtMillis: Long,
    ): Boolean =
        if (request.role >= Role.ASSISTANT) {
            store.delete(
                request.entry.id,
                requestId,
                allowedStudentUserId = null,
                expectedUpdatedAtMillis = expectedUpdatedAtMillis,
                expectedCourseRevision = request.entry.revision,
            )
        } else {
            requireStudent(request)
            store.delete(
                request.entry.id,
                requestId,
                request.identity.userId,
                expectedUpdatedAtMillis,
                request.entry.revision,
            )
        }

    override fun close() {
        cleanupJob.cancel()
        runBlocking { cleanupJob.join() }
        scope.cancel()
    }

    private fun requireStudent(request: AuthorizedCourseRequest) {
        if (request.role != Role.STUDENT) throw ForbiddenException(request.entry.id, request.role)
    }

    private fun requireStaff(request: AuthorizedCourseRequest) {
        if (request.role < Role.ASSISTANT) throw ForbiddenException(request.entry.id, request.role)
    }

    private companion object {
        const val MAX_CLEANUP_BATCHES_PER_RUN = 4
        const val CLEANUP_BACKLOG_RETRY_MILLIS = 1_000L
        val logger: org.slf4j.Logger = LoggerFactory.getLogger(CodeQuestionService::class.java)
    }
}
