package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.aplus.internal.AplusCourseStructureApi
import fi.aalto.cs.hanami.courses.CourseSnapshot
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CourseStructureMapperTest {
    @Test
    fun `course structure rejects duplicate upstream identities`() {
        val exercise =
            AplusCourseStructureApi.Exercises.Exercise(
                id = 100,
                displayName = "Exercise",
                maxPoints = 10,
                hasSubmittableFiles = true,
            )
        val module =
            AplusCourseStructureApi.Exercises.CourseModule(
                id = 10,
                displayName = "Week 1",
                exercises =
                    listOf(
                        exercise,
                        exercise,
                        exercise.copy(id = 0),
                        exercise.copy(id = Long.MAX_VALUE),
                        exercise.copy(id = 101, hasSubmittableFiles = false),
                    ),
            )

        val duplicateWeek =
            assertFailsWith<CourseStructureValidationException> {
                validatedCourseModules(listOf(module.copy(exercises = emptyList()), module.copy(exercises = emptyList())))
            }
        assertEquals(CourseStructureValidationError.DUPLICATE_WEEK_ID, duplicateWeek.validationError)

        val duplicateExercise =
            assertFailsWith<CourseStructureValidationException> {
                validatedCourseModules(listOf(module.copy(exercises = listOf(exercise, exercise))))
            }
        assertEquals(CourseStructureValidationError.DUPLICATE_EXERCISE_ID, duplicateExercise.validationError)
    }

    @Test
    fun `projected modules produce one course week`() {
        val module = ProjectedCourseModule(10, "Week 1", emptyList())
        val structure =
            localizeCourseStructure(
                entry = courseEntry(),
                lang = "en",
                base = CourseStructureBase(null, listOf(module), emptyMap()),
            )

        assertEquals(listOf(10L), structure.snapshot.weeks.map { it.id })
    }

    @Test
    fun `maximum course config name remains readable in a course snapshot`() {
        val name = "x".repeat(fi.aalto.cs.hanami.courses.CourseStructureLimits.MAX_COURSE_CONFIG_NAME_CHARS)
        val config = ProjectedCourseConfig(name, emptyMap())

        val structure =
            localizeCourseStructure(
                entry = courseEntry(),
                lang = "en",
                base = CourseStructureBase(config, emptyList(), emptyMap()),
            )

        assertEquals(name, structure.snapshot.courseConfigName)
        assertEquals(name, Json.decodeFromString<CourseSnapshot>(Json.encodeToString(structure.snapshot)).courseConfigName)
    }

    private fun courseEntry() =
        fi.aalto.cs.hanami.courses.CourseEntry(
            configuration =
                fi.aalto.cs.hanami.courses.CourseConfiguration(
                    id = 1,
                    slug = "course",
                    name = "Course",
                    languages = listOf("en"),
                    highlightLanguages = emptyList(),
                    listed = true,
                    courseConfigUrl = null,
                    templates =
                        fi.aalto.cs.hanami.courses.CourseTemplateSettings
                            .automatic(),
                    ltiLoginUrl = null,
                    tags = emptyList(),
                    visibleTagSlugs = emptyList(),
                    graders = emptyList(),
                    manualGradingExercises = emptyList(),
                ),
            revision = 1,
        )
}
