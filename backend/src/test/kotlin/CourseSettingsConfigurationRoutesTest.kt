package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CourseSettingsConfigurationRoutesTest {
    @Test
    fun `listing staff courses does not preload structures or rosters`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            application { mainModule(testServices(aplus = fakeAplus(requestedPaths = requestedPaths))) }

            val response =
                client.get("/internal/frontend/courses") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertFalse(requestedPaths.any { it.endsWith("/courses/1/exercises") }, requestedPaths.toString())
            assertFalse(requestedPaths.any { it.endsWith("/courses/1/students") }, requestedPaths.toString())
        }

    @Test
    fun `configured settings use persisted data without A plus requests`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            application { mainModule(testServices(aplus = fakeAplus(requestedPaths = requestedPaths))) }
            client.get("/internal/frontend/session") { tokenHeader(TEACHER_TOKEN) }
            requestedPaths.clear()

            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.status,
            )
            assertEquals(emptyList(), requestedPaths)
            assertEquals(
                HttpStatusCode.OK,
                client.get("/internal/frontend/course-configurations/1/draft-context") { tokenHeader(TEACHER_TOKEN) }.status,
            )
            assertEquals(emptyList(), requestedPaths)

            val current = settings()
            val saved = patchSettings(current.copy(graders = listOf(CourseGrader(10, listOf("en")))))
            assertEquals(HttpStatusCode.OK, saved.status, saved.bodyAsText())
            requestedPaths.clear()
            val staff = client.get("/internal/frontend/courses/1/staff") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, staff.status, staff.bodyAsText())
            assertTrue("\"username\":\"teacher\"" in staff.bodyAsText())
            assertEquals(emptyList(), requestedPaths)
        }

    @Test
    fun `new course metadata is cached across draft context loads`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            application { mainModule(testServices(aplus = fakeAplus(requestedPaths = requestedPaths))) }
            client.get("/internal/frontend/session") { tokenHeader(TEACHER_TOKEN) }
            requestedPaths.clear()

            repeat(2) {
                val response =
                    client.get("/internal/frontend/course-configurations/2/draft-context") {
                        tokenHeader(TEACHER_TOKEN)
                    }
                assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            }

            assertEquals(1, requestedPaths.count { it.endsWith("/courses/2") })
            assertEquals(1, requestedPaths.count { it.endsWith("/courses/2/usertags") })
            assertEquals(1, requestedPaths.count { it == "/def/" })
        }

    private fun withApp(block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { mainModule(testServices()) }
            block()
        }

    private fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    private suspend fun ApplicationTestBuilder.settings(): VersionedCourseConfiguration =
        Json.decodeFromString(
            client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText(),
        )

    private suspend fun ApplicationTestBuilder.patchSettings(document: VersionedCourseConfiguration): HttpResponse =
        client.patch("/internal/frontend/courses/1/settings") {
            tokenHeader(TEACHER_TOKEN)
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(document))
        }

    @Test
    fun `unlisted courses are restricted to staff`() =
        withApp {
            val unlisted = patchSettings(settings().copy(listed = false))
            assertEquals(HttpStatusCode.OK, unlisted.status)

            val all = client.get("/internal/frontend/courses/all") { frontendServiceHeader() }.bodyAsText()
            assertTrue(""""id":1""" !in all, "public listing hides unlisted courses: $all")

            val mine = client.get("/internal/frontend/courses") { tokenHeader(STUDENT_TOKEN) }.bodyAsText()
            assertTrue(""""id":1""" !in mine, "student listing hides unlisted courses: $mine")
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/by-slug/test-course") {
                        tokenHeader(TEACHER_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/by-slug/test-course") {
                        tokenHeader(STUDENT_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/all/test-course") {
                        frontendServiceHeader()
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/my/documents") { tokenHeader(STUDENT_TOKEN) }.status,
            )
        }

    @Test
    fun `point course discovery does not depend on the first catalog page`() =
        withApp {
            val authenticated =
                client.get("/internal/frontend/courses/by-slug/test-course") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, authenticated.status, authenticated.bodyAsText())
            assertTrue(""""course":{"id":1""" in authenticated.bodyAsText())
            assertTrue(""""aplusUrl":""" in authenticated.bodyAsText())

            val public =
                client.get("/internal/frontend/courses/all/test-course") {
                    frontendServiceHeader()
                }
            assertEquals(HttpStatusCode.OK, public.status, public.bodyAsText())
            assertTrue(""""course":{"id":1""" in public.bodyAsText())
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/internal/frontend/courses/all/test-course").status,
            )
        }

    @Test
    fun `configuration discovery rejects upstream identifiers that JSON cannot represent exactly`() =
        testApplication {
            application {
                mainModule(
                    testServices(
                        aplus =
                            fakeAplus(
                                teacherCourseIds =
                                    listOf(
                                        2,
                                        JAVASCRIPT_MAX_SAFE_INTEGER + 1,
                                    ),
                            ),
                    ),
                )
            }

            val response =
                client.get("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.BadGateway, response.status, response.bodyAsText())
            assertFalse((JAVASCRIPT_MAX_SAFE_INTEGER + 1).toString() in response.bodyAsText())
        }

    @Test
    fun `course configuration discovery is teacher only`() =
        withApp {
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/course-configurations") { tokenHeader(STUDENT_TOKEN) }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/course-configurations") { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
            val teacher = client.get("/internal/frontend/course-configurations") { tokenHeader(TEACHER_TOKEN) }
            assertEquals(HttpStatusCode.OK, teacher.status)
            assertTrue(""""id":2""" in teacher.bodyAsText())
            val publicCourses = client.get("/internal/frontend/courses/all") { frontendServiceHeader() }.bodyAsText()
            assertTrue(
                """"ltiLoginUrl":null""" in publicCourses,
                "read-only course discovery must not persist integration settings: $publicCourses",
            )
        }

    @Test
    fun `configured settings authenticate before resolving the course`() =
        withApp {
            for (courseId in listOf(1, 999)) {
                assertEquals(
                    HttpStatusCode.Unauthorized,
                    client.get("/internal/frontend/courses/$courseId/settings").status,
                )
            }
            assertEquals(
                HttpStatusCode.Forbidden,
                client.get("/internal/frontend/courses/1/settings") { tokenHeader(ASSISTANT_TOKEN) }.status,
            )
        }

    @Test
    fun `configured settings expose revisions through ETags and typed conflicts`() =
        withApp {
            val current = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }
            val document = Json.decodeFromString<VersionedCourseConfiguration>(current.bodyAsText())
            assertEquals("\"${document.revision}\"", current.headers[HttpHeaders.ETag])

            val updated = patchSettings(document.copy(listed = !document.listed))
            val updatedDocument = Json.decodeFromString<VersionedCourseConfiguration>(updated.bodyAsText())
            assertEquals("\"${updatedDocument.revision}\"", updated.headers[HttpHeaders.ETag])

            val conflict =
                client.delete("/internal/frontend/courses/1/settings") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, "\"${document.revision}\"")
                    header(HttpHeaders.XRequestId, "settings-conflict-1")
                }
            assertEquals(HttpStatusCode.Conflict, conflict.status)
            assertTrue("\"code\":\"revision_conflict\"" in conflict.bodyAsText())
            assertTrue("\"requestId\":\"settings-conflict-1\"" in conflict.bodyAsText())

            val queryOnly =
                client.delete("/internal/frontend/courses/1/settings?revision=${updatedDocument.revision}") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.BadRequest, queryOnly.status)
            assertTrue("\"code\":\"revision_required\"" in queryOnly.bodyAsText())

            val weak =
                client.delete("/internal/frontend/courses/1/settings") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, "W/\"${updatedDocument.revision}\"")
                }
            assertEquals(HttpStatusCode.BadRequest, weak.status)
            assertTrue("\"code\":\"revision_required\"" in weak.bodyAsText())
        }

    @Test
    fun `course creation requires syntax highlighting languages`() =
        withApp {
            val response =
                client.post("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"courseId":2}""")
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
        }

    @Test
    fun `copy inherits omitted integration fields and replaces target identity`() =
        withApp {
            val configured =
                patchSettings(
                    settings().copy(
                        courseConfigUrl = "https://example.test/config.json",
                        templates = CourseTemplateSettings(false, listOf("py"), listOf("lib")),
                    ),
                )
            assertEquals(HttpStatusCode.OK, configured.status)

            val copied =
                client.post("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"courseId":2,"copyFromCourseId":1,"highlightLanguages":["python"]}""")
                }
            assertEquals(HttpStatusCode.Created, copied.status, copied.bodyAsText())
            val body = copied.bodyAsText()
            assertTrue(""""id":2""" in body)
            assertTrue(""""slug":"course-2""" in body)
            assertTrue(""""courseConfigUrl":"https://example.test/config.json""" in body)
            assertTrue(""""extensions":["py"]""" in body)
            assertFalse(""""id":1""" in body)
        }

    @Test
    fun `copy does not inherit manual grading exercises`() =
        testApplication {
            application {
                mainModule(testServices(configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100))))
            }
            val copied =
                client.post("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"courseId":2,"copyFromCourseId":1,"highlightLanguages":["python"]}""")
                }
            assertEquals(HttpStatusCode.Created, copied.status, copied.bodyAsText())
            val exercises = Json.parseToJsonElement(copied.bodyAsText()).jsonObject["manualGradingExercises"]
            assertTrue(
                exercises == null || exercises.jsonArray.isEmpty(),
                "an omitted list must not inherit the source's A+ exercise ids: ${copied.bodyAsText()}",
            )
        }

    @Test
    fun `copy uses an explicitly provided manual grading exercise list`() =
        testApplication {
            application {
                mainModule(testServices(configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100))))
            }
            val copied =
                client.post("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """{"courseId":2,"copyFromCourseId":1,"highlightLanguages":["python"],"manualGradingExercises":[300]}""",
                    )
                }
            assertEquals(HttpStatusCode.Created, copied.status, copied.bodyAsText())
            assertTrue(""""manualGradingExercises":[300]""" in copied.bodyAsText(), copied.bodyAsText())
        }

    @Test
    fun `manual grading exercise ownership conflict returns conflict status`() =
        testApplication {
            application {
                mainModule(testServices(configuration = testCourseConfiguration().copy(manualGradingExercises = listOf(100))))
            }
            val response =
                client.post("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """{"courseId":2,"highlightLanguages":["python"],"manualGradingExercises":[100]}""",
                    )
                }

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("manual_grading_exercise_conflict" in response.bodyAsText())
        }

    @Test
    fun `target draft context and exact email resolution require target teacher access`() =
        withApp {
            val context =
                client.get("/internal/frontend/course-configurations/2/draft-context") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, context.status)
            assertTrue(""""slug":"en""" in context.bodyAsText())

            val profile =
                client.post("/internal/frontend/course-configurations/2/grader-profile") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody("""{"email":"teacher@example.invalid"}""")
                }
            assertEquals(HttpStatusCode.OK, profile.status, profile.bodyAsText())
            assertTrue(""""userId":10""" in profile.bodyAsText())

            val student =
                client.get("/internal/frontend/course-configurations/2/draft-context") {
                    tokenHeader(STUDENT_TOKEN)
                }
            assertEquals(HttpStatusCode.Forbidden, student.status)
        }

    @Test
    fun `grader profile batch rejects duplicate and unsafe ids`() =
        withApp {
            listOf(
                """{"userIds":[10,10]}""",
                """{"userIds":[0]}""",
                """{"userIds":[9007199254740992]}""",
            ).forEach { body ->
                val response =
                    client.post("/internal/frontend/course-configurations/2/grader-profiles") {
                        tokenHeader(TEACHER_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, body)
            }
        }

    @Test
    fun `complete settings replacement rejects non-staff grader ids`() =
        withApp {
            val response =
                patchSettings(
                    settings().copy(
                        graders = listOf(CourseGrader(12, emptyList())),
                    ),
                )

            assertEquals(HttpStatusCode.BadRequest, response.status)
        }

    @Test
    fun `complete settings replacement updates integration and template fields`() =
        withApp {
            val setFields =
                patchSettings(
                    settings().copy(
                        courseConfigUrl = "https://example.test/config.json",
                        templates = CourseTemplateSettings(false, listOf("py"), listOf("lib")),
                    ),
                )
            assertEquals(HttpStatusCode.OK, setFields.status)
            val afterSet = setFields.bodyAsText()
            assertTrue(""""courseConfigUrl":"https://example.test/config.json"""" in afterSet)
            assertTrue(""""extensions":["py"]""" in afterSet)

            val clearFields =
                patchSettings(
                    Json.decodeFromString<VersionedCourseConfiguration>(afterSet).copy(
                        courseConfigUrl = null,
                        templates = CourseTemplateSettings(true, emptyList(), emptyList()),
                    ),
                )
            assertEquals(HttpStatusCode.OK, clearFields.status)
            val cleared = clearFields.bodyAsText()
            assertTrue(""""courseConfigUrl":null""" in cleared, cleared)
            assertTrue(""""automaticExtensions":true""" in cleared, cleared)
            assertTrue(""""extensions":[]""" in cleared, cleared)
        }

    @Test
    fun `complete settings replacement rejects unsafe url and template settings`() =
        withApp {
            val current = settings()
            val privateUrl = patchSettings(current.copy(courseConfigUrl = "http://127.0.0.1/secret"))
            assertEquals(HttpStatusCode.BadRequest, privateUrl.status)

            val badTemplates =
                patchSettings(
                    current.copy(templates = CourseTemplateSettings(false, listOf("py.ts"), emptyList())),
                )
            assertEquals(HttpStatusCode.BadRequest, badTemplates.status)
        }

    @Test
    fun `complete settings replacement updates highlighting and retains graders`() =
        withApp {
            replaceGraders(listOf(CourseGrader(11, languages = listOf("en"))))
            val response =
                patchSettings(
                    settings().copy(
                        name = "Renamed",
                        listed = false,
                        highlightLanguages = listOf("kotlin", "python"),
                    ),
                )

            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            assertTrue(""""name":"Renamed"""" in body)
            assertTrue(""""listed":false""" in body)
            assertTrue(""""highlightLanguages":["kotlin","python"]""" in body)
            assertTrue(""""userId":11""" in body, "graders survive a complete replacement: $body")
        }

    @Test
    fun `template catalog refresh is teacher only`() =
        withApp {
            val teacher =
                client.post("/internal/frontend/courses/1/settings/templates/refresh") {
                    tokenHeader(TEACHER_TOKEN)
                }
            assertEquals(HttpStatusCode.Accepted, teacher.status)
            assertTrue(teacher.headers[HttpHeaders.Location]?.contains("/refresh-jobs/") == true)
            assertTrue(""""phase":"queued""" in teacher.bodyAsText())

            val assistant =
                client.post("/internal/frontend/courses/1/settings/templates/refresh") {
                    tokenHeader(ASSISTANT_TOKEN)
                }
            assertEquals(HttpStatusCode.Forbidden, assistant.status)
        }

    @Test
    fun `create with empty visibleTagSlugs keeps them empty`() =
        withApp {
            val settings = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            val revision = Regex(""""revision":(\d+)""").find(settings)!!.groupValues[1]
            val deleted =
                client.delete("/internal/frontend/courses/1/settings") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)

            val created =
                client.post("/internal/frontend/course-configurations") {
                    tokenHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                          "courseId": 1,
                          "copyFromCourseId": null,
                          "slug": "test-course",
                          "name": "Test Course",
                          "languages": ["en"],
                          "highlightLanguages": ["python"],
                          "listed": true,
                          "courseConfigUrl": null,
                          "visibleTagSlugs": [],
                          "graders": []
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
            val visible = Json.parseToJsonElement(created.bodyAsText()).jsonObject["visibleTagSlugs"]!!.jsonArray
            assertTrue(visible.isEmpty(), "empty draft must not expand to all tags: ${created.bodyAsText()}")
            assertTrue(""""automaticExtensions":true""" in created.bodyAsText())
            assertTrue(
                Json
                    .parseToJsonElement(created.bodyAsText())
                    .jsonObject["tags"]!!
                    .jsonArray
                    .isNotEmpty(),
                "A+ tag snapshot is still stored for teachers",
            )
        }

    @Test
    fun `complete settings replacement can clear all assistant-visible tags`() =
        withApp {
            val cleared = patchSettings(settings().copy(visibleTagSlugs = emptyList()))
            assertEquals(HttpStatusCode.OK, cleared.status)
            val visible = Json.parseToJsonElement(cleared.bodyAsText()).jsonObject["visibleTagSlugs"]!!.jsonArray
            assertTrue(visible.isEmpty(), cleared.bodyAsText())
            assertTrue(
                Json
                    .parseToJsonElement(cleared.bodyAsText())
                    .jsonObject["tags"]!!
                    .jsonArray
                    .isNotEmpty(),
                "tag snapshot remains for teachers",
            )
        }
}
