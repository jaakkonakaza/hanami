package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.testCourseConfiguration
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals

class AplusStructureCacheTest {
    @Test
    fun `teacher structure cannot populate a student's cache`() =
        runBlocking {
            val fixture = structureFixture()
            fixture.gateway.use { gateway ->
                assertEquals(setOf(100L, 200L), exerciseIds(gateway, "teacher-token"))
                assertEquals(setOf(100L), exerciseIds(gateway, "student-token"))
            }
            assertEquals(mapOf("teacher-token" to 1, "student-token" to 1), fixture.structureRequests)
        }

    @Test
    fun `student structure cannot populate a teacher's cache`() =
        runBlocking {
            val fixture = structureFixture()
            fixture.gateway.use { gateway ->
                assertEquals(setOf(100L), exerciseIds(gateway, "student-token"))
                assertEquals(setOf(100L, 200L), exerciseIds(gateway, "teacher-token"))
            }
            assertEquals(mapOf("student-token" to 1, "teacher-token" to 1), fixture.structureRequests)
        }

    @Test
    fun `structure larger than the cache byte budget is not retained`() =
        runBlocking {
            val fixture = structureFixture(structureMaxBytes = 1)
            fixture.gateway.use { gateway ->
                assertEquals(setOf(100L), exerciseIds(gateway, "student-token"))
                assertEquals(setOf(100L), exerciseIds(gateway, "student-token"))
            }
            assertEquals(mapOf("student-token" to 2), fixture.structureRequests)
        }

    private suspend fun exerciseIds(
        gateway: AplusGateway,
        token: String,
    ): Set<Long> =
        gateway
            .courseStructure(CourseEntry(testCourseConfiguration(), 1), "en", token)
            .sourceWeeks
            .flatMap { it.exercises }
            .mapTo(mutableSetOf()) { it.id }

    private fun structureFixture(structureMaxBytes: Long = 64L * 1024 * 1024): StructureFixture {
        val requests = ConcurrentHashMap<String, Int>()
        val engine =
            MockEngine { request ->
                val token = request.headers[HttpHeaders.Authorization].orEmpty().removePrefix("Token ")
                when {
                    request.url.encodedPath.endsWith("/courses/1/exercises") -> {
                        requests.merge(token, 1, Int::plus)
                        val exercises =
                            if (token == "teacher-token") {
                                listOf(exercise(100), exercise(200))
                            } else {
                                listOf(exercise(100))
                            }
                        json(
                            """
                            {
                              "count": 1,
                              "next": null,
                              "previous": null,
                              "results": [{
                                "id": 10,
                                "url": "u",
                                "html_url": "h",
                                "display_name": "Week 1",
                                "is_open": true,
                                "closing_time": "2027-01-01T00:00:00Z",
                                "exercises": [${exercises.joinToString(",")}]
                              }]
                            }
                            """.trimIndent(),
                        )
                    }

                    request.url.encodedPath.endsWith("/exercises/100") -> {
                        json("""{"id":100,"display_name":"Visible","max_points":10,"exercise_info":null}""")
                    }

                    request.url.encodedPath.endsWith("/exercises/200") -> {
                        json("""{"id":200,"display_name":"Staff only","max_points":10,"exercise_info":null}""")
                    }

                    else -> {
                        json("""{"detail":"Not found"}""", HttpStatusCode.NotFound)
                    }
                }
            }
        return StructureFixture(
            AplusGateway(
                AplusClient("https://aplus.test/api/v2/", engine),
                settings = AplusGatewaySettings(structureMaxBytes = structureMaxBytes),
            ),
            requests,
        )
    }

    private fun exercise(id: Long): String =
        """
        {
          "id": $id,
          "url": "u",
          "html_url": "h",
          "display_name": "Exercise $id",
          "max_points": 10,
          "max_submissions": 10,
          "hierarchical_name": "1.$id Exercise",
          "difficulty": "",
          "has_submittable_files": true
        }
        """.trimIndent()

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private data class StructureFixture(
        val gateway: AplusGateway,
        val structureRequests: Map<String, Int>,
    )
}
