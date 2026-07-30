package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.feedback.DocumentVisibility
import fi.aalto.cs.hanami.feedback.StoredDocumentValidator
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DocumentVisibilityTest {
    @Test
    fun `student projection removes staff-only content and author identities`() {
        val storedDocument =
            """
            {
              "encoding":"hanami-markdown",
              "studentId":"12",
              "title":"Feedback",
              "blocks":[
                {"type":"comment","id":"Comment00001","content":"Visible comment","authorUserId":41},
                {"type":"comment","id":"Comment00002","content":"Private comment","staffOnly":true,"authorUserId":41}
              ],
              "fileAnnotations":{
                "1/m/main.kt@2:3":[
                  {"id":"Annot0000001","region":{"startLine":1},"markdown":"Visible annotation","tone":"note","staffOnly":false,"categoryId":"Category0001","authorUserId":41},
                  {"id":"Annot0000002","region":{"startLine":2},"markdown":"Private annotation","tone":"note","staffOnly":true,"authorUserId":41}
                ]
              }
            }
            """.trimIndent()

        val visible = Json.encodeToString(DocumentVisibility.projectForStudent(storedDocument))

        assertTrue("Visible comment" in visible)
        assertTrue("Visible annotation" in visible)
        assertTrue("Category0001" in visible)
        listOf("Private comment", "Private annotation", "authorUserId", "staffOnly").forEach { secret ->
            assertFalse(secret in visible, "$secret leaked in $visible")
        }
    }

    @Test
    fun `new documents reject unknown annotation fields instead of relying on redaction`() {
        val content =
            """
            {
              "encoding":"hanami-markdown",
              "studentId":"12",
              "title":"Feedback",
              "blocks":[],
              "fileAnnotations":{
                "1/m/main.kt@2:3":[{
                  "id":"Annot0000001",
                  "region":{"startLine":1},
                  "markdown":"Visible annotation",
                  "tone":"note",
                  "staffOnly":false,
                  "unknownInternalState":"secret"
                }]
              }
            }
            """.trimIndent()

        assertFailsWith<InputValidationException> {
            StoredDocumentValidator.validate(content, studentId = 12)
        }
    }
}
