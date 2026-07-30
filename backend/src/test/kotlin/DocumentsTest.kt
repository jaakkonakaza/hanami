package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.feedback.*
import fi.aalto.cs.hanami.grading.AnnotationRegion
import fi.aalto.cs.hanami.grading.FileAnnotation
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DocumentsTest : DatabaseTestSupport() {
    private fun document(
        title: String,
        studentId: Long = 13,
        commentCount: Int = 0,
    ): String {
        val comments =
            (1..commentCount).joinToString(",") { index ->
                """{"type":"comment","id":"Comment%05d","content":"note $index"}""".format(Locale.ROOT, index)
            }
        return """{"encoding":"hanami-markdown","studentId":"$studentId","title":"$title","blocks":[$comments],"fileAnnotations":{}}"""
    }

    @Test
    fun `student document summaries have a stable bounded cursor page`() {
        val db = databaseWithCourse("student-documents-page-${java.util.UUID.randomUUID()}")
        var sequence = 0
        var nowMillis = 0L
        val store =
            DocumentStore(
                db,
                newDocumentId = { "Doc%09d".format(Locale.ROOT, ++sequence) },
                nowMillis = { ++nowMillis },
            )
        val shared = validDocument.replace("\"blocks\"", "\"sharedWithStudent\":true,\"blocks\"")
        repeat(STUDENT_DOCUMENT_PAGE_SIZE + 1) { index ->
            store.create(
                1,
                13,
                7,
                shared.replace("Feedback", "Feedback $index"),
                expectedCourseRevision = 1,
            )
        }

        val first = store.listSharedPage(1, 13, null)
        assertEquals(STUDENT_DOCUMENT_PAGE_SIZE, first.items.size)
        assertEquals("Feedback 100", first.items.first().title)
        assertEquals("2:Doc000000002", first.nextCursor)
        assertTrue(first.items.all { it.title.startsWith("Feedback ") })

        val second =
            store.listSharedPage(
                1,
                13,
                StudentDocumentCursor.parse(first.nextCursor),
            )
        assertEquals(listOf("Feedback 0"), second.items.map(StudentDocumentSummary::title))
        assertEquals(null, second.nextCursor)
    }

    @Test
    fun `student document cursor is bounded and uses safe integer revisions`() {
        listOf(
            "x".repeat(MAX_STUDENT_DOCUMENT_CURSOR_CHARS + 1),
            "9007199254740992:Doc000000001",
            "-1:Doc000000001",
        ).forEach { cursor ->
            assertFailsWith<InputValidationException> {
                StudentDocumentCursor.parse(cursor)
            }
        }
    }

    @Test
    fun `document creation retries an id collision in a new transaction`() {
        val db = databaseWithCourse("documents-${java.util.UUID.randomUUID()}")
        val ids = ArrayDeque(listOf("Collision001", "Collision001", "Replace00001"))
        val store = DocumentStore(db, newDocumentId = ids::removeFirst)

        assertEquals(
            "Collision001",
            (
                store.create(1, 12, 10, validDocument, expectedCourseRevision = 1) as
                    DocumentCreateStoreOutcome.Created
            ).record.id,
        )
        assertEquals(
            "Replace00001",
            (
                store.create(1, 12, 10, validDocument, expectedCourseRevision = 1) as
                    DocumentCreateStoreOutcome.Created
            ).record.id,
        )
    }

    @Test
    fun `staff pages use stable keyset ordering and bind cursors to the whole query`() {
        val db = databaseWithCourse("staff-documents-page-${java.util.UUID.randomUUID()}")
        var sequence = 0
        var nowMillis = 100L
        val store =
            DocumentStore(
                db,
                newDocumentId = { "Doc%09d".format(Locale.ROOT, ++sequence) },
                nowMillis = { ++nowMillis },
            )
        listOf(
            document("Beta", commentCount = 2),
            document("Alpha"),
            document("Alpha", commentCount = 1),
            document("Zulu", commentCount = 1),
            document("Middle", commentCount = 3),
        ).forEach { content ->
            assertTrue(
                store.create(1, 13, 7, content, expectedCourseRevision = 1) is
                    DocumentCreateStoreOutcome.Created,
            )
        }

        fun collect(query: StaffDocumentPageQuery): List<StoredStaffDocumentSummary> {
            val items = mutableListOf<StoredStaffDocumentSummary>()
            var cursor: String? = null
            do {
                val page = store.listStaffPage(query.copy(cursor = cursor))
                items += page.items
                cursor = page.nextCursor
            } while (cursor != null)
            return items
        }

        val base =
            StaffDocumentPageQuery(
                courseId = 1,
                ownerUserId = null,
                studentId = null,
                hasContent = null,
                sort = StaffDocumentSort.MODIFIED,
                direction = StaffDocumentDirection.DESC,
                limit = 2,
                cursor = null,
            )
        val modified = collect(base)
        assertEquals(
            listOf("Middle", "Zulu", "Alpha", "Alpha", "Beta"),
            modified.map(StoredStaffDocumentSummary::title),
        )
        assertEquals(modified.size, modified.map(StoredStaffDocumentSummary::id).distinct().size)
        assertEquals(
            listOf("Alpha", "Alpha", "Beta", "Middle", "Zulu"),
            collect(base.copy(sort = StaffDocumentSort.TITLE, direction = StaffDocumentDirection.ASC))
                .map(StoredStaffDocumentSummary::title),
        )
        assertEquals(
            listOf(3, 2, 1, 1, 0),
            collect(base.copy(sort = StaffDocumentSort.COMMENTS))
                .map(StoredStaffDocumentSummary::commentCount),
        )

        val first = store.listStaffPage(base)
        val cursor = requireNotNull(first.nextCursor)
        assertFailsWith<InputValidationException> {
            store.listStaffPage(base.copy(cursor = cursor, limit = 3))
        }
        assertFailsWith<InputValidationException> {
            store.listStaffPage(base.copy(cursor = cursor, direction = StaffDocumentDirection.ASC))
        }
        assertFailsWith<InputValidationException> {
            store.listStaffPage(base.copy(cursor = cursor, studentId = 13))
        }
        assertFailsWith<InputValidationException> {
            store.listStaffPage(base.copy(cursor = cursor, ownerUserId = 7))
        }
    }

    @Test
    fun `staff ownership and content filters are applied before the page limit`() {
        val db = databaseWithCourse("staff-document-filters-${java.util.UUID.randomUUID()}")
        var sequence = 0
        val store =
            DocumentStore(
                db,
                newDocumentId = { "Doc%09d".format(Locale.ROOT, ++sequence) },
                nowMillis = { sequence.toLong() },
            )
        repeat(8) { index ->
            val author = if (index % 2 == 0) 8L else 7L
            val student = if (index < 6) 13L else 14L
            val content =
                if (index == 7) {
                    document("", studentId = student)
                } else {
                    document("Document $index", studentId = student)
                }
            assertTrue(
                store.create(1, student, author, content, expectedCourseRevision = 1) is
                    DocumentCreateStoreOutcome.Created,
            )
        }

        val query =
            StaffDocumentPageQuery(
                courseId = 1,
                ownerUserId = 7,
                studentId = 13,
                hasContent = true,
                sort = StaffDocumentSort.MODIFIED,
                direction = StaffDocumentDirection.DESC,
                limit = 3,
                cursor = null,
            )
        val page = store.listStaffPage(query)
        assertEquals(listOf("Document 5", "Document 3", "Document 1"), page.items.map(StoredStaffDocumentSummary::title))
        assertNull(page.nextCursor)

        val emptyOnly =
            store.listStaffPage(
                query.copy(
                    studentId = 14,
                    hasContent = false,
                    limit = 1,
                ),
            )
        assertEquals(listOf(""), emptyOnly.items.map(StoredStaffDocumentSummary::title))
    }

    private val validAnnotation =
        """
        {
          "id":"Annot0000001",
          "region":{"startLine":2,"startColumn":1,"endLine":2,"endColumn":4},
          "markdown":"Use a clearer name",
          "tone":"note",
          "staffOnly":false
        }
        """.trimIndent()

    private val validDocument =
        """
        {
          "encoding":"hanami-markdown",
          "studentId":"13",
          "title":"Feedback",
          "blocks":[
            {"type":"comment","id":"Comment00001","content":"Good work"},
            {"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"main.kt","exerciseId":2,"submissionId":3}}
          ],
          "fileAnnotations":{"1/m/main.kt@2:3":[]}
        }
        """.trimIndent()

    @Test
    fun `rejects derived file line counts`() {
        val withCount =
            validDocument.replace(
                """"id":"File00000001","ref"""",
                """"id":"File00000001","lineCount":42,"ref"""",
            )
        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(withCount, studentId = 13)
        }
    }

    @Test
    fun `accepts the canonical stored document`() {
        val withAnnotation = validDocument.replace("[]", "[$validAnnotation]")
        val validated = StoredDocumentValidator.validate(withAnnotation, studentId = 13)

        assertEquals(StoredDocumentEncoding.HANAMI_MARKDOWN, validated.encoding)
    }

    @Test
    fun `rejects a document title that could make summary pages unbounded`() {
        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(
                validDocument.replace("Feedback", "x".repeat(MAX_DOCUMENT_TITLE_CHARS + 1)),
                studentId = 13,
            )
        }
    }

    @Test
    fun `bounds the combined persisted comment and annotation count`() {
        fun withAnnotation(content: String): String =
            content.replace(
                """"fileAnnotations":{}""",
                """"fileAnnotations":{"1/m/main.kt@2:3":[$validAnnotation]}""",
            )

        StoredDocumentValidator.validate(
            withAnnotation(document("At the limit", commentCount = MAX_DOCUMENT_COMMENT_COUNT - 1)),
            studentId = 13,
        )

        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(
                withAnnotation(document("Over the limit", commentCount = MAX_DOCUMENT_COMMENT_COUNT)),
                studentId = 13,
            )
        }
    }

    @Test
    fun `OpenAPI contract serializes to the stored document format`() {
        val contract =
            StoredDocumentContract(
                encoding = StoredDocumentEncoding.HANAMI_MARKDOWN,
                studentId = "13",
                title = "Feedback",
                blocks =
                    listOf(
                        StoredCommentBlock(
                            id = "Comment00001",
                            content = "Good work",
                        ),
                        StoredFileBlock(
                            id = "File00000001",
                            ref = StoredFileReference(1, "m", "main.kt", 2, 3),
                        ),
                    ),
                fileAnnotations =
                    mapOf(
                        "1/m/main.kt@2:3" to
                            listOf(
                                FileAnnotation(
                                    id = "Annot0000001",
                                    region = AnnotationRegion(startLine = 2),
                                    markdown = "Use a clearer name",
                                    tone = "note",
                                    staffOnly = false,
                                ),
                            ),
                    ),
            )

        val encoded = Json.encodeToString(contract)
        val validated = StoredDocumentValidator.validate(encoded, studentId = 13)

        assertEquals(
            Json.parseToJsonElement(encoded),
            Json.encodeToJsonElement(StoredDocumentDraft.serializer(), validated),
        )
    }

    @Test
    fun `rejects unsupported comment sources`() {
        val source =
            """"source":{"type":"aplus-feedback","submissionId":3,"href":"https://plus.example.test/submissions/3","quote":"Great work","prefix":"Result: ","suffix":".","occurrence":0}"""
        val withSource = validDocument.replace("\"content\":\"Good work\"}", "\"content\":\"Good work\",$source}")

        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(withSource, studentId = 13)
        }
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(
                withSource.replace("\"submissionId\":3", "\"submissionId\":9007199254740992"),
                13,
            )
        }
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(
                withSource.replace("\"occurrence\":0", "\"occurrence\":9007199254740992"),
                13,
            )
        }
    }

    @Test
    fun `client document drafts cannot supply comment authors`() {
        val withAuthor =
            validDocument.replace(
                """"content":"Good work"""",
                """"content":"Good work","authorUserId":7""",
            )
        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(withAuthor, studentId = 13)
        }
    }

    @Test
    fun `rejects in-memory documents and route student mismatches`() {
        assertFailsWith<IllegalArgumentException> {
            val withoutEncoding = validDocument.replace("\"encoding\":\"hanami-markdown\",", "")
            StoredDocumentValidator.validate(withoutEncoding, 13)
        }
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(validDocument, 14)
        }
    }

    @Test
    fun `rejects malformed blocks and duplicate ids`() {
        val duplicate = validDocument.replace("\"File00000001\"", "\"Comment00001\"")

        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(duplicate, 13)
        }
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(
                validDocument.replace(
                    "{\"type\":\"comment\",\"id\":\"Comment00001\",\"content\":\"Good work\"}",
                    "{\"type\":\"comment\",\"id\":\"Comment00001\"}",
                ),
                13,
            )
        }
    }

    @Test
    fun `rejects duplicate file block references`() {
        val duplicateReference =
            validDocument.replace(
                """
                {"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"main.kt","exerciseId":2,"submissionId":3}}
                """.trimIndent(),
                """
                {"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"main.kt","exerciseId":2,"submissionId":3}},
                {"type":"file","id":"File00000002","ref":{"weekId":1,"module":"m","filename":"main.kt","exerciseId":2,"submissionId":3}}
                """.trimIndent(),
            )

        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(duplicateReference, studentId = 13)
        }
    }

    @Test
    fun `rejects block ids outside the generated id contract`() {
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(validDocument.replace("Comment00001", "comment-1"), 13)
        }
    }

    @Test
    fun `rejects non-positive file reference identifiers`() {
        mapOf("weekId" to 1, "exerciseId" to 2, "submissionId" to 3).forEach { (field, value) ->
            assertFailsWith<IllegalArgumentException> {
                StoredDocumentValidator.validate(
                    validDocument.replace("\"$field\":$value", "\"$field\":0"),
                    13,
                )
            }
        }
    }

    @Test
    fun `rejects incomplete or malformed native annotations`() {
        val withoutMarkdown =
            validAnnotation.replace(
                "\"markdown\":\"Use a clearer name\"",
                "",
            )
        val invalidRegion = validAnnotation.replace("\"startLine\":2", "\"startLine\":0")

        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(validDocument.replace("[]", "[$withoutMarkdown]"), 13)
        }
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(validDocument.replace("[]", "[$invalidRegion]"), 13)
        }
    }

    @Test
    fun `rejects duplicate annotation ids`() {
        assertFailsWith<IllegalArgumentException> {
            StoredDocumentValidator.validate(
                validDocument.replace("[]", "[$validAnnotation,$validAnnotation]"),
                13,
            )
        }
    }

    @Test
    fun `document annotation maps use canonical versioned file keys`() {
        val withAnnotation = validDocument.replace("[]", "[$validAnnotation]")
        listOf(
            withAnnotation.replace(
                """"fileAnnotations":{"1/m/main.kt@2:3"""",
                """"fileAnnotations":{"0/m/main.kt@2:3"""",
            ),
            withAnnotation.replace(
                """"fileAnnotations":{"1/m/main.kt@2:3"""",
                """"fileAnnotations":{"https://example.test/main.kt"""",
            ),
            withAnnotation.replace(
                """"fileAnnotations":{"1/m/main.kt@2:3"""",
                """"fileAnnotations":{"1/m/%2e%2e@2:3"""",
            ),
        ).forEach { invalid ->
            assertFailsWith<InputValidationException> {
                StoredDocumentValidator.validate(invalid, studentId = 13)
            }
        }
    }

    @Test
    fun `document blocks and annotations share one generated id namespace`() {
        val colliding =
            validDocument
                .replace(
                    "[]",
                    "[$validAnnotation]",
                ).replace(
                    "Annot0000001",
                    "File00000001",
                )

        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(colliding, studentId = 13)
        }
    }

    @Test
    fun `file references reject ids that cannot round trip through JavaScript`() {
        mapOf("weekId" to 1, "exerciseId" to 2, "submissionId" to 3).forEach { (field, value) ->
            val unsafe =
                validDocument.replace(
                    """"$field":$value""",
                    """"$field":9007199254740992""",
                )
            assertFailsWith<InputValidationException> {
                StoredDocumentValidator.validate(unsafe, studentId = 13)
            }
        }
    }

    @Test
    fun `comment attribution rejects an editor id that cannot round trip through JavaScript`() {
        assertFailsWith<IllegalArgumentException> {
            DocumentAuthorStamping.stamp(
                StoredDocumentValidator.validate(validDocument, 13),
                previous = null,
                editorUserId = 9_007_199_254_740_992L,
            )
        }
    }

    @Test
    fun `new attribution does not trust an unreadable stored revision`() {
        val stamped =
            DocumentAuthorStamping.stamp(
                StoredDocumentValidator.validate(validDocument, 13),
                "not-json",
                editorUserId = 10,
            )
        assertTrue(""""authorUserId":10""" in stamped)
    }

    @Test
    fun `new attribution replaces invalid stored authors`() {
        val content = validDocument.replace("[]", "[$validAnnotation]")
        val draft = StoredDocumentValidator.validate(content, 13)
        val invalidPrevious =
            DocumentAuthorStamping
                .stamp(draft, previous = null, editorUserId = 7)
                .replace(""""authorUserId":7""", """"authorUserId":-1""")

        val restamped =
            Json.decodeFromString<StoredDocumentContract>(
                DocumentAuthorStamping.stamp(draft, invalidPrevious, editorUserId = 10),
            )

        assertEquals(
            10L,
            restamped.blocks
                .filterIsInstance<StoredCommentBlock>()
                .single()
                .authorUserId,
        )
        assertEquals(
            10L,
            restamped.fileAnnotations.values
                .flatten()
                .single()
                .authorUserId,
        )
    }

    @Test
    fun `changing a content id to another kind starts new attribution`() {
        val previous =
            """
            {
              "encoding":"hanami-markdown",
              "studentId":"13",
              "title":"Feedback",
              "blocks":[{"type":"comment","id":"SharedId0001","content":"Comment"}],
              "fileAnnotations":{}
            }
            """.trimIndent()
        val next =
            """
            {
              "encoding":"hanami-markdown",
              "studentId":"13",
              "title":"Feedback",
              "blocks":[],
              "fileAnnotations":{
                "1/m/main.kt@2:3":[{
                  "id":"SharedId0001",
                  "region":{"startLine":1},
                  "markdown":"Annotation",
                  "tone":"note",
                  "staffOnly":false
                }]
              }
            }
            """.trimIndent()
        val storedPrevious =
            DocumentAuthorStamping.stamp(
                StoredDocumentValidator.validate(previous, 13),
                previous = null,
                editorUserId = 7,
            )
        val restamped =
            Json.decodeFromString<StoredDocumentContract>(
                DocumentAuthorStamping.stamp(
                    StoredDocumentValidator.validate(next, 13),
                    storedPrevious,
                    editorUserId = 10,
                ),
            )

        assertEquals(
            10L,
            restamped.fileAnnotations.values
                .flatten()
                .single()
                .authorUserId,
        )
    }

    @Test
    fun `author stamping keeps stored documents below the readable response ceiling`() {
        val content =
            """
            {
              "encoding":"hanami-markdown",
              "studentId":"13",
              "title":"Feedback",
              "blocks":[{"type":"comment","id":"Comment00001","content":"${"x".repeat(MAX_STORED_DOCUMENT_BYTES)}"}],
              "fileAnnotations":{}
            }
            """.trimIndent()

        assertFailsWith<InputValidationException> {
            DocumentAuthorStamping.stamp(
                StoredDocumentValidator.validate(content, 13),
                previous = null,
                editorUserId = 10,
            )
        }
    }

    @Test
    fun `updates require the current revision and always advance it`() {
        val db = databaseWithCourse("documents-${java.util.UUID.randomUUID()}")
        val store = DocumentStore(db) { 100L }
        val created =
            (
                store.create(
                    1,
                    13,
                    7,
                    validDocument,
                    expectedCourseRevision = 1,
                ) as DocumentCreateStoreOutcome.Created
            ).record
        val edited = validDocument.replace("Feedback", "Edited")

        val updated =
            store.update(
                DocumentUpdateRequest(
                    courseId = 1,
                    studentId = 13,
                    documentId = created.id,
                    content = edited,
                    expectedUpdatedAtMillis = created.updatedAtMillis,
                    expectedCourseRevision = 1,
                ),
            )
        val updatedAtMillis = (updated as DocumentUpdateStoreOutcome.Updated).revision

        assertEquals(101L, updatedAtMillis)
        assertEquals(
            DocumentUpdateStoreOutcome.NotUpdated,
            store.update(
                DocumentUpdateRequest(
                    courseId = 1,
                    studentId = 13,
                    documentId = created.id,
                    content = validDocument,
                    expectedUpdatedAtMillis = created.updatedAtMillis,
                    expectedCourseRevision = 1,
                ),
            ),
        )
        assertTrue("Edited" in store.find(1, created.id)!!.content)
        val pageQuery =
            StaffDocumentPageQuery(
                courseId = 1,
                ownerUserId = null,
                studentId = 13,
                hasContent = null,
                sort = StaffDocumentSort.MODIFIED,
                direction = StaffDocumentDirection.DESC,
                limit = DEFAULT_STAFF_DOCUMENT_PAGE_SIZE,
                cursor = null,
            )
        assertEquals(
            "Edited",
            store
                .listStaffPage(pageQuery)
                .items
                .single()
                .title,
        )
        assertEquals(
            DocumentDeleteStoreOutcome.Deleted,
            store.delete(
                1,
                13,
                created.id,
                expectedUpdatedAtMillis = updatedAtMillis,
                expectedCourseRevision = 1,
            ),
        )
        assertTrue(store.listStaffPage(pageQuery).items.isEmpty())
    }

    @Test
    fun `failed delivery cannot roll an old share claim into a recreated course`() {
        val db = databaseWithCourse("document-share-generation-${java.util.UUID.randomUUID()}")
        val times = ArrayDeque(listOf(100L, 100L, 101L))
        val store =
            DocumentStore(
                db,
                newDocumentId = { "SameDoc00001" },
                nowMillis = times::removeFirst,
            )
        val original =
            (
                store.create(
                    1,
                    13,
                    7,
                    validDocument,
                    expectedCourseRevision = 1,
                ) as DocumentCreateStoreOutcome.Created
            ).record
        val shared = validDocument.replace("\"blocks\"", "\"sharedWithStudent\":true,\"blocks\"")
        val claimed =
            store.update(
                DocumentUpdateRequest(
                    courseId = 1,
                    studentId = 13,
                    documentId = original.id,
                    content = shared,
                    expectedUpdatedAtMillis = original.updatedAtMillis,
                    expectedCourseRevision = 1,
                ),
            ) as DocumentUpdateStoreOutcome.Updated
        assertEquals(101L, claimed.revision)

        val courses = CourseConfigurationRepository(db)
        assertTrue(courses.delete(1, expectedRevision = 1))
        val recreated = courses.create(testCourseConfiguration())
        assertEquals(2L, recreated.revision)
        val replacementContent = validDocument.replace("Feedback", "Replacement")
        val replacement =
            store.create(
                1,
                13,
                7,
                replacementContent,
                expectedCourseRevision = recreated.revision,
            ) as DocumentCreateStoreOutcome.Created
        assertEquals(original.id, replacement.record.id)
        assertEquals(claimed.revision, replacement.record.updatedAtMillis)

        assertNull(
            store.updateAfterFailedDelivery(
                1,
                13,
                original.id,
                original.content,
                expectedUpdatedAtMillis = claimed.revision,
                expectedCourseRevision = 1,
            ),
        )
        assertTrue("Replacement" in requireNotNull(store.find(1, original.id)).content)
    }
}
