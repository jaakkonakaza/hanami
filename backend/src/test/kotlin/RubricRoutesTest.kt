package fi.aalto.cs.hanami

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RubricRoutesTest : GradingRouteTestSupport() {
    @Test
    fun `phrase ids must be unique across rubric categories`() =
        withGrading { _ ->
            val response =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfNoneMatch, "*")
                    contentType(ContentType.Application.Json)
                    setBody(
                        rubricJson.replace(
                            """"maxPoints": 4, "phrases": []""",
                            """"maxPoints": 4, "phrases": [{"id": "Phrase000001", "text": {"en": "Duplicate"}}]""",
                        ),
                    )
                }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(
                HttpStatusCode.NotFound,
                client
                    .get("/internal/frontend/courses/1/rubrics/100") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `only teachers can write rubrics`() =
        withGrading { _ ->
            assertEquals(HttpStatusCode.Forbidden, putRubric(ASSISTANT_TOKEN).status)
            assertEquals(HttpStatusCode.NoContent, putRubric(TEACHER_TOKEN).status)
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .delete("/internal/frontend/courses/1/rubrics/100") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `assistants can read rubrics`() =
        withGrading { _ ->
            putRubric()
            val response = client.get("/internal/frontend/courses/1/rubrics/100") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue("Basic requirements" in response.bodyAsText())
        }

    @Test
    fun `rubric exercise catalog preserves course order and exact rubric membership`() =
        withGrading { _ ->
            assertEquals(HttpStatusCode.NoContent, putRubric().status)

            val response =
                client.get("/internal/frontend/courses/1/rubric-exercises?lang=en") {
                    tokenHeader(ASSISTANT_TOKEN)
                }

            assertEquals(HttpStatusCode.OK, response.status)
            val exercises =
                Json
                    .parseToJsonElement(response.bodyAsText())
                    .jsonObject
                    .getValue("exercises")
                    .jsonArray
            assertEquals(
                listOf(100L, 200L),
                exercises.map {
                    it.jsonObject
                        .getValue("exerciseId")
                        .jsonPrimitive.long
                },
            )
            val configured = exercises[0].jsonObject
            assertEquals("Hello", configured.getValue("name").jsonPrimitive.content)
            assertEquals("Week 1", configured.getValue("weekName").jsonPrimitive.content)
            assertEquals(10L, configured.getValue("maxPoints").jsonPrimitive.long)
            assertNotEquals(JsonNull, configured.getValue("rubric"))
            assertEquals(JsonNull, exercises[1].jsonObject.getValue("rubric"))
        }

    @Test
    fun `rubric exercise catalog validates language query and authorization`() =
        withGrading { _ ->
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get("/internal/frontend/courses/1/rubric-exercises") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.BadRequest,
                client
                    .get("/internal/frontend/courses/1/rubric-exercises?lang=en&lang=fi") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.OK,
                client
                    .get("/internal/frontend/courses/1/rubric-exercises?lang=unsupported") {
                        tokenHeader(ASSISTANT_TOKEN)
                    }.status,
            )
            assertEquals(
                HttpStatusCode.Forbidden,
                client
                    .get("/internal/frontend/courses/1/rubric-exercises?lang=en") {
                        tokenHeader(STUDENT_TOKEN)
                    }.status,
            )
        }

    @Test
    fun `invalid rubric is rejected with 400`() =
        withGrading { _ ->
            val response =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.XRequestId, "rubric-error-1")
                    header(HttpHeaders.IfNoneMatch, "*")
                    contentType(ContentType.Application.Json)
                    setBody("""{"title": "x", "type": "points", "aggregation": "sum", "categories": []}""")
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("invalid_rubric" in response.bodyAsText())
            assertTrue("\"requestId\":\"rubric-error-1\"" in response.bodyAsText())
            assertEquals("rubric-error-1", response.headers[HttpHeaders.XRequestId])
        }

    @Test
    fun `rubric output maximum must match the exercise`() =
        withGrading { _ ->
            val response =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfNoneMatch, "*")
                    contentType(ContentType.Application.Json)
                    setBody(
                        rubricJson.replace("\"maxPoints\": 6", "\"maxPoints\": 5"),
                    )
                }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("\"code\":\"invalid_rubric\"" in response.bodyAsText())
        }

    @Test
    fun `rubric cannot be configured for an exercise with a zero maximum`() =
        withGrading(GradingRouteFixture(exercise100MaxPoints = { 0 })) { _ ->
            val response = putRubric()

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue("\"code\":\"invalid_rubric\"" in response.bodyAsText())
        }

    @Test
    fun `rubric writes require an explicit precondition`() =
        withGrading { _ ->
            val response =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.XRequestId, "rubric-precondition-1")
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson)
                }

            assertEquals(428, response.status.value)
            assertTrue("\"code\":\"precondition_required\"" in response.bodyAsText())
            assertTrue("\"requestId\":\"rubric-precondition-1\"" in response.bodyAsText())
        }

    @Test
    fun `deleting an unknown rubric fails its precondition safely`() =
        withGrading { _ ->
            val response =
                client.delete("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.XRequestId, "missing-rubric-1")
                    header(HttpHeaders.IfMatch, "\"1\"")
                }

            assertEquals(HttpStatusCode.PreconditionFailed, response.status)
            assertTrue("\"code\":\"precondition_failed\"" in response.bodyAsText())
            assertTrue("\"requestId\":\"missing-rubric-1\"" in response.bodyAsText())
        }

    @Test
    fun `stale rubric updates and deletes cannot overwrite newer state`() =
        withGrading { _ ->
            val created = putRubric()
            val firstRevision = requireNotNull(created.headers[HttpHeaders.ETag])
            val updated =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRevision)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("Adventure", "Updated adventure"))
                }
            assertEquals(HttpStatusCode.NoContent, updated.status)
            val secondRevision = requireNotNull(updated.headers[HttpHeaders.ETag])
            assertTrue(secondRevision != firstRevision)

            val stalePut =
                client.put("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRevision)
                    contentType(ContentType.Application.Json)
                    setBody(rubricJson.replace("Adventure", "Stale adventure"))
                }
            assertEquals(HttpStatusCode.PreconditionFailed, stalePut.status)
            assertTrue("\"code\":\"precondition_failed\"" in stalePut.bodyAsText())

            val staleDelete =
                client.delete("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, firstRevision)
                }
            assertEquals(HttpStatusCode.PreconditionFailed, staleDelete.status)

            val current = client.get("/internal/frontend/courses/1/rubrics/100") { tokenHeader(ASSISTANT_TOKEN) }
            assertEquals(HttpStatusCode.OK, current.status)
            assertTrue("Updated adventure" in current.bodyAsText())
            assertEquals(secondRevision, current.headers[HttpHeaders.ETag])

            val deleted =
                client.delete("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                    header(HttpHeaders.IfMatch, secondRevision)
                }
            assertEquals(HttpStatusCode.NoContent, deleted.status)
        }
}
