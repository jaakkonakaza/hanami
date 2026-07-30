package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.grading.AnnotationRegion
import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.FileAnnotation
import fi.aalto.cs.hanami.grading.SourceExcerpt
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AssessmentAnnotationValidationTest {
    @Test
    fun `native annotations require a generated id and coherent region`() {
        val valid = annotation()
        assertEquals("Annot0000001", valid.validate())

        val invalid =
            listOf(
                valid.copy(id = "short"),
                valid.copy(tone = "unknown"),
                valid.copy(categoryId = "short"),
                valid.copy(phraseId = "short"),
                valid.copy(region = valid.region.copy(startLine = 0)),
                valid.copy(region = valid.region.copy(endLine = valid.region.startLine - 1)),
                valid.copy(region = valid.region.copy(endColumn = valid.region.startColumn)),
            )

        invalid.forEach { annotation ->
            assertFailsWith<InputValidationException> {
                annotation.validate()
            }
        }
    }

    @Test
    fun `assessment annotation ids are unique across files`() {
        val duplicate = annotation()
        val assessment =
            Assessment(
                fileAnnotations =
                    mapOf(
                        FILE_KEY to listOf(duplicate),
                        OTHER_FILE_KEY to listOf(annotation()),
                    ),
            )

        assertFailsWith<InputValidationException> {
            assessment.validate()
        }
    }

    @Test
    fun `annotation authors use positive JavaScript-safe ids`() {
        listOf(0L, 9_007_199_254_740_992L).forEach { author ->
            assertFailsWith<InputValidationException> {
                annotation().copy(authorUserId = author).validate()
            }
            assertFailsWith<IllegalArgumentException> {
                annotation().withAuthor(author)
            }
        }
    }

    @Test
    fun `assessment annotations are bound to canonical versioned file keys`() {
        listOf(
            "main.kt",
            "/1/src/Main.kt@2:3",
            "0/src/Main.kt@2:3",
            "1/../Main.kt@2:3",
            "1/src/Main.kt@2:9007199254740992",
        ).forEach { invalidKey ->
            assertFailsWith<InputValidationException> {
                Assessment(fileAnnotations = mapOf(invalidKey to listOf(annotation()))).validate()
            }
        }
    }

    @Test
    fun `source excerpts reference annotations and contain the complete selected line range`() {
        val assessment =
            Assessment(
                fileAnnotations =
                    mapOf(
                        FILE_KEY to
                            listOf(
                                annotation().copy(
                                    region = AnnotationRegion(startLine = 2, endLine = 4),
                                ),
                            ),
                    ),
                sourceExcerpts =
                    mapOf(
                        "Annot0000001" to
                            SourceExcerpt(
                                firstLine = 1,
                                text = "one\ntwo\nthree\nfour\nfive",
                                sourceLanguage = "kotlin",
                                truncatedAfter = true,
                            ),
                    ),
            )

        assessment.validate()
        listOf(
            assessment.copy(sourceExcerpts = mapOf("Other0000001" to SourceExcerpt(1, "x"))),
            assessment.copy(sourceExcerpts = mapOf("Annot0000001" to SourceExcerpt(3, "three\nfour"))),
            assessment.copy(sourceExcerpts = mapOf("Annot0000001" to SourceExcerpt(1, "one\ntwo\nthree"))),
            assessment.copy(sourceExcerpts = mapOf("Annot0000001" to SourceExcerpt(1, "x", sourceLanguage = "bad language"))),
        ).forEach { invalid ->
            assertFailsWith<InputValidationException> {
                invalid.validate()
            }
        }
    }

    @Test
    fun `source excerpts contain selected columns on their boundary lines`() {
        val excerpt =
            SourceExcerpt(
                firstLine = 2,
                text = "two\nthree\nfour",
            )

        listOf(
            AnnotationRegion(startLine = 2, startColumn = 5, endLine = 4, endColumn = 2),
            AnnotationRegion(startLine = 2, startColumn = 2, endLine = 4, endColumn = 6),
        ).forEach { region ->
            val assessment =
                Assessment(
                    fileAnnotations =
                        mapOf(
                            FILE_KEY to listOf(annotation().copy(region = region)),
                        ),
                    sourceExcerpts = mapOf("Annot0000001" to excerpt),
                )

            assertFailsWith<InputValidationException> {
                assessment.validate()
            }
        }
    }

    @Test
    fun `source excerpt keeps a large selected region within defensive storage limits`() {
        val selected = (1..20).joinToString("\n") { "line $it " + "x".repeat(20) }
        val assessment =
            Assessment(
                fileAnnotations =
                    mapOf(
                        FILE_KEY to
                            listOf(
                                annotation().copy(region = AnnotationRegion(startLine = 1, endLine = 20)),
                            ),
                    ),
                sourceExcerpts = mapOf("Annot0000001" to SourceExcerpt(1, selected)),
            )

        assessment.validate()
    }

    private fun annotation(): FileAnnotation =
        FileAnnotation(
            id = "Annot0000001",
            region =
                AnnotationRegion(
                    startLine = 2,
                    startColumn = 3,
                    endLine = 2,
                    endColumn = 5,
                ),
            markdown = "Look here",
            tone = "note",
            staffOnly = false,
        )

    private companion object {
        const val FILE_KEY = "1/src/Main.kt@2:3"
        const val OTHER_FILE_KEY = "1/src/Other.kt@2:3"
    }
}
