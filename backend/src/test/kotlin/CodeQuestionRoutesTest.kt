package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.codequestions.CodeQuestionLimits
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CodeQuestionRoutesTest : RouteTestSupport() {
    @Test
    fun `student uploads text and annotated questions round-trip`() =
        withApp {
            val created = upload(STUDENT_TOKEN, "Why does this fail?", "main.py", "print('hello')\n")
            assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
            val createdBody = created.json()
            val requestId = createdBody.string("id")
            val revision = createdBody.long("updatedAtMillis")

            val mine =
                client.get("/internal/frontend/courses/1/code-questions/mine") {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, mine.status)
            assertTrue(requestId in mine.bodyAsText())

            val detail = getDetail(STUDENT_TOKEN, requestId)
            assertEquals(HttpStatusCode.OK, detail.status)
            val detailBody = detail.json()
            assertTrue(detailBody.boolean("editable"))
            val fileId =
                detailBody["files"]!!
                    .jsonArray
                    .single()
                    .jsonObject
                    .string("id")

            val file =
                client.get(
                    "/internal/frontend/courses/1/code-questions/$requestId/files/$fileId",
                ) {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, file.status)
            assertEquals("print('hello')\n", file.json().string("content"))
            assertEquals(
                testCourseConfiguration().highlightLanguages,
                file
                    .json()
                    .getValue("highlightLanguages")
                    .jsonArray
                    .map(JsonElement::jsonPrimitive)
                    .map(JsonPrimitive::content),
            )

            val update =
                client.put("/internal/frontend/courses/1/code-questions/$requestId") {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "title": "A better title",
                          "retentionDays": 30,
                          "questions": [{
                            "id": "question0001",
                            "fileId": "$fileId",
                            "region": {"startLine": 1, "startColumn": 1, "endLine": 1, "endColumn": 5},
                            "markdown": "Why is this line wrong?"
                          }]
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, update.status, update.bodyAsText())
            assertNotNull(update.headers[HttpHeaders.ETag])

            val updatedBody = getDetail(STUDENT_TOKEN, requestId).bodyAsText()
            assertTrue("A better title" in updatedBody)
            assertTrue("Why is this line wrong?" in updatedBody)
            assertTrue(""""questionCount":1""" in updatedBody)

            val stale =
                client.put("/internal/frontend/courses/1/code-questions/$requestId") {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Stale","retentionDays":7,"questions":[]}""")
                }
            assertEquals(HttpStatusCode.PreconditionFailed, stale.status)
            assertTrue("revision_conflict" in stale.bodyAsText())
        }

    @Test
    fun `student adds and removes files with revision checks`() =
        withApp {
            val created = upload(STUDENT_TOKEN, "Files", "main.py", "print('main')\n").json()
            val requestId = created.string("id")
            val initialRevision = created.long("updatedAtMillis")

            val added =
                addFile(
                    requestId,
                    initialRevision,
                    "settings.gradle.kts",
                    "rootProject.name = \"example\"\n",
                )
            assertEquals(HttpStatusCode.OK, added.status, added.bodyAsText())
            val addedBody = added.json()
            val addedRevision = addedBody.long("updatedAtMillis")
            val addedFile =
                addedBody
                    .getValue("files")
                    .jsonArray
                    .single { it.jsonObject.string("path") == "settings.gradle.kts" }
                    .jsonObject
            val addedFileId = addedFile.string("id")
            val stored =
                client.get(
                    "/internal/frontend/courses/1/code-questions/$requestId/files/$addedFileId",
                ) {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertEquals("rootProject.name = \"example\"\n", stored.json().string("content"))

            val staleAdd = addFile(requestId, initialRevision, "stale.kt", "val stale = true")
            assertEquals(HttpStatusCode.PreconditionFailed, staleAdd.status)

            val annotated =
                client.put("/internal/frontend/courses/1/code-questions/$requestId") {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$addedRevision\"")
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "title":"Files",
                          "retentionDays":7,
                          "questions":[{
                            "id":"question0002",
                            "fileId":"$addedFileId",
                            "region":{"startLine":1},
                            "markdown":"Why?"
                          }]
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.NoContent, annotated.status)
            val annotatedRevision =
                assertNotNull(annotated.headers[HttpHeaders.ETag])
                    .removeSurrounding("\"")
                    .toLong()
            val removed =
                client.delete(
                    "/internal/frontend/courses/1/code-questions/$requestId/files/$addedFileId",
                ) {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$annotatedRevision\"")
                }
            assertEquals(HttpStatusCode.OK, removed.status, removed.bodyAsText())
            val removedBody = removed.json()
            assertEquals(1, removedBody.getValue("files").jsonArray.size)
            assertTrue(removedBody.long("updatedAtMillis") > annotatedRevision)
            assertEquals(HttpStatusCode.NotFound, storedAgain(requestId, addedFileId).status)
            assertEquals(
                0,
                getDetail(STUDENT_TOKEN, requestId)
                    .json()
                    .getValue("questions")
                    .jsonArray.size,
            )

            val remainingFileId =
                removedBody
                    .getValue("files")
                    .jsonArray
                    .single()
                    .jsonObject
                    .string("id")
            val removeLast =
                client.delete(
                    "/internal/frontend/courses/1/code-questions/$requestId/files/$remainingFileId",
                ) {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"${removedBody.long("updatedAtMillis")}\"")
                }
            assertEquals(HttpStatusCode.BadRequest, removeLast.status)
        }

    @Test
    fun `student can add the full active file allowance in one multipart request`() =
        withApp {
            val created = upload(STUDENT_TOKEN, "Files", "empty.txt", byteArrayOf()).json()
            val requestId = created.string("id")
            val payload =
                ByteArray(512 * 1024) { index ->
                    if (index % 512 == 511) '\n'.code.toByte() else 'a'.code.toByte()
                }
            val response =
                client.post("/internal/frontend/courses/1/code-questions/$requestId/files") {
                    frontendSessionHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"${created.long("updatedAtMillis")}\"")
                    setBody(
                        MultiPartFormDataContent(
                            formData {
                                repeat(4) { index ->
                                    append(
                                        "files",
                                        payload,
                                        Headers.build {
                                            append(HttpHeaders.ContentType, ContentType.Text.Plain.toString())
                                            append(HttpHeaders.ContentDisposition, "filename=\"file-$index.txt\"")
                                        },
                                    )
                                }
                            },
                        ),
                    )
                }

            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertEquals(
                5,
                response
                    .json()
                    .getValue("files")
                    .jsonArray.size,
            )
        }

    @Test
    fun `authenticated share is limited to owner and course staff`() =
        withApp {
            val created =
                upload(STUDENT_TOKEN, "Private question", "main.kt", "fun main() = Unit")
                    .json()
            val requestId = created.string("id")
            val revision = created.long("updatedAtMillis")

            assertEquals(HttpStatusCode.NotFound, getDetail(OTHER_STUDENT_TOKEN, requestId).status)
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .delete("/internal/frontend/courses/1/code-questions/$requestId") {
                        tokenHeader(OTHER_STUDENT_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$revision\"")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .get("/internal/frontend/courses/1/code-questions") {
                        tokenHeader(STUDENT_TOKEN)
                    }.status,
            )

            val assistant = getDetail(ASSISTANT_TOKEN, requestId)
            assertEquals(HttpStatusCode.OK, assistant.status)
            assertTrue(!assistant.json().boolean("editable"))

            val staffList =
                client.get("/internal/frontend/courses/1/code-questions") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, staffList.status)
            val body = staffList.bodyAsText()
            assertTrue(requestId in body)
            assertTrue(
                """"participantPageUrl":"http://aplus.test/def/current/teachers/participants/12"""" in
                    body,
                body,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get("/internal/frontend/courses/1/code-questions?limit=invalid") {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get(
                        "/internal/frontend/courses/1/code-questions?cursor=" +
                            "a".repeat(CodeQuestionLimits.MAX_CURSOR_CHARS + 1),
                    ) {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get("/internal/frontend/courses/1/code-questions?sort=unknown") {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get("/internal/frontend/courses/1/code-questions?direction=sideways") {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )

            assertEquals(
                HttpStatusCode.Forbidden,
                upload(ASSISTANT_TOKEN, "Staff cannot upload", "main.py", "pass").status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .put("/internal/frontend/courses/1/code-questions/$requestId") {
                        tokenHeader(ASSISTANT_TOKEN)
                        header(HttpHeaders.IfMatch, """"1"""")
                        contentType(ContentType.Application.Json)
                        setBody("""{"title":"Staff edit","retentionDays":7,"questions":[]}""")
                    }.status,
            )
            assertEquals(
                428,
                client
                    .delete("/internal/frontend/courses/1/code-questions/$requestId") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status.value,
            )
            assertEquals(
                HttpStatusCode.PreconditionFailed,
                client
                    .delete("/internal/frontend/courses/1/code-questions/$requestId") {
                        tokenHeader(ASSISTANT_TOKEN)
                        header(HttpHeaders.IfMatch, "\"${revision + 1}\"")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .delete("/internal/frontend/courses/1/code-questions/$requestId") {
                        tokenHeader(ASSISTANT_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$revision\"")
                    }.status,
            )
            assertEquals(HttpStatusCode.NotFound, getDetail(STUDENT_TOKEN, requestId).status)
        }

    @Test
    fun `uploads reject non-text files and enforce active byte quota`() =
        withApp {
            val binary = upload(STUDENT_TOKEN, "Binary", "bad.bin", byteArrayOf(1, 2, 3))
            assertEquals(HttpStatusCode.BadRequest, binary.status)

            val payload =
                ByteArray(500 * 1024) { index ->
                    if (index % 512 == 511) '\n'.code.toByte() else 'a'.code.toByte()
                }
            assertEquals(HttpStatusCode.Created, upload(STUDENT_TOKEN, "One", "one.txt", payload).status)
            assertEquals(HttpStatusCode.Created, upload(STUDENT_TOKEN, "Two", "two.txt", payload).status)
            assertEquals(HttpStatusCode.Created, upload(STUDENT_TOKEN, "Three", "three.txt", payload).status)
            assertEquals(HttpStatusCode.Created, upload(STUDENT_TOKEN, "Four", "four.txt", payload).status)
            val overQuota = upload(STUDENT_TOKEN, "Five", "five.txt", payload)
            assertEquals(HttpStatusCode.BadRequest, overQuota.status)
            assertTrue("active content quota exceeded" !in overQuota.bodyAsText())
        }

    @Test
    fun `uploads reject bidirectional controls in paths and source`() =
        withApp {
            val unsafeSource = upload(STUDENT_TOKEN, "Unsafe source", "main.kt", "val access = false // \u202E")
            assertEquals(HttpStatusCode.BadRequest, unsafeSource.status)

            val unsafePath = upload(STUDENT_TOKEN, "Unsafe path", "main\u202Ekt", "val access = false")
            assertEquals(HttpStatusCode.BadRequest, unsafePath.status)
        }

    @Test
    fun `multipart parsing rejects an oversized request before retaining every file`() =
        withApp {
            val payload =
                ByteArray(500 * 1024) { index ->
                    if (index % 512 == 511) '\n'.code.toByte() else 'a'.code.toByte()
                }
            val response =
                client.post("/internal/frontend/courses/1/code-questions") {
                    frontendSessionHeader(STUDENT_TOKEN)
                    setBody(
                        MultiPartFormDataContent(
                            formData {
                                append("title", "Too much at once")
                                append("retentionDays", "7")
                                repeat(5) { index ->
                                    append(
                                        "files",
                                        payload,
                                        Headers.build {
                                            append(HttpHeaders.ContentType, ContentType.Text.Plain.toString())
                                            append(HttpHeaders.ContentDisposition, "filename=\"file-$index.txt\"")
                                        },
                                    )
                                }
                            },
                        ),
                    )
                }

            assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
        }

    @Test
    fun `nullable response fields are always serialized and annotations match file bounds`() =
        withApp {
            val created = upload(STUDENT_TOKEN, "Bounds", "main.py", "abc\n")
            val requestId = created.json().string("id")
            val revision = created.json().long("updatedAtMillis")
            val mine = client.get("/internal/frontend/courses/1/code-questions/mine") { tokenHeader(STUDENT_TOKEN) }
            assertTrue(""""nextCursor":null""" in mine.bodyAsText(), mine.bodyAsText())
            val detail = getDetail(STUDENT_TOKEN, requestId)
            assertTrue(""""participantPageUrl":null""" in detail.bodyAsText(), detail.bodyAsText())
            val fileId =
                detail
                    .json()
                    .getValue("files")
                    .jsonArray
                    .single()
                    .jsonObject
                    .string("id")

            val outsideLine =
                client.put("/internal/frontend/courses/1/code-questions/$requestId") {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "title":"Bounds",
                          "retentionDays":7,
                          "questions":[{
                            "id":"question0003",
                            "fileId":"$fileId",
                            "region":{"startLine":1,"startColumn":5},
                            "markdown":"Outside"
                          }]
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, outsideLine.status)

            val unsafeMarkdown =
                client.put("/internal/frontend/courses/1/code-questions/$requestId") {
                    tokenHeader(STUDENT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "title":"Bounds",
                          "retentionDays":7,
                          "questions":[{
                            "id":"question0003",
                            "fileId":"$fileId",
                            "region":{"startLine":1},
                            "markdown":"Why?\u0007"
                          }]
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, unsafeMarkdown.status)

            val missingRevision =
                client.put("/internal/frontend/courses/1/code-questions/$requestId") {
                    tokenHeader(STUDENT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"title":"Bounds","retentionDays":7,"questions":[]}""")
                }
            assertEquals(428, missingRevision.status.value)
        }

    @Test
    fun `expired requests disappear from student and staff views`() {
        var now = 1_800_000_000_000L
        testApplication {
            application {
                mainModule(
                    testServices(
                        options =
                            TestServiceOptions(
                                seedFrontendSessions = true,
                                codeQuestionClock = { now },
                            ),
                    ),
                )
            }

            val requestId =
                upload(STUDENT_TOKEN, "Short lived", "main.py", "pass", retentionDays = 1)
                    .json()
                    .string("id")
            assertEquals(HttpStatusCode.OK, getDetail(STUDENT_TOKEN, requestId).status)

            now += 86_400_000

            assertEquals(HttpStatusCode.NotFound, getDetail(STUDENT_TOKEN, requestId).status)
            val mine =
                client
                    .get("/internal/frontend/courses/1/code-questions/mine") {
                        frontendSessionHeader(STUDENT_TOKEN)
                    }.bodyAsText()
            val staff =
                client
                    .get("/internal/frontend/courses/1/code-questions") {
                        frontendSessionHeader(ASSISTANT_TOKEN)
                    }.bodyAsText()
            assertTrue(requestId !in mine)
            assertTrue(requestId !in staff)
        }
    }

    @Test
    fun `staff list enriches only the students present on its bounded page`() =
        testApplication {
            val requestedUrls = AplusRequestLog()
            application {
                mainModule(
                    testServices(
                        aplus = fakeAplus(requestedUrls = requestedUrls),
                    ),
                )
            }
            val created = upload(STUDENT_TOKEN, "Bounded lookup", "main.py", "pass")
            assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
            requestedUrls.clear()

            val response =
                client.get("/internal/frontend/courses/1/code-questions?limit=1") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            val studentRequests = requestedUrls.filter { "/courses/1/students" in it }
            assertEquals(1, studentRequests.size, requestedUrls.toString())
            assertTrue("field=id" in studentRequests.single(), studentRequests.single())
            assertTrue("values=12" in studentRequests.single(), studentRequests.single())
        }

    private suspend fun ApplicationTestBuilder.upload(
        token: String,
        title: String,
        filename: String,
        content: String,
        retentionDays: Int = 7,
    ): HttpResponse = upload(token, title, filename, content.toByteArray(), retentionDays)

    private suspend fun ApplicationTestBuilder.upload(
        token: String,
        title: String,
        filename: String,
        content: ByteArray,
        retentionDays: Int = 7,
    ): HttpResponse =
        client.post("/internal/frontend/courses/1/code-questions") {
            frontendSessionHeader(token)
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append("title", title)
                        append("retentionDays", retentionDays.toString())
                        append(
                            "files",
                            content,
                            Headers.build {
                                append(HttpHeaders.ContentType, ContentType.Text.Plain.toString())
                                append(HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                            },
                        )
                    },
                ),
            )
        }

    private suspend fun ApplicationTestBuilder.getDetail(
        token: String,
        requestId: String,
    ): HttpResponse =
        client.get("/internal/frontend/courses/1/code-questions/$requestId") {
            frontendSessionHeader(token)
        }

    private suspend fun ApplicationTestBuilder.addFile(
        requestId: String,
        revision: Long,
        filename: String,
        content: String,
    ): HttpResponse =
        client.post("/internal/frontend/courses/1/code-questions/$requestId/files") {
            frontendSessionHeader(STUDENT_TOKEN)
            header(HttpHeaders.IfMatch, "\"$revision\"")
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append(
                            "files",
                            content.toByteArray(),
                            Headers.build {
                                append(HttpHeaders.ContentType, ContentType.Text.Plain.toString())
                                append(HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                            },
                        )
                    },
                ),
            )
        }

    private suspend fun ApplicationTestBuilder.storedAgain(
        requestId: String,
        fileId: String,
    ): HttpResponse =
        client.get("/internal/frontend/courses/1/code-questions/$requestId/files/$fileId") {
            tokenHeader(STUDENT_TOKEN)
        }

    private suspend fun HttpResponse.json(): JsonObject = Json.parseToJsonElement(bodyAsText()).jsonObject

    private fun JsonObject.string(name: String): String = getValue(name).jsonPrimitive.content

    private fun JsonObject.long(name: String): Long = getValue(name).jsonPrimitive.long

    private fun JsonObject.boolean(name: String): Boolean = getValue(name).jsonPrimitive.boolean
}
