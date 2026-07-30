package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.codequestions.CodeQuestionAnnotation
import fi.aalto.cs.hanami.codequestions.CodeQuestionAnnotationsTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionCourseUsageTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionFilesTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionMetrics
import fi.aalto.cs.hanami.codequestions.CodeQuestionRegion
import fi.aalto.cs.hanami.codequestions.CodeQuestionRevisionConflictException
import fi.aalto.cs.hanami.codequestions.CodeQuestionSettings
import fi.aalto.cs.hanami.codequestions.CodeQuestionSort
import fi.aalto.cs.hanami.codequestions.CodeQuestionSortDirection
import fi.aalto.cs.hanami.codequestions.CodeQuestionSortKey
import fi.aalto.cs.hanami.codequestions.CodeQuestionStore
import fi.aalto.cs.hanami.codequestions.CodeQuestionUsageTable
import fi.aalto.cs.hanami.codequestions.CreateCodeQuestionCommand
import fi.aalto.cs.hanami.codequestions.UpdateCodeQuestionRequest
import fi.aalto.cs.hanami.codequestions.UploadedCodeQuestionFile
import fi.aalto.cs.hanami.codequestions.codeQuestionLineLengths
import fi.aalto.cs.hanami.codequestions.validateCodeQuestionFiles
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.StaleCourseException
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.validation.InputValidationException
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.util.Locale
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeQuestionStoreTest {
    @Test
    fun `stale course generation cannot mutate code questions after recreation`() =
        runBlocking {
            Persistence.connectInMemoryHandle("code-question-recreate-${UUID.randomUUID()}").use { handle ->
                val courses = CourseConfigurationRepository(handle.database)
                val original = courses.create(testCourseConfiguration())
                val store = CodeQuestionStore(handle.database, Dispatchers.IO)
                store.create(1, identity(), command("old.py"), original.revision)
                assertTrue(courses.delete(1, original.revision))
                val recreated = courses.create(testCourseConfiguration())
                val current = store.create(1, identity(), command("current.py"), recreated.revision)

                assertFailsWith<StaleCourseException> {
                    store.create(1, identity(), command("stale.py"), original.revision)
                }
                assertFailsWith<StaleCourseException> {
                    store.update(
                        1,
                        current.id,
                        identity().userId,
                        current.updatedAtMillis,
                        UpdateCodeQuestionRequest(title = "Stale", retentionDays = 7, questions = emptyList()),
                        original.revision,
                    )
                }
                assertFailsWith<StaleCourseException> {
                    store.delete(
                        1,
                        current.id,
                        identity().userId,
                        current.updatedAtMillis,
                        original.revision,
                    )
                }
                assertNotNull(store.detail(1, current.id))
                val updatedRevision =
                    assertNotNull(
                        store.update(
                            1,
                            current.id,
                            identity().userId,
                            current.updatedAtMillis,
                            UpdateCodeQuestionRequest(
                                title = "Current",
                                retentionDays = 7,
                                questions = emptyList(),
                            ),
                            recreated.revision,
                        ),
                    )
                assertFailsWith<CodeQuestionRevisionConflictException> {
                    store.delete(
                        1,
                        current.id,
                        identity().userId,
                        current.updatedAtMillis,
                        recreated.revision,
                    )
                }
                assertEquals(updatedRevision, store.detail(1, current.id)?.summary?.updatedAtMillis)
                Unit
            }
        }

    @Test
    fun `course pagination sorts the complete result set with stable cursors`() =
        runBlocking {
            Persistence.connectInMemoryHandle("code-question-sorting-${UUID.randomUUID()}").use { handle ->
                CourseConfigurationRepository(handle.database).create(testCourseConfiguration())
                var sequence = 0
                val store =
                    CodeQuestionStore(
                        handle.database,
                        Dispatchers.IO,
                        nowMillis = { 1_800_000_000_000L },
                        newId = { (sequence++).toString().padStart(12, '0') },
                    )
                store.create(1, identity(12, "zoe", "Zoe"), command("z.py", title = "Beta"), 1)
                store.create(1, identity(13, "amy", "Amy"), command("a.py", title = "Gamma"), 1)
                store.create(1, identity(14, "max", "Max"), command("m.py", title = "Alpha"), 1)

                val sort = CodeQuestionSort(CodeQuestionSortKey.QUESTION, CodeQuestionSortDirection.ASC)
                val first = store.listCourse(1, null, 2, sort)
                val second = store.listCourse(1, assertNotNull(first.nextCursor), 2, sort)

                assertEquals(listOf("Alpha", "Beta"), first.items.map { it.title })
                assertEquals(listOf("Gamma"), second.items.map { it.title })
                assertNull(second.nextCursor)
                assertFailsWith<InputValidationException> {
                    store.listCourse(
                        1,
                        first.nextCursor,
                        2,
                        CodeQuestionSort(
                            CodeQuestionSortKey.FILES,
                            CodeQuestionSortDirection.ASC,
                        ),
                    )
                }
                assertFailsWith<InputValidationException> {
                    store.listCourse(1, first.nextCursor, 2, sort, search = "Amy")
                }

                val titles =
                    store
                        .listCourse(
                            1,
                            null,
                            10,
                            CodeQuestionSort(
                                CodeQuestionSortKey.QUESTION,
                                CodeQuestionSortDirection.DESC,
                            ),
                        ).items
                        .map { it.title }
                assertEquals(listOf("Gamma", "Beta", "Alpha"), titles)

                assertEquals(
                    listOf("Beta"),
                    store
                        .listCourse(
                            1,
                            null,
                            10,
                            CodeQuestionSort(),
                            search = "ZOE",
                            matchingStudentUserIds = setOf(12),
                        ).items
                        .map { it.title },
                )
                assertEquals(
                    listOf("Alpha"),
                    store
                        .listCourse(
                            1,
                            null,
                            10,
                            CodeQuestionSort(),
                            search = "alp",
                        ).items
                        .map { it.title },
                )
            }
        }

    @Test
    fun `annotation admission bounds aggregate render work and uses UTF-16 columns`() {
        val fileId = "File00000001"
        val questions =
            (1..9).map { index ->
                CodeQuestionAnnotation(
                    id = "Question%04d".format(Locale.ROOT, index),
                    fileId = fileId,
                    region = CodeQuestionRegion(startLine = 1, endLine = 200),
                    markdown = "Why?",
                )
            }

        assertFailsWith<InputValidationException> {
            validateCodeQuestionFiles(questions, mapOf(fileId to List(200) { 2_500 }))
        }
        assertEquals(listOf(2), codeQuestionLineLengths("\tX"))
        validateCodeQuestionFiles(
            listOf(
                CodeQuestionAnnotation(
                    id = "Question0010",
                    fileId = fileId,
                    region = CodeQuestionRegion(startLine = 1, startColumn = 2, endColumn = 3),
                    markdown = "Why?",
                ),
            ),
            mapOf(fileId to codeQuestionLineLengths("\tX")),
        )
        assertFailsWith<InputValidationException> {
            validateCodeQuestionFiles(
                listOf(
                    CodeQuestionAnnotation(
                        id = "Question0011",
                        fileId = fileId,
                        region = CodeQuestionRegion(startLine = 1, startColumn = 2, endColumn = 4),
                        markdown = "Why?",
                    ),
                ),
                mapOf(fileId to codeQuestionLineLengths("\tX")),
            )
        }
    }

    @Test
    fun `empty uploads consume the hourly event budget and added bytes are metered`() =
        runBlocking {
            Persistence.connectInMemoryHandle("code-question-upload-accounting-${UUID.randomUUID()}").use { handle ->
                CourseConfigurationRepository(handle.database).create(testCourseConfiguration())
                val registry = SimpleMeterRegistry()
                val store =
                    CodeQuestionStore(
                        handle.database,
                        Dispatchers.IO,
                        settings = CodeQuestionSettings(maxUploadsPerStudentHour = 2),
                        metrics = CodeQuestionMetrics(registry),
                    )
                val first = store.create(1, identity(), command("empty.py", content = ""), 1)
                assertNotNull(
                    store.addFiles(
                        1,
                        first.id,
                        identity().userId,
                        first.updatedAtMillis,
                        listOf(UploadedCodeQuestionFile("added.py", "x", 1, listOf(1))),
                        1,
                    ),
                )
                assertEquals(
                    1.0,
                    registry.get("hanami.code.questions.uploaded.bytes").counter().count(),
                )
                assertFailsWith<InputValidationException> {
                    store.create(1, identity(), command("another-empty.py", content = ""), 1)
                }
            }
        }

    @Test
    fun `annotation validation uses upload metadata without rereading file content`() =
        runBlocking {
            Persistence.connectInMemoryHandle("code-question-line-metadata-${UUID.randomUUID()}").use { handle ->
                CourseConfigurationRepository(handle.database).create(testCourseConfiguration())
                val store = CodeQuestionStore(handle.database, Dispatchers.IO)
                val created = store.create(1, identity(), command("main.py"), 1)
                val fileId = assertNotNull(store.detail(1, created.id)).files.single().id
                transaction(handle.database) {
                    CodeQuestionFilesTable.update({ CodeQuestionFilesTable.requestId eq created.id }) {
                        it[CodeQuestionFilesTable.content] = "x\nsecond line"
                    }
                }

                assertFailsWith<InputValidationException> {
                    store.update(
                        courseId = 1,
                        requestId = created.id,
                        studentUserId = identity().userId,
                        expectedUpdatedAtMillis = created.updatedAtMillis,
                        update =
                            UpdateCodeQuestionRequest(
                                title = "Question",
                                retentionDays = 7,
                                questions =
                                    listOf(
                                        CodeQuestionAnnotation(
                                            id = "question0000",
                                            fileId = fileId,
                                            region = CodeQuestionRegion(startLine = 2),
                                            markdown = "Why?",
                                        ),
                                    ),
                            ),
                        expectedCourseRevision = 1,
                    )
                }
            }
        }

    @Test
    fun `deleting a course cascades requests and every quota row`() =
        runBlocking {
            Persistence.connectInMemoryHandle("code-question-course-delete-${UUID.randomUUID()}").use { handle ->
                val courses = CourseConfigurationRepository(handle.database)
                val entry = courses.create(testCourseConfiguration())
                val store = CodeQuestionStore(handle.database, Dispatchers.IO)
                store.create(1, identity(), command("main.py"), entry.revision)

                assertEquals(true, courses.delete(1, entry.revision))
                transaction(handle.database) {
                    assertEquals(0, CodeQuestionFilesTable.selectAll().count())
                    assertEquals(0, CodeQuestionUsageTable.selectAll().count())
                    assertEquals(0, CodeQuestionCourseUsageTable.selectAll().count())
                }
            }
        }

    @Test
    fun `cleanup cascades payload rows refunds quota and drains bounded batches`() =
        runBlocking {
            var now = 1_800_000_000_000L
            Persistence.connectInMemoryHandle("code-question-cleanup-${UUID.randomUUID()}").use { handle ->
                CourseConfigurationRepository(handle.database).create(testCourseConfiguration())
                var sequence = 0
                val store =
                    CodeQuestionStore(
                        handle.database,
                        Dispatchers.IO,
                        nowMillis = { now },
                        newId = { (sequence++).toString().padStart(12, '0') },
                    )
                val first = store.create(1, identity(), command("first.py"), 1)
                val firstDetail = assertNotNull(store.detail(1, first.id))
                val fileId =
                    firstDetail.files
                        .single()
                        .id
                store.update(
                    1,
                    first.id,
                    12,
                    first.updatedAtMillis,
                    UpdateCodeQuestionRequest(
                        title = "First",
                        retentionDays = 1,
                        questions =
                            listOf(
                                CodeQuestionAnnotation(
                                    id = "question0001",
                                    fileId = fileId,
                                    region = CodeQuestionRegion(startLine = 1, startColumn = 1),
                                    markdown = "Why?",
                                ),
                            ),
                    ),
                    1,
                )
                val second = store.create(1, identity(), command("second.py"), 1)
                assertEquals(2, transaction(handle.database) { CodeQuestionFilesTable.selectAll().count() })
                assertEquals(1, transaction(handle.database) { CodeQuestionAnnotationsTable.selectAll().count() })

                now += 86_400_000
                assertEquals(1, store.deleteExpired(1, Long.MAX_VALUE).deleted)
                assertEquals(1, store.deleteExpired(1, Long.MAX_VALUE).deleted)
                assertEquals(0, store.deleteExpired(1, Long.MAX_VALUE).deleted)
                assertNull(store.detail(1, first.id))
                assertNull(store.detail(1, second.id))
                assertEquals(0, transaction(handle.database) { CodeQuestionFilesTable.selectAll().count() })
                assertEquals(0, transaction(handle.database) { CodeQuestionAnnotationsTable.selectAll().count() })

                val fullQuota =
                    CreateCodeQuestionCommand(
                        title = "Full quota",
                        retentionDays = 7,
                        files =
                            (1..4).map { index ->
                                UploadedCodeQuestionFile(
                                    path = "$index.py",
                                    content = "x",
                                    byteSize = 512 * 1024,
                                    lineLengths = listOf(1),
                                )
                            },
                    )
                assertNotNull(store.create(1, identity(), fullQuota, 1))
            }
        }

    private fun command(
        path: String,
        content: String = "x",
        title: String = "Question",
    ) = CreateCodeQuestionCommand(
        title = title,
        retentionDays = 1,
        files =
            listOf(
                UploadedCodeQuestionFile(
                    path,
                    content,
                    content.toByteArray().size,
                    codeQuestionLineLengths(content),
                ),
            ),
    )

    private fun identity(
        userId: Long = 12,
        username: String = "student",
        fullName: String = "Student",
    ) = Identity(
        userId = userId,
        username = username,
        fullName = fullName,
        email = "student@example.invalid",
        teacherCourses = emptySet(),
        assistantCourses = emptySet(),
        staffCourses = emptySet(),
        enrolledCourses = setOf(1),
    )
}
