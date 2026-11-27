package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.ExerciseBriefDto
import fi.aalto.cs.aplus.client.dto.ExerciseDto
import fi.aalto.cs.aplus.client.dto.ExerciseInfoDto
import fi.aalto.cs.aplus.client.dto.ExerciseModuleDto
import fi.aalto.cs.aplus.client.dto.FormSpecFieldDto
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.courses.CourseSnapshot
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.courses.DataFreshness
import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher
import fi.aalto.cs.hanami.testCourseConfiguration
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CourseStructureBoundaryTest {
    @Test
    fun `module and exercise limits accept the boundary and reject one more`() {
        val modules =
            List(CourseStructureLimits.MAX_WEEKS) { moduleIndex ->
                courseModule(
                    id = moduleIndex + 1L,
                    exercises =
                        List(CourseStructureLimits.MAX_EXERCISES / CourseStructureLimits.MAX_WEEKS) { exerciseIndex ->
                            exercise(moduleIndex * 4L + exerciseIndex + 1)
                        },
                )
            }

        val projected = validatedCourseModules(modules)

        assertEquals(CourseStructureLimits.MAX_WEEKS, projected.size)
        assertEquals(CourseStructureLimits.MAX_EXERCISES, projected.sumOf { it.exercises.size })
        assertValidationError(CourseStructureValidationError.TOO_MANY_WEEKS) {
            validatedCourseModules(modules + courseModule(CourseStructureLimits.MAX_WEEKS + 1L))
        }
        assertValidationError(CourseStructureValidationError.TOO_MANY_EXERCISES) {
            validatedCourseModules(
                listOf(
                    courseModule(
                        id = 1,
                        exercises = List(CourseStructureLimits.MAX_EXERCISES + 1) { exercise(it + 1L) },
                    ),
                ),
            )
        }
        assertEquals(
            0,
            validatedCourseModules(
                listOf(
                    courseModule(
                        id = 1,
                        exercises =
                            List(CourseStructureLimits.MAX_EXERCISES) {
                                exercise(it + 1L, hasSubmittableFiles = false)
                            },
                    ),
                ),
            ).single().exercises.size,
        )
        assertValidationError(CourseStructureValidationError.TOO_MANY_EXERCISES) {
            validatedCourseModules(
                listOf(
                    courseModule(
                        id = 1,
                        exercises =
                            List(CourseStructureLimits.MAX_EXERCISES + 1) {
                                exercise(it + 1L, hasSubmittableFiles = false)
                            },
                    ),
                ),
            )
        }
    }

    @Test
    fun `module projection rejects invalid strings points and globally duplicate exercises`() {
        assertValidationError(CourseStructureValidationError.INVALID_WEEK) {
            validatedCourseModules(listOf(courseModule(1, name = "\u0000")))
        }
        assertValidationError(CourseStructureValidationError.INVALID_EXERCISE) {
            validatedCourseModules(
                listOf(
                    courseModule(
                        1,
                        exercises = listOf(exercise(1, maxPoints = Int.MAX_VALUE)),
                    ),
                ),
            )
        }
        assertValidationError(CourseStructureValidationError.DUPLICATE_EXERCISE_ID) {
            validatedCourseModules(
                listOf(
                    courseModule(1, exercises = listOf(exercise(10))),
                    courseModule(2, exercises = listOf(exercise(10))),
                ),
            )
        }
    }

    @Test
    fun `invalid course structure is rejected before exercise form fanout`() =
        runBlocking {
            val structureRequests = AtomicInteger()
            val formRequests = AtomicInteger()
            val engine =
                MockEngine { request ->
                    if (request.url.encodedPath.endsWith("/courses/1/exercises")) {
                        structureRequests.incrementAndGet()
                        respondJson(
                            """
                            {
                              "count": ${CourseStructureLimits.MAX_WEEKS + 1},
                              "next": null,
                              "previous": null,
                              "results": [${List(CourseStructureLimits.MAX_WEEKS + 1) { """{"id": ${it + 1}, "display_name": "Week ${it + 1}", "exercises": []}""" }.joinToString(",")}]
                            }
                            """.trimIndent(),
                        )
                    } else {
                        formRequests.incrementAndGet()
                        error("exercise form request must not start")
                    }
                }
            val client = AplusClient("https://aplus.test/api/v2/", engine)

            client.use {
                assertFailsWith<AplusException> {
                    buildCourseStructureBase(
                        client,
                        "token",
                        CourseEntry(testCourseConfiguration(), 1),
                        OutboundResourceFetcher { _, _, _ -> error("course config fetch is not expected") },
                    )
                }
            }
            assertEquals(1, structureRequests.get())
            assertEquals(0, formRequests.get())
        }

    @Test
    fun `exercise form projection bounds fields and keeps only configured translations`() {
        val fields =
            List(CourseStructureLimits.MAX_FORM_FIELDS_PER_EXERCISE) { index ->
                formField("file$index", "src/file$index.kt")
            }
        val body =
            exerciseBody(
                fields,
                fields.associate {
                    it.title to mapOf("fi" to "src/fi-${it.key}.kt", "sv" to "src/sv-${it.key}.kt")
                },
            )

        val projected = projectExerciseForm(body, setOf("en", "fi"))

        assertEquals(CourseStructureLimits.MAX_FORM_FIELDS_PER_EXERCISE, projected.fileFields.size)
        assertEquals(
            setOf("fi"),
            projected.fileFields
                .first()
                .localizedFilenames.keys,
        )
        assertValidationError(CourseStructureValidationError.TOO_MANY_FORM_FIELDS) {
            projectExerciseForm(
                exerciseBody(fields + formField("overflow", "overflow.kt")),
                setOf("en"),
            )
        }
    }

    @Test
    fun `a localized form title resolves through the title-first form_i18n keying`() {
        val translated =
            projectExerciseForm(
                exerciseBody(
                    listOf(formField("file1", "hello.py")),
                    mapOf("hello.py" to mapOf("fi" to "moikka.py")),
                ),
                setOf("en", "fi"),
            ).fileFields
                .single()

        assertEquals("hello.py", translated.defaultFilename)
        assertEquals(mapOf("fi" to "moikka.py"), translated.localizedFilenames)
        assertEquals("moikka.py", translated.localized("fi").filename)
        assertEquals("hello.py", translated.localized("en").filename)

        // form_i18n maps untranslated titles to language maps.
        val languageKeyed =
            projectExerciseForm(
                exerciseBody(
                    listOf(formField("file1", "hello.py")),
                    mapOf("fi" to mapOf("file1" to "moikka.py", "hello.py" to "moikka.py")),
                ),
                setOf("fi"),
            ).fileFields
                .single()

        assertEquals(emptyMap(), languageKeyed.localizedFilenames)
    }

    @Test
    fun `the i18n_ key prefix is stripped only where mooc-grader mints it`() {
        val prefixed =
            projectExerciseForm(
                exerciseBody(listOf(formField("file1", "i18n_Solution.scala"))),
                setOf("en"),
            ).fileFields
                .single()

        assertEquals("Solution.scala", prefixed.defaultFilename)

        // Only a leading i18n_ is removed. Filenames can contain i18n_ within a path.
        val embedded =
            projectExerciseForm(
                exerciseBody(listOf(formField("file1", "src/i18n_strings.scala"))),
                setOf("en"),
            ).fileFields
                .single()

        assertEquals("src/i18n_strings.scala", embedded.defaultFilename)

        // A translation is the exact filename A+ expects in that language, prefix and all.
        val translated =
            projectExerciseForm(
                exerciseBody(
                    listOf(formField("file1", "i18n_Solution.scala")),
                    mapOf("i18n_Solution.scala" to mapOf("fi" to "src/i18n_strings.scala")),
                ),
                setOf("fi"),
            ).fileFields
                .single()

        assertEquals("src/i18n_strings.scala", translated.localized("fi").filename)
    }

    @Test
    fun `a form field type is matched the way A+ matches it`() {
        assertEquals(
            listOf("file1"),
            projectExerciseForm(
                exerciseBody(listOf(formField("file1", "main.kt"))),
                setOf("en"),
            ).fileFields.map { it.key },
        )

        // A+ stores form_spec verbatim and accepts only the exact lowercase type "file".
        assertEquals(
            emptyList(),
            projectExerciseForm(
                exerciseBody(listOf(formField("file1", "main.kt").copy(type = "File"))),
                setOf("en"),
            ).fileFields,
        )
    }

    @Test
    fun `exercise form projection rejects ambiguous and unsafe fields`() {
        assertValidationError(CourseStructureValidationError.DUPLICATE_FILE_FIELD_KEY) {
            projectExerciseForm(
                exerciseBody(listOf(formField("file", "a.kt"), formField("file", "b.kt"))),
                setOf("en"),
            )
        }
        assertValidationError(CourseStructureValidationError.DUPLICATE_FILENAME) {
            projectExerciseForm(
                exerciseBody(listOf(formField("first", "main.kt"), formField("second", "main.kt"))),
                setOf("en"),
            )
        }
        assertValidationError(CourseStructureValidationError.DUPLICATE_FILENAME) {
            projectExerciseForm(
                exerciseBody(
                    listOf(formField("first", "first.kt"), formField("second", "second.kt")),
                    mapOf(
                        "first.kt" to mapOf("fi" to "same.kt"),
                        "second.kt" to mapOf("fi" to "same.kt"),
                    ),
                ),
                setOf("fi"),
            )
        }
        listOf("", "../main.kt", "/main.kt", "src//main.kt", "src\\main.kt").forEach { filename ->
            assertValidationError(CourseStructureValidationError.INVALID_FILE_FIELD) {
                projectExerciseForm(exerciseBody(listOf(formField("file", filename))), setOf("en"))
            }
        }
    }

    @Test
    fun `exercise form projection enforces string and aggregate field boundaries`() {
        projectExerciseForm(
            exerciseBody(
                listOf(
                    formField(
                        "k".repeat(CourseStructureLimits.MAX_FILE_FIELD_KEY_CHARS),
                        "i18n_" + "f".repeat(CourseStructureLimits.MAX_FILENAME_CHARS),
                    ),
                ),
            ),
            setOf("en"),
        )
        assertValidationError(CourseStructureValidationError.INVALID_FILE_FIELD) {
            projectExerciseForm(
                exerciseBody(
                    listOf(
                        formField(
                            "k".repeat(CourseStructureLimits.MAX_FILE_FIELD_KEY_CHARS + 1),
                            "main.kt",
                        ),
                    ),
                ),
                setOf("en"),
            )
        }
        assertValidationError(CourseStructureValidationError.INVALID_FILE_FIELD) {
            projectExerciseForm(
                exerciseBody(
                    listOf(
                        formField(
                            "file",
                            "i18n_" + "f".repeat(CourseStructureLimits.MAX_FILENAME_CHARS + 1),
                        ),
                    ),
                ),
                setOf("en"),
            )
        }
        assertValidationError(CourseStructureValidationError.INVALID_FILE_FIELD) {
            projectExerciseForm(
                exerciseBody(
                    listOf(
                        formField(
                            "file",
                            "f".repeat(CourseStructureLimits.MAX_FILENAME_CHARS + 1),
                        ),
                    ),
                ),
                setOf("en"),
            )
        }

        val field = ProjectedFileField("file", "main.kt", emptyMap())
        val exact =
            buildMap {
                var remaining = CourseStructureLimits.MAX_FILE_FIELDS
                var exerciseId = 1L
                while (remaining > 0) {
                    val count = minOf(remaining, CourseStructureLimits.MAX_FORM_FIELDS_PER_EXERCISE)
                    put(exerciseId, ProjectedExerciseForm(List(count) { field }))
                    exerciseId += 1
                    remaining -= count
                }
            }
        requireExerciseFormTotalWithinLimit(exact)
        assertValidationError(CourseStructureValidationError.TOO_MANY_FILE_FIELDS) {
            requireExerciseFormTotalWithinLimit(
                exact + ((exact.keys.max() + 1) to ProjectedExerciseForm(listOf(field))),
            )
        }
    }

    @Test
    fun `serialized course snapshot accepts the byte ceiling and rejects one more byte`() {
        val empty = snapshotWithWeekName("")
        val fixedBytes = Json.encodeToString(empty).encodeToByteArray().size
        val exact = snapshotWithWeekName("x".repeat(CourseStructureLimits.MAX_SERIALIZED_SNAPSHOT_BYTES - fixedBytes))

        requireCourseSnapshotFits(exact)
        val error =
            assertFailsWith<CourseStructureValidationException> {
                requireCourseSnapshotFits(
                    exact.copy(
                        weeks =
                            exact.weeks.map {
                                it.copy(name = it.name + "x")
                            },
                    ),
                )
            }

        assertEquals(CourseStructureValidationError.SNAPSHOT_TOO_LARGE, error.validationError)
    }

    private fun courseModule(
        id: Long,
        name: String = "Week $id",
        exercises: List<ExerciseBriefDto> = emptyList(),
    ) = ExerciseModuleDto(
        id = id,
        displayName = name,
        exercises = exercises,
    )

    private fun exercise(
        id: Long,
        maxPoints: Int = 10,
        hasSubmittableFiles: Boolean = true,
    ) = ExerciseBriefDto(
        id = id,
        displayName = "Exercise $id",
        maxPoints = maxPoints,
        hasSubmittableFiles = hasSubmittableFiles,
    )

    private fun formField(
        key: String,
        title: String,
    ) = FormSpecFieldDto(
        type = "file",
        title = title,
        key = key,
    )

    private fun exerciseBody(
        fields: List<FormSpecFieldDto>,
        translations: Map<String, Map<String, String>> = emptyMap(),
    ) = ExerciseDto(
        id = 1,
        displayName = "Exercise",
        exerciseInfo =
            ExerciseInfoDto(
                formSpec = fields,
                formI18n = translations,
            ),
    )

    private fun snapshotWithWeekName(name: String) =
        CourseSnapshot(
            courseId = 1,
            lang = "en",
            courseConfigName = "",
            weeks =
                listOf(
                    fi.aalto.cs.hanami.courses.CourseWeek(
                        id = 1,
                        name = name,
                        modules = emptyList(),
                    ),
                ),
            fetchedAtMillis = 0,
            freshness = DataFreshness.FRESH,
            refreshing = false,
        )

    private inline fun assertValidationError(
        expected: CourseStructureValidationError,
        block: () -> Unit,
    ) {
        val error = assertFailsWith<CourseStructureValidationException>(block = block)
        assertEquals(expected, error.validationError)
    }

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(body: String) =
        respond(
            content = body,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
}
