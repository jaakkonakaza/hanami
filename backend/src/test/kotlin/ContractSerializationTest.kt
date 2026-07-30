package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseAssignment
import fi.aalto.cs.hanami.courses.CourseModule
import fi.aalto.cs.hanami.courses.CourseSnapshot
import fi.aalto.cs.hanami.courses.CourseWeek
import fi.aalto.cs.hanami.courses.DataFreshness
import fi.aalto.cs.hanami.courses.ExerciseFileField
import fi.aalto.cs.hanami.courses.StudentBestSnapshot
import fi.aalto.cs.hanami.encoding.internalJson
import fi.aalto.cs.hanami.submissions.SubmissionContentResponse
import fi.aalto.cs.hanami.submissions.SubmissionFileContent
import fi.aalto.cs.hanami.submissions.SubmissionFileDownloadKind
import fi.aalto.cs.hanami.submissions.SubmissionFilePreview
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

class ContractSerializationTest {
    private val json = internalJson

    @Test
    fun `course structure serializes as one nested hierarchy`() {
        val snapshot =
            CourseSnapshot(
                courseId = 1,
                lang = "en",
                courseConfigName = "Programming 1",
                weeks =
                    listOf(
                        CourseWeek(
                            id = 10,
                            name = "|en:Week 1|fi:Kierros 1|",
                            modules =
                                listOf(
                                    CourseModule(
                                        name = "HelloModule",
                                        assignments =
                                            listOf(
                                                CourseAssignment(
                                                    id = 100,
                                                    name = "Hello",
                                                    maxPoints = 10,
                                                    fileFields = listOf(ExerciseFileField("file1", "hello.py")),
                                                ),
                                            ),
                                    ),
                                ),
                        ),
                        CourseWeek(
                            id = 11,
                            name = "Orphan week without assignments",
                            modules = emptyList(),
                        ),
                    ),
                fetchedAtMillis = 123,
                freshness = DataFreshness.FRESH,
                refreshing = false,
            )

        assertJsonEquals(
            contractFixture("course-snapshot.json"),
            json.encodeToString(snapshot),
        )
    }

    @Test
    fun `submission content contains only Hanami-owned fields`() {
        val response =
            SubmissionContentResponse(
                id = 501,
                exerciseId = 100,
                maxPoints = 10,
                status = "ready",
                grade = 8,
                submittedAt = "2026-07-15T10:00:00Z",
                submitterIds = listOf(12, 13),
                htmlUrl = "https://plus.example/submissions/501",
                feedbackHtml = "<p>Good</p>",
                tags = listOf("pair"),
                files =
                    listOf(
                        SubmissionFileContent(
                            filename = "hello.py",
                            preview = SubmissionFilePreview.INLINE,
                            contentBase64 = "cHJpbnQoMSk=",
                            downloadUrl = "https://plus.example/files/1",
                            downloadKind = SubmissionFileDownloadKind.FILE,
                        ),
                    ),
            )

        assertJsonEquals(
            contractFixture("submission-content.json"),
            json.encodeToString(response),
        )
    }

    @Test
    fun `student progress matches the shared frontend contract`() {
        val fixture = contractFixture("student-progress.json")
        val snapshot = json.decodeFromString<StudentBestSnapshot>(fixture)

        assertJsonEquals(fixture, json.encodeToString(snapshot))
    }

    private fun assertJsonEquals(
        expected: String,
        actual: String,
    ) {
        assertEquals(Json.decodeFromString<JsonElement>(expected), Json.decodeFromString<JsonElement>(actual))
    }

    private fun contractFixture(name: String): String = Path("../test-fixtures/contracts/$name").readText()
}
