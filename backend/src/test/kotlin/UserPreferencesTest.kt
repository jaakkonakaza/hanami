package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.preferences.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserPreferencesTest : DatabaseTestSupport() {
    @Test
    fun `store persists global choices and merges filter scopes`() {
        val db = testDatabase("preferences-${java.util.UUID.randomUUID()}")
        val store = UserPreferencesStore(db) { 1234L }

        store.patch(
            10,
            UserPreferencesPatch(
                locale = "fi",
                themeMode = "dark",
                filters =
                    Json
                        .parseToJsonElement(
                            """{"filter:feedbacks":{"tag":"en"}}""",
                        ).jsonObject,
            ),
        )
        store.patch(
            10,
            UserPreferencesPatch(
                codeThemeMode = "light",
                filters =
                    Json
                        .parseToJsonElement(
                            """{"filter:grading":{"status":"READY"}}""",
                        ).jsonObject,
            ),
        )

        val persisted = UserPreferencesStore(db).get(10)
        assertEquals("fi", persisted.locale)
        assertEquals("dark", persisted.themeMode)
        assertEquals("light", persisted.codeThemeMode)
        assertEquals(1234L, persisted.updatedAtMillis)
        assertEquals(
            "en",
            persisted.filters
                .getValue("filter:feedbacks")
                .jsonObject["tag"]
                ?.jsonPrimitive
                ?.content,
        )
        assertEquals(
            "READY",
            persisted.filters
                .getValue("filter:grading")
                .jsonObject["status"]
                ?.jsonPrimitive
                ?.content,
        )
        assertNull(store.get(11).locale)
    }

    @Test
    fun `authenticated preference API is isolated by user`() =
        testApplication {
            application { mainModule(testServices()) }

            val updated =
                client.patch("/internal/frontend/preferences") {
                    frontendSessionHeader(TEACHER_TOKEN)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                        {
                            "locale":"fi",
                            "themeMode":"dark",
                            "lightCodeTheme":"github-light",
                            "filters":{"filter:feedbacks":{"tag":"en"}}
                        }
                        """.trimIndent(),
                    )
                }
            assertEquals(HttpStatusCode.OK, updated.status)
            assertTrue("\"locale\":\"fi\"" in updated.bodyAsText())

            val teacher =
                client.get("/internal/frontend/preferences") {
                    frontendSessionHeader(TEACHER_TOKEN)
                }
            assertTrue("\"themeMode\":\"dark\"" in teacher.bodyAsText())

            val student =
                client.get("/internal/frontend/preferences") {
                    frontendSessionHeader(STUDENT_TOKEN)
                }
            assertEquals(HttpStatusCode.OK, student.status)
            assertTrue("\"locale\":null" in student.bodyAsText())
            assertTrue("filter:feedbacks" !in student.bodyAsText())

            assertEquals(HttpStatusCode.Unauthorized, client.get("/internal/frontend/preferences").status)
        }

    @Test
    fun `preference API rejects unsupported values and malformed filter scopes`() =
        testApplication {
            application { mainModule(testServices()) }

            for (body in listOf(
                """{"locale":"sv"}""",
                """{"themeMode":"sepia"}""",
                """{"filters":{"invalid scope":{"tag":"en"}}}""",
                """{"filters":{"filter:feedbacks":"en"}}""",
            )) {
                val response =
                    client.patch("/internal/frontend/preferences") {
                        frontendSessionHeader(TEACHER_TOKEN)
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }
                assertEquals(HttpStatusCode.BadRequest, response.status, body)
            }
        }
}
