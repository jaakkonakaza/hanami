package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.courses.parseSemicolonCsv
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CourseSettingsCsvRoutesTest {
    private fun withApp(block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { mainModule(testServices()) }
            block()
        }

    private fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    private suspend fun ApplicationTestBuilder.patchSettings(document: VersionedCourseConfiguration): HttpResponse =
        client.patch("/internal/frontend/courses/1/settings") {
            tokenHeader(TEACHER_TOKEN)
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(document))
        }

    @Test
    fun `semicolon CSV parser handles quoted records and rejects malformed quoting`() {
        assertEquals(
            listOf(
                listOf("email", "languages", "feedbackTags"),
                listOf("quoted;user@example.invalid", "en,fi", "group-a\nandy"),
            ),
            parseSemicolonCsv(
                "email;languages;feedbackTags\r\n\"quoted;user@example.invalid\";en,fi;\"group-a\nandy\"\r\n",
            ),
        )
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            parseSemicolonCsv("email;languages;feedbackTags\na\"b;en;andy\n")
        }
    }

    @Test
    fun `CSV import rejects a missing or wrong header`() =
        withApp {
            val settings = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            val revision = Regex(""""revision":(\d+)""").find(settings)!!.groupValues[1]

            for (body in listOf("", "email;languages\nassistant@example.invalid;en\n")) {
                val response =
                    client.post("/internal/frontend/courses/1/settings/import") {
                        tokenHeader(TEACHER_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$revision\"")
                        contentType(ContentType.parse("text/csv"))
                        setBody(body)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status)
                assertTrue(
                    "email;languages;feedbackTags;gradingTags" in response.bodyAsText(),
                    "the error names the expected header: ${response.bodyAsText()}",
                )
            }
        }

    @Test
    fun `CSV import and export round-trip`() =
        withApp {
            val settings = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            val revision = Regex(""""revision":(\d+)""").find(settings)!!.groupValues[1]
            val csv =
                "email;languages;feedbackTags;gradingTags\n" +
                    "assistant@example.invalid;en,fi;en;andy\n" +
                    "assistant2@example.invalid;sv;;\n"

            val imported =
                client.post("/internal/frontend/courses/1/settings/import") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.parse("text/csv"))
                    setBody(csv)
                }
            assertEquals(HttpStatusCode.OK, imported.status, imported.bodyAsText())

            val exported =
                client.get("/internal/frontend/courses/1/settings") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.Accept, "text/csv")
                }
            assertEquals(HttpStatusCode.OK, exported.status)
            assertEquals(csv, exported.bodyAsText())
        }

    @Test
    fun `failed CSV import is atomic and stale writes conflict`() =
        withApp {
            val original = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            val revision =
                Json
                    .parseToJsonElement(original)
                    .jsonObject
                    .getValue("revision")
                    .jsonPrimitive.content

            val invalidCsv =
                client.post("/internal/frontend/courses/1/settings/import") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, "\"$revision\"")
                    contentType(ContentType.parse("text/csv"))
                    setBody(
                        "email;languages;feedbackTags;gradingTags\n" +
                            "assistant@example.invalid;en;;\n" +
                            "assistant2@example.invalid;xx;;\n",
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, invalidCsv.status)
            val afterFailure =
                client
                    .get("/internal/frontend/courses/1/settings") {
                        tokenHeader(TEACHER_TOKEN)
                    }.bodyAsText()
            assertEquals(
                revision,
                Json
                    .parseToJsonElement(afterFailure)
                    .jsonObject
                    .getValue("revision")
                    .jsonPrimitive.content,
            )
            assertTrue(""""graders":[]""" in afterFailure, "no partial grader import survives: $afterFailure")

            val current = Json.decodeFromString<VersionedCourseConfiguration>(original)
            val first = patchSettings(current.copy(name = "First"))
            assertEquals(HttpStatusCode.OK, first.status)
            val stale = patchSettings(current.copy(name = "Stale"))
            assertEquals(HttpStatusCode.Conflict, stale.status)
        }

    @Test
    fun `CSV import rejects oversized and invalid rows before identity lookups`() =
        testApplication {
            val requestedPaths = AplusRequestLog()
            application { mainModule(testServices(fakeAplus(requestedPaths = requestedPaths))) }
            val settings = client.get("/internal/frontend/courses/1/settings") { tokenHeader(TEACHER_TOKEN) }.bodyAsText()
            val revision = Regex(""""revision":(\d+)""").find(settings)!!.groupValues[1]
            requestedPaths.clear()

            val oversized =
                buildString {
                    appendLine("email;languages;feedbackTags;gradingTags")
                    repeat(CourseConfigurationValidator.MAX_GRADERS + 1) { index ->
                        appendLine("assistant$index@example.invalid;en;;")
                    }
                }
            val invalid =
                "email;languages;feedbackTags;gradingTags\n" +
                    "${"x".repeat(CourseConfigurationValidator.MAX_GRADER_EMAIL_CHARS + 1)};en;;\n"

            for (body in listOf(oversized, invalid)) {
                val response =
                    client.post("/internal/frontend/courses/1/settings/import") {
                        tokenHeader(TEACHER_TOKEN)
                        header(HttpHeaders.IfMatch, "\"$revision\"")
                        contentType(ContentType.parse("text/csv"))
                        setBody(body)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, response.bodyAsText())
                assertTrue(
                    requestedPaths.none { it.endsWith("/users") || it.matches(Regex(".*/users/\\d+/?$")) },
                    "invalid CSV must not trigger A+ identity lookups: $requestedPaths",
                )
                requestedPaths.clear()
            }
        }
}
