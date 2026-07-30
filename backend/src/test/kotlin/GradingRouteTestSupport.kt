package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfiguration
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import java.io.IOException

open class GradingRouteTestSupport {
    protected val rubricJson =
        """
        {
          "title": "Adventure",
          "type": "points",
          "aggregation": "sum",
          "categories": [
            {"id": "Category0001", "title": {"en": "Basic requirements"}, "maxPoints": 6,
             "phrases": [{"id": "Phrase000001", "points": -2, "text": {"en": "Missing quit command"}}]},
            {"id": "Category0002", "title": {"en": "Code quality"}, "maxPoints": 4, "phrases": []}
          ]
        }
        """.trimIndent()

    protected val assessmentJson =
        """
        {
          "assessment": {
            "submissionId": 501,
            "feedbackLanguage": "en",
            "selections": {
              "Category0001": {"items": [{"id": "Item00000001", "phraseId": "Phrase000001", "content": "Missing quit command"}], "pointsOverride": null, "comment": ""},
              "Category0002": {"reviewed": true}
            },
            "generalFeedback": "Nice work"
          },
          "status": "READY"
        }
        """.trimIndent()

    protected data class GradingRouteFixture(
        val postedGrades: MutableList<String> = mutableListOf(),
        val requestedPaths: AplusRequestLog? = null,
        val gradeResponseStatus: HttpStatusCode = HttpStatusCode.Created,
        val gradeFailure: IOException? = null,
        val exercise100MaxPoints: () -> Int = { 10 },
        val submission501Submitters: () -> List<Long> = { listOf(12) },
        val configuration: CourseConfiguration = testCourseConfiguration(),
        val gradingQueueStudentCount: Int? = null,
    )

    protected fun withGrading(
        fixture: GradingRouteFixture = GradingRouteFixture(),
        block: suspend ApplicationTestBuilder.(MutableList<String>) -> Unit,
    ) = testApplication {
        val aplus =
            fakeAplus(
                fixture.postedGrades,
                fixture.requestedPaths,
                fixture.gradeResponseStatus,
                fixture.gradeFailure,
                fixture.exercise100MaxPoints,
                fixture.submission501Submitters,
                gradingQueueStudentCount = fixture.gradingQueueStudentCount,
            )
        application {
            mainModule(
                testServices(aplus = aplus, configuration = fixture.configuration),
            )
        }
        block(fixture.postedGrades)
    }

    protected fun HttpRequestBuilder.tokenHeader(token: String) {
        frontendSessionHeader(token)
    }

    protected suspend fun ApplicationTestBuilder.putRubric(token: String = TEACHER_TOKEN) =
        client.put("/internal/frontend/courses/1/rubrics/100") {
            tokenHeader(token)
            header(HttpHeaders.IfNoneMatch, "*")
            contentType(ContentType.Application.Json)
            setBody(rubricJson)
        }

    protected suspend fun ApplicationTestBuilder.putAssessment(
        token: String = ASSISTANT_TOKEN,
        expectedRevision: String? = null,
    ): HttpResponse {
        val versioned = withCurrentRubricRevision(assessmentJson)
        return client.put("/internal/frontend/courses/1/grading/100/assessments/12") {
            tokenHeader(token)
            contentType(ContentType.Application.Json)
            setBody(
                expectedRevision?.let { revision ->
                    versioned.replace(
                        "\"status\": \"READY\"",
                        "\"status\": \"READY\", \"expectedRevision\": \"$revision\"",
                    )
                } ?: versioned,
            )
        }
    }

    protected suspend fun ApplicationTestBuilder.currentRubricRevision(): String =
        requireNotNull(
            client
                .get("/internal/frontend/courses/1/rubrics/100") {
                    tokenHeader(TEACHER_TOKEN)
                }.headers[HttpHeaders.ETag],
        ).trim('"')

    protected suspend fun ApplicationTestBuilder.withCurrentRubricRevision(body: String): String {
        check("\"rubricRevision\"" !in body) { "The assessment body is already versioned" }
        return body.replaceFirst(
            "\"assessment\": {",
            "\"assessment\": {\"rubricRevision\": ${currentRubricRevision()},",
        )
    }

    protected suspend fun ApplicationTestBuilder.assessmentRevision(studentId: Long = 12): String =
        client
            .get("/internal/frontend/courses/1/grading/100/assessments/$studentId") {
                tokenHeader(TEACHER_TOKEN)
            }.bodyAsText()
            .substringAfter("\"revision\":\"")
            .substringBefore('"')

    protected fun feedbackBody(
        revision: String,
        feedback: String = "<div>Rendered feedback</div>",
    ) = """{"feedbackHtml":"$feedback","assessmentRevision":"$revision"}"""

    protected fun singleLineAnnotation(
        id: String,
        line: Int,
        text: String,
    ) = """{"id":"$id","region":{"startLine":$line,"startColumn":1,"endLine":$line,"endColumn":4},"markdown":"$text","tone":"note","staffOnly":false}"""
}
