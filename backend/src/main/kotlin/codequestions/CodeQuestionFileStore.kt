package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

internal class CodeQuestionFileStore(
    private val database: Database,
    private val dispatcher: CoroutineDispatcher,
    private val usage: CodeQuestionUsage,
    private val nowMillis: () -> Long,
    private val newId: () -> String,
) {
    suspend fun add(
        courseId: Long,
        requestId: String,
        studentUserId: Long,
        expectedUpdatedAtMillis: Long,
        files: List<UploadedCodeQuestionFile>,
        expectedCourseRevision: Long,
    ): CodeQuestionFilesChanged? =
        withContext(dispatcher) {
            val fileBytes = validateUploadedCodeQuestionFiles(files)
            val now = nowMillis()
            transaction(database) {
                CourseRevisionInvariant.requireCurrent(courseId, expectedCourseRevision)
                val request =
                    ownedActiveCodeQuestionForUpdate(courseId, requestId, studentUserId, now)
                        ?: return@transaction null
                requireCodeQuestionRevision(request, expectedUpdatedAtMillis)
                val existingFiles =
                    CodeQuestionFilesTable
                        .select(
                            CodeQuestionFilesTable.id,
                            CodeQuestionFilesTable.path,
                            CodeQuestionFilesTable.position,
                        ).where { CodeQuestionFilesTable.requestId eq requestId }
                        .toList()
                validateInput(existingFiles.size + files.size <= CodeQuestionLimits.MAX_FILES_PER_REQUEST) {
                    "too many files"
                }
                val existingPaths = existingFiles.mapTo(mutableSetOf()) { it[CodeQuestionFilesTable.path] }
                validateInput(files.none { it.path in existingPaths }) { "file paths must be unique" }

                val firstPosition =
                    (existingFiles.maxOfOrNull { it[CodeQuestionFilesTable.position] } ?: -1) + 1
                val fileIds =
                    allocateCodeQuestionIds(
                        files.size,
                        newId,
                        existingFiles.mapTo(mutableSetOf()) { it[CodeQuestionFilesTable.id] },
                    )
                val lockedUsage = usage.lock(courseId, studentUserId, now)
                usage.enforceFileAdmission(lockedUsage, fileBytes)
                CodeQuestionFilesTable.batchInsert(files.withIndex()) { indexed ->
                    val file = indexed.value
                    this[CodeQuestionFilesTable.requestId] = requestId
                    this[CodeQuestionFilesTable.id] = fileIds[indexed.index]
                    this[CodeQuestionFilesTable.path] = file.path
                    this[CodeQuestionFilesTable.content] = file.content
                    this[CodeQuestionFilesTable.byteSize] = file.byteSize
                    this[CodeQuestionFilesTable.lineCount] = file.lineLengths.size
                    this[CodeQuestionFilesTable.lineLengths] = encodeCodeQuestionLineLengths(file.lineLengths)
                    this[CodeQuestionFilesTable.position] = firstPosition + indexed.index
                }
                val revision = nextCodeQuestionRevision(now, request)
                CodeQuestionRequestsTable.update({ CodeQuestionRequestsTable.id eq requestId }) {
                    it[CodeQuestionRequestsTable.fileCount] = existingFiles.size + files.size
                    it[CodeQuestionRequestsTable.contentBytes] =
                        request[CodeQuestionRequestsTable.contentBytes] + fileBytes
                    it[CodeQuestionRequestsTable.updatedAtMillis] = revision
                }
                val manifests = codeQuestionFileManifests(requestId)
                usage.update(
                    lockedUsage,
                    CodeQuestionUsage.Change(
                        fileBytes = fileBytes,
                        uploadedBytes = fileBytes,
                        uploadEvents = 1,
                        atMillis = now,
                    ),
                )
                CodeQuestionFilesChanged(manifests, revision)
            }
        }

    suspend fun delete(
        courseId: Long,
        requestId: String,
        fileId: String,
        studentUserId: Long,
        expectedUpdatedAtMillis: Long,
        expectedCourseRevision: Long,
    ): CodeQuestionFilesChanged? =
        withContext(dispatcher) {
            val now = nowMillis()
            transaction(database) {
                CourseRevisionInvariant.requireCurrent(courseId, expectedCourseRevision)
                val request =
                    ownedActiveCodeQuestionForUpdate(courseId, requestId, studentUserId, now)
                        ?: return@transaction null
                requireCodeQuestionRevision(request, expectedUpdatedAtMillis)
                val file =
                    CodeQuestionFilesTable
                        .select(CodeQuestionFilesTable.byteSize)
                        .where {
                            (CodeQuestionFilesTable.requestId eq requestId) and
                                (CodeQuestionFilesTable.id eq fileId)
                        }.firstOrNull()
                        ?: return@transaction null
                validateInput(request[CodeQuestionRequestsTable.fileCount] > 1) {
                    "a code question must keep at least one file"
                }
                val removedQuestionRows =
                    CodeQuestionAnnotationsTable
                        .select(
                            CodeQuestionAnnotationsTable.id,
                            CodeQuestionAnnotationsTable.fileId,
                            CodeQuestionAnnotationsTable.markdown,
                        ).where {
                            (CodeQuestionAnnotationsTable.requestId eq requestId) and
                                (CodeQuestionAnnotationsTable.fileId eq fileId)
                        }.toList()
                val removedQuestionBytes =
                    removedQuestionRows.sumOf { row ->
                        questionBytes(
                            row[CodeQuestionAnnotationsTable.id],
                            row[CodeQuestionAnnotationsTable.fileId],
                            row[CodeQuestionAnnotationsTable.markdown],
                        )
                    }
                CodeQuestionFilesTable.deleteWhere {
                    (CodeQuestionFilesTable.requestId eq requestId) and
                        (CodeQuestionFilesTable.id eq fileId)
                }
                val revision = nextCodeQuestionRevision(now, request)
                CodeQuestionRequestsTable.update({ CodeQuestionRequestsTable.id eq requestId }) {
                    it[CodeQuestionRequestsTable.fileCount] =
                        request[CodeQuestionRequestsTable.fileCount] - 1
                    it[CodeQuestionRequestsTable.questionCount] =
                        request[CodeQuestionRequestsTable.questionCount] - removedQuestionRows.size
                    it[CodeQuestionRequestsTable.contentBytes] =
                        request[CodeQuestionRequestsTable.contentBytes] - file[CodeQuestionFilesTable.byteSize]
                    it[CodeQuestionRequestsTable.questionBytes] =
                        request[CodeQuestionRequestsTable.questionBytes] - removedQuestionBytes
                    it[CodeQuestionRequestsTable.updatedAtMillis] = revision
                }
                val manifests = codeQuestionFileManifests(requestId)
                val lockedUsage = usage.lock(courseId, studentUserId, now)
                usage.update(
                    lockedUsage,
                    CodeQuestionUsage.Change(
                        fileBytes = -file[CodeQuestionFilesTable.byteSize].toLong(),
                        questionBytes = -removedQuestionBytes,
                        atMillis = now,
                    ),
                )
                CodeQuestionFilesChanged(manifests, revision)
            }
        }
}
