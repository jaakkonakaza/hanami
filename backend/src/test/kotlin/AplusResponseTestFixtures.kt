package fi.aalto.cs.hanami

import io.ktor.client.engine.mock.*
import io.ktor.http.*

fun MockRequestHandleScope.jsonResponse(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
) = respond(
    content = body,
    status = status,
    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
)

fun usersMeBody(
    userId: Long,
    username: String,
    teacher: List<Long> = emptyList(),
    assistant: List<Long> = emptyList(),
    enrolled: List<Long> = emptyList(),
): String {
    fun refs(ids: List<Long>) =
        ids.joinToString(",", "[", "]") {
            """{"id":$it,"code":"c$it","name":"Course $it","html_url":"http://aplus.test/def/"}"""
        }
    return """
        {
          "id": $userId,
          "username": "$username",
          "is_external": false,
          "full_name": "Full $username",
          "email": "$username@example.invalid",
          "student_id": null,
          "enrolled_courses": ${refs(enrolled)},
          "staff_courses": ${refs(teacher + assistant)},
          "teacher_courses": ${refs(teacher)},
          "assistant_courses": ${refs(assistant)}
        }
        """.trimIndent()
}
