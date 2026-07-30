package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.testCourseConfiguration
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith

class AplusLinkPolicyTest {
    @Test
    fun `course details reject cross-origin links`() {
        runBlocking {
            val gateway =
                gateway(
                    """
                    {
                      "id": 1,
                      "html_url": "https://attacker.test/course/1",
                      "ending_time": "2027-01-01T00:00:00Z",
                      "image": null
                    }
                    """.trimIndent(),
                )

            assertFailsWith<AplusException> { gateway.course(1, "token") }
        }
    }

    @Test
    fun `identity course references reject cross-origin links`() {
        runBlocking {
            val gateway =
                gateway(
                    """
                    {
                      "id": 10,
                      "username": "teacher",
                      "full_name": "Teacher",
                      "student_id": null,
                      "teacher_courses": [{"id":1,"html_url":"https://attacker.test/course/1"}]
                    }
                    """.trimIndent(),
                )

            assertFailsWith<AplusException> { gateway.currentIdentity("token") }
        }
    }

    @Test
    fun `student participant links reject cross-origin links`() {
        runBlocking {
            val gateway =
                gateway(
                    """
                    {
                      "count": 1,
                      "next": null,
                      "previous": null,
                      "results": [{
                        "id": 12,
                        "url": "https://aplus.test/api/v2/users/12",
                        "username": "student",
                        "full_name": "Student",
                        "student_id": "12345",
                        "email": "student@example.test",
                        "is_external": false,
                        "tag_slugs": [],
                        "points": "0",
                        "summary_html": "https://attacker.test/course/1/participants/12"
                      }]
                    }
                    """.trimIndent(),
                )

            assertFailsWith<AplusException> {
                gateway.students(CourseEntry(testCourseConfiguration(), 1), "token")
            }
        }
    }

    private fun gateway(body: String): AplusGateway =
        AplusGateway(
            AplusClient(
                "https://aplus.test/api/v2/",
                MockEngine {
                    respond(
                        content = body,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                },
            ),
        )
}
