package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*

private val settingsJson =
    kotlinx.serialization.json.Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

suspend fun ApplicationTestBuilder.replaceGraders(
    graders: List<CourseGrader>,
    courseId: Long = 1,
    token: String = TEACHER_TOKEN,
) {
    val current =
        settingsJson.decodeFromString<VersionedCourseConfiguration>(
            client
                .get("/internal/frontend/courses/$courseId/settings") {
                    frontendSessionHeader(token)
                }.bodyAsText(),
        )
    val response =
        client.patch("/internal/frontend/courses/$courseId/settings") {
            frontendSessionHeader(token)
            contentType(ContentType.Application.Json)
            setBody(settingsJson.encodeToString(current.copy(graders = graders)))
        }
    require(response.status == HttpStatusCode.OK) {
        "replaceGraders failed: ${response.status} ${response.bodyAsText()}"
    }
}
