package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.courses.*

fun defaultTestCourseTags(): List<CourseTag> =
    listOf(
        CourseTag("en", "English", "Grading in English", "#1e88e5", false),
        CourseTag("fi", "Finnish", "", "#43a047", false),
        CourseTag("sv", "Swedish", "", "#fb8c00", false),
        CourseTag("extra-tag", "Extra", "", "#8e24aa", true),
        CourseTag("andy", "Andy", "", "#6d4c41", false),
        CourseTag("group-a", "Group A", "", "#546e7a", false),
    )

fun testCourseConfiguration() =
    CourseConfiguration(
        id = 1,
        slug = "test-course",
        name = "Test Course",
        languages = listOf("en", "fi", "sv"),
        highlightLanguages = listOf("python"),
        courseConfigUrl = null,
        templates = CourseTemplateSettings.automatic(),
        listed = true,
        tags = defaultTestCourseTags(),
        visibleTagSlugs = defaultTestCourseTags().map { it.slug },
        graders = emptyList(),
        manualGradingExercises = emptyList(),
    )

internal fun teacherRequest(
    entry: CourseEntry,
    token: String = TEACHER_TOKEN,
): AuthorizedCourseRequest =
    AuthorizedCourseRequest(
        entry = entry,
        token = token,
        identity =
            Identity(
                userId = 10,
                username = "teacher",
                fullName = "Teacher",
                email = "teacher@example.com",
                teacherCourses = setOf(entry.id),
                assistantCourses = emptySet(),
                staffCourses = emptySet(),
                enrolledCourses = emptySet(),
            ),
        role = Role.TEACHER,
    )
