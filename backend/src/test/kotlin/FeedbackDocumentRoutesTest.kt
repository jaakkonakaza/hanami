package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedbackDocumentRoutesTest : RouteTestSupport() {
    @Test
    fun `document writes require JSON content`() =
        withApp {
            val response =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Text.Plain)
                    setBody("not json")
                }
            assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
            assertTrue("unsupported_media_type" in response.bodyAsText())
        }

    @Test
    fun `document writes reject invalid block ids`() =
        withApp {
            val response =
                client.post("/internal/frontend/courses/1/students/12/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """{"encoding":"hanami-markdown","studentId":"12","title":"","blocks":[{"type":"comment","id":"comment-1","content":"note"}],"fileAnnotations":{}}""",
                    )
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("invalid_document" in response.bodyAsText())
        }

    @Test
    fun `document creation requires an enrolled student`() =
        withApp {
            val response =
                client.post("/internal/frontend/courses/1/students/999/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """{"encoding":"hanami-markdown","studentId":"999","title":"Feedback","blocks":[],"fileAnnotations":{}}""",
                    )
                }

            assertEquals(HttpStatusCode.NotFound, response.status)
            assertTrue("not_found" in response.bodyAsText())
        }

    @Test
    fun `documents round-trip and are summarized per course`() =
        withApp {
            val annotation = storedAnnotation("Annot0000001", "x")
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"Week 1","blocks":[],"fileAnnotations":{"1/m/hello.py@100:1":[$annotation]}}"""
            val documentId = createDocument(12, doc)

            val get = client.get("/internal/frontend/courses/1/students/12/documents/$documentId") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, get.status)
            assertTrue(""""id":"Annot0000001"""" in get.bodyAsText())
            assertTrue(""""authorUserId":11""" in get.bodyAsText())

            val revision = documentRevision(documentId)
            val put =
                client.put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody(doc.replace("Week 1", "Week 2"))
                }
            assertEquals(HttpStatusCode.NoContent, put.status)

            val list =
                client.get("/internal/frontend/courses/1/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            val listBody = list.bodyAsText()
            assertTrue(""""id":"$documentId"""" in listBody)
            assertTrue(""""studentId":12""" in listBody)
            assertTrue(""""student":{"id":12,"username":"student","fullName":"Stacy Student"""" in listBody)
            assertTrue(""""email":""" !in listBody)
            assertTrue(""""studentId":"""" !in listBody)
            assertTrue(""""commentCount":1""" in listBody)
            assertTrue(""""title":"Week 2"""" in listBody)
            assertTrue(""""sharedWithStudent":false""" in listBody, "unshared docs report false")
            val cachedList =
                client.get("/internal/frontend/courses/1/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(listBody, cachedList.bodyAsText())
        }

    @Test
    fun `summary reports sharedWithStudent when the document is shared`() =
        withApp {
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"Shared","sharedWithStudent":true,"blocks":[],"fileAnnotations":{}}"""
            createDocument(12, doc)

            val listBody =
                client
                    .get("/internal/frontend/courses/1/documents?studentId=12") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(""""sharedWithStudent":true""" in listBody, "shared docs report true, got: $listBody")
        }

    @Test
    fun `student summary count excludes staff-only comments and annotations`() =
        withApp {
            val visibleAnnotation = storedAnnotation("Visible00001", "visible")
            val staffAnnotation = storedAnnotation("Private00001", "private", line = 2, staffOnly = true)
            val document =
                """{"encoding":"hanami-markdown","studentId":"12","title":"Mixed","sharedWithStudent":true,"blocks":[{"type":"comment","id":"Comment00001","content":"visible"},{"type":"comment","id":"Comment00002","content":"private","staffOnly":true}],"fileAnnotations":{"1/m/hello.py@100:1":[$visibleAnnotation,$staffAnnotation]}}"""
            val documentId = createDocument(12, document)

            val student =
                client.get("/internal/frontend/courses/1/my/documents") {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertTrue(
                """"id":"$documentId","title":"Mixed","commentCount":2""" in student.bodyAsText(),
                student.bodyAsText(),
            )
            val staff =
                client.get("/internal/frontend/courses/1/documents") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertTrue(""""commentCount":4""" in staff.bodyAsText(), staff.bodyAsText())
        }

    @Test
    fun `assistant deletes a document`() =
        withApp {
            val documentId = createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Week 1","blocks":[],"fileAnnotations":{}}""")
            val revision = documentRevision(documentId)

            val deleted =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)

            val get = client.get("/internal/frontend/courses/1/students/12/documents/$documentId") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, get.status)

            val again =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                }
            assertEquals(HttpStatusCode.NotFound, again.status)
        }

    @Test
    fun `document updates and deletes require and compare strong revisions`() =
        withApp {
            val documentId =
                createDocument(
                    12,
                    """{"encoding":"hanami-markdown","studentId":"12","title":"Draft","blocks":[],"fileAnnotations":{}}""",
                )
            val revision = documentRevision(documentId)

            val missingUpdate =
                client.put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"encoding":"hanami-markdown","studentId":"12","title":"Edited","blocks":[],"fileAnnotations":{}}""")
                }
            assertEquals(428, missingUpdate.status.value)
            assertTrue("revision_required" in missingUpdate.bodyAsText())

            val missingDelete =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(428, missingDelete.status.value)
            assertTrue("revision_required" in missingDelete.bodyAsText())

            val unsafeRevision =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"9007199254740992\"")
                }
            assertEquals(428, unsafeRevision.status.value)
            assertTrue("revision_required" in unsafeRevision.bodyAsText())

            val updated =
                client.put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.Application.Json)
                    setBody("""{"encoding":"hanami-markdown","studentId":"12","title":"Edited","blocks":[],"fileAnnotations":{}}""")
                }
            assertEquals(HttpStatusCode.NoContent, updated.status)
            val currentRevision = requireNotNull(updated.headers[HttpHeaders.ETag]).trim('"').toLong()

            val staleDelete =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                }
            assertEquals(HttpStatusCode.Conflict, staleDelete.status)
            assertTrue("revision_conflict" in staleDelete.bodyAsText())
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/1/documents/$documentId") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )

            val deleted =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(ASSISTANT_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$currentRevision\"")
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)
        }

    @Test
    fun `staff document filters reject student ids that cannot round trip through JavaScript`() =
        withApp {
            val response =
                client.get("/internal/frontend/courses/1/documents?studentId=9007199254740992") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("bad_request" in response.bodyAsText())
        }

    @Test
    fun `teacher deletes another author's shared document`() =
        withApp {
            val documentId = createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Shared","sharedWithStudent":true,"blocks":[],"fileAnnotations":{}}""")
            val revision = documentRevision(documentId)

            val deleted =
                client.delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)

            val get = client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, get.status)
        }

    @Test
    fun `staff-only comment blocks are stripped from shared documents served to the student`() =
        withApp {
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"Review","sharedWithStudent":true,"blocks":[{"type":"comment","id":"Comment00001","content":"<p>visible note</p>"},{"type":"comment","id":"Comment00002","content":"<p>secret note</p>","staffOnly":true},{"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"hello.py","exerciseId":100,"submissionId":1}}],"fileAnnotations":{}}"""
            val documentId = createDocument(12, doc)

            val response = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val summary = response.bodyAsText()
            assertTrue(""""id":"$documentId"""" in summary)
            assertTrue("visible note" !in summary, "the bounded list must not embed document content")
            val body =
                client
                    .get("/internal/frontend/courses/1/my/documents/$documentId") {
                        tokenHeader(STUDENT_TOKEN)
                    }.bodyAsText()
            assertTrue("visible note" in body)
            assertTrue("secret note" !in body, "staff-only comment block must not be served to the student")
            assertTrue(""""type":"file"""" in body, "file blocks must pass through unchanged")
        }

    @Test
    fun `staff-only annotations are stripped from shared documents served to the student`() =
        withApp {
            val visible = storedAnnotation("Visible00001", "visible finding")
            val secret = storedAnnotation("Private00001", "secret finding", line = 2, staffOnly = true)
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"Review","sharedWithStudent":true,"blocks":[{"type":"file","id":"File00000001","ref":{"weekId":1,"module":"m","filename":"hello.py","exerciseId":100,"submissionId":1}}],"fileAnnotations":{"1/m/hello.py@100:1":[$visible,$secret]}}"""
            val documentId = createDocument(12, doc)

            val response = client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            val summary = response.bodyAsText()
            assertTrue("visible finding" !in summary, "the bounded list must not embed document content")
            val body =
                client
                    .get("/internal/frontend/courses/1/my/documents/$documentId") {
                        tokenHeader(STUDENT_TOKEN)
                    }.bodyAsText()
            assertTrue("visible finding" in body)
            assertTrue("secret finding" !in body, "student response must omit staff-only annotations")
        }

    @Test
    fun `document lookup by id serves staff fully and the owning student stripped`() =
        withApp {
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"Review","sharedWithStudent":true,"blocks":[{"type":"comment","id":"Comment00001","content":"<p>visible note</p>"},{"type":"comment","id":"Comment00002","content":"<p>secret note</p>","staffOnly":true}],"fileAnnotations":{}}"""
            val documentId = createDocument(12, doc)

            val staff = client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, staff.status)
            val staffBody = staff.bodyAsText()
            assertTrue(""""studentId":12""" in staffBody)
            assertTrue(""""sharedWithStudent":true""" in staffBody)
            assertTrue("secret note" in staffBody, "staff see staff-only content")

            val student = client.get("/internal/frontend/courses/1/my/documents/$documentId") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.OK, student.status)
            val studentBody = student.bodyAsText()
            assertTrue("visible note" in studentBody)
            assertTrue("secret note" !in studentBody, "staff-only content is stripped for the student")
            assertTrue("authorUserId" !in studentBody)
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(STUDENT_TOKEN) }.status,
            )
        }

    @Test
    fun `assistants only see and touch their own documents`() =
        withApp {
            val documentId = createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Mine","blocks":[],"fileAnnotations":{}}""")
            val currentRevision = documentRevision(documentId)

            val list = client.get("/internal/frontend/courses/1/documents") { tokenHeader(ASSISTANT2_TOKEN) }.bodyAsText()
            assertTrue(""""id":"$documentId"""" !in list, "foreign documents stay out of the course list")
            val perStudent =
                client
                    .get("/internal/frontend/courses/1/documents?studentId=12") { tokenHeader(ASSISTANT2_TOKEN) }
                    .bodyAsText()
            assertTrue(""""id":"$documentId"""" !in perStudent)
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(ASSISTANT2_TOKEN) }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/internal/frontend/courses/1/students/12/documents/$documentId") { tokenHeader(ASSISTANT2_TOKEN) }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                        tokenHeader(ASSISTANT2_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$currentRevision\"")
                        contentType(ContentType.Application.Json)
                        setBody("""{"encoding":"hanami-markdown","studentId":"12","title":"Hijacked","blocks":[],"fileAnnotations":{}}""")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .delete("/internal/frontend/courses/1/students/12/documents/$documentId") {
                        tokenHeader(ASSISTANT2_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$currentRevision\"")
                    }.status,
            )

            val teacherList = client.get("/internal/frontend/courses/1/documents") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            assertTrue(""""id":"$documentId"""" in teacherList)
            assertTrue("authorUserId" !in teacherList, "bounded summaries do not expose ownership metadata: $teacherList")
            val revision = documentRevision(documentId)
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                        tokenHeader(TEACHER_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$revision\"")
                        contentType(ContentType.Application.Json)
                        setBody("""{"encoding":"hanami-markdown","studentId":"12","title":"Teacher touch-up","blocks":[],"fileAnnotations":{}}""")
                    }.status,
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/courses/1/documents/$documentId") { tokenHeader(ASSISTANT_TOKEN) }.status,
                "a teacher edit must not reassign ownership away from the assistant",
            )
        }

    @Test
    fun `document comments are stamped with their creator and keep it across editors`() =
        withApp {
            val doc = """{"encoding":"hanami-markdown","studentId":"12","title":"","blocks":[{"type":"comment","id":"Comment00001","content":"<p>by assistant</p>"}],"fileAnnotations":{}}"""
            val documentId = createDocument(12, doc)

            val created =
                client
                    .get("/internal/frontend/courses/1/students/12/documents/$documentId") { tokenHeader(ASSISTANT_TOKEN) }
                    .bodyAsText()
            assertTrue(
                """"id":"Comment00001","content":"<p>by assistant</p>","authorUserId":11""" in created,
                "new comments are stamped with the caller: $created",
            )

            val edited = """{"encoding":"hanami-markdown","studentId":"12","title":"","blocks":[{"type":"comment","id":"Comment00001","content":"<p>by assistant</p>"},{"type":"comment","id":"Comment00002","content":"<p>by teacher</p>"}],"fileAnnotations":{}}"""
            val revision = documentRevision(documentId)
            assertEquals(
                HttpStatusCode.NoContent,
                client
                    .put("/internal/frontend/courses/1/students/12/documents/$documentId") {
                        tokenHeader(TEACHER_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$revision\"")
                        contentType(ContentType.Application.Json)
                        setBody(edited)
                    }.status,
            )
            val after =
                client
                    .get("/internal/frontend/courses/1/students/12/documents/$documentId") { tokenHeader(TEACHER_TOKEN) }
                    .bodyAsText()
            assertTrue(
                """"id":"Comment00001","content":"<p>by assistant</p>","authorUserId":11""" in after,
                "existing comments keep their creator: $after",
            )
            assertTrue(
                """"id":"Comment00002","content":"<p>by teacher</p>","authorUserId":10""" in after,
                "the teacher's new comment is stamped with them: $after",
            )
        }

    @Test
    fun `student document lookup hides unshared and foreign documents`() =
        withApp {
            val unshared = createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Draft","blocks":[],"fileAnnotations":{}}""")
            val ownUnshared = client.get("/internal/frontend/courses/1/my/documents/$unshared") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, ownUnshared.status, "an unshared document stays invisible to its student")

            val foreign = createDocument(13, """{"encoding":"hanami-markdown","studentId":"13","title":"Other","sharedWithStudent":true,"blocks":[],"fileAnnotations":{}}""")
            val otherStudents = client.get("/internal/frontend/courses/1/my/documents/$foreign") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, otherStudents.status, "another student's shared document reads as missing")
        }

    @Test
    fun `staff document lookup rejects students and hides missing documents from staff`() =
        withApp {
            val unshared = createDocument(12, """{"encoding":"hanami-markdown","studentId":"12","title":"Draft","blocks":[],"fileAnnotations":{}}""")
            val get = client.get("/internal/frontend/courses/1/documents/$unshared") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, get.status, "student callers cannot use staff document routes")

            val foreign = createDocument(13, """{"encoding":"hanami-markdown","studentId":"13","title":"Other","sharedWithStudent":true,"blocks":[],"fileAnnotations":{}}""")
            val other = client.get("/internal/frontend/courses/1/documents/$foreign") { tokenHeader(STUDENT_TOKEN) }
            assertEquals(HttpStatusCode.Forbidden, other.status, "student callers cannot use staff document routes")

            val missing = client.get("/internal/frontend/courses/1/documents/Missing00001") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, missing.status)

            val malformed = client.get("/internal/frontend/courses/1/documents/not-an-id!") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.NotFound, malformed.status, "a malformed id reads the same as a missing one")

            val anonymous = client.get("/internal/frontend/courses/1/documents/$unshared")
            assertEquals(HttpStatusCode.Unauthorized, anonymous.status)
        }
}
