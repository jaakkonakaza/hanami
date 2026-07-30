package fi.aalto.cs.hanami.courses

fun List<ExternalCourseTag>.toCourseTags(): List<CourseTag> =
    map { tag ->
        CourseTag(
            slug = tag.slug,
            name = tag.name,
            description = tag.description,
            color = tag.color,
            fontWhite = tag.fontWhite,
        )
    }

fun CourseEntry.refreshedFromAplus(
    aplusTags: List<ExternalCourseTag>,
    ltiLoginUrl: String?,
): CourseConfiguration {
    val tags = aplusTags.toCourseTags()
    val knownSlugs = tags.mapTo(mutableSetOf()) { it.slug }
    val visible = visibleTagSlugs.filter { it in knownSlugs }
    return configuration.copy(
        tags = tags,
        visibleTagSlugs = visible,
        graders =
            graders.map { grader ->
                grader.copy(
                    feedbackTags = grader.feedbackTags.filter { it in knownSlugs && it in visible },
                    gradingTags = grader.gradingTags.filter { it in knownSlugs && it in visible },
                )
            },
        ltiLoginUrl = ltiLoginUrl,
    )
}
