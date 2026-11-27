package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.CourseBriefDto
import fi.aalto.cs.aplus.client.dto.CourseDto
import fi.aalto.cs.aplus.client.dto.UserDto
import fi.aalto.cs.aplus.client.dto.UserTagDto
import fi.aalto.cs.hanami.auth.CourseReference
import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.IdentityLimits
import fi.aalto.cs.hanami.auth.IdentityValidationException
import fi.aalto.cs.hanami.auth.validated
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.ExternalCourse
import fi.aalto.cs.hanami.courses.ExternalCourseTag
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger

internal data class LtiMetadata(
    val courseHtmlUrl: String,
    val loginUrl: String?,
)

internal fun projectIdentity(
    raw: UserDto,
    client: AplusClient,
): Identity {
    val teacherReferences = raw.teacherCourses.projectTeacherCourses(client)
    val identity =
        Identity(
            userId = raw.id,
            username = raw.username,
            fullName = raw.fullName,
            email = raw.email,
            teacherCourses = teacherReferences.keys,
            teacherCourseDetails = teacherReferences,
            assistantCourses = raw.assistantCourses.projectCourseIds("ASSISTANT"),
            staffCourses = raw.staffCourses.projectCourseIds("STAFF"),
            enrolledCourses = raw.enrolledCourses.projectCourseIds("ENROLLED"),
        )
    return try {
        identity.validated()
    } catch (error: IdentityValidationException) {
        throw AplusProjectionException("INVALID_IDENTITY_${error.validationError.name}", error)
    }
}

internal fun projectExternalCourse(
    expectedCourseId: Long,
    raw: CourseDto,
    client: AplusClient,
): ExternalCourse {
    val id = raw.id
    val htmlUrl = raw.htmlUrl.orEmpty()
    val endingTime = raw.endingTime.orEmpty()
    requireAplusProjection(id == expectedCourseId && id.isJavaScriptSafePositiveInteger(), "COURSE_ID_MISMATCH")
    requireAplusProjection(
        raw.name.isValidOptionalText(IdentityLimits.MAX_COURSE_NAME_CHARS) &&
            raw.code.isValidOptionalText(IdentityLimits.MAX_COURSE_CODE_CHARS) &&
            raw.instanceName.isValidOptionalText(IdentityLimits.MAX_COURSE_INSTANCE_NAME_CHARS) &&
            htmlUrl.isValidRequiredText(IdentityLimits.MAX_URL_CHARS) &&
            endingTime.isValidRequiredText(MAX_COURSE_TIMESTAMP_CHARS) &&
            raw.image.isValidOptionalText(IdentityLimits.MAX_URL_CHARS),
        "INVALID_COURSE_METADATA",
    )
    return ExternalCourse(
        id = id,
        name = raw.name,
        code = raw.code,
        instanceName = raw.instanceName,
        htmlUrl = client.validateAplusUrl(htmlUrl),
        endingTime = endingTime,
        imageUrl = raw.image?.let(client::validateAplusUrl),
    )
}

/**
 * [UserTagDto.color] is nullable for tags embedded in the points tree.
 * An absent colour in the course tag listing is accepted as no colour.
 */
internal fun projectExternalCourseTags(raw: List<UserTagDto>): List<ExternalCourseTag> {
    requireAplusProjection(
        raw.size <= CourseConfigurationValidator.MAX_TAGS,
        "TOO_MANY_COURSE_TAGS",
    )
    val slugs = HashSet<String>(raw.size)
    return raw.map { tag ->
        requireAplusProjection(
            slugs.add(tag.slug) &&
                CourseConfigurationValidator.TAG_SLUG.matches(tag.slug) &&
                tag.name.isValidRequiredText(CourseConfigurationValidator.MAX_TAG_NAME_CHARS) &&
                tag.description.isValidOptionalText(CourseConfigurationValidator.MAX_TAG_DESCRIPTION_CHARS) &&
                tag.color.isValidOptionalText(CourseConfigurationValidator.MAX_TAG_COLOR_CHARS),
            "INVALID_COURSE_TAG",
        )
        ExternalCourseTag(tag.slug, tag.name, tag.description, tag.color.orEmpty(), tag.fontWhite)
    }
}

internal fun projectCourseHtmlUrl(
    raw: String,
    client: AplusClient,
): String {
    requireAplusProjection(raw.isValidRequiredText(IdentityLimits.MAX_URL_CHARS), "INVALID_COURSE_HTML_URL")
    return client.validateAplusUrl(raw)
}

internal fun projectLtiMetadata(
    courseHtmlUrl: String,
    loginUrl: String?,
    client: AplusClient,
): LtiMetadata {
    requireAplusProjection(
        loginUrl.isValidOptionalText(IdentityLimits.MAX_URL_CHARS),
        "INVALID_LTI_LOGIN_URL",
    )
    return LtiMetadata(
        courseHtmlUrl = courseHtmlUrl,
        loginUrl = loginUrl?.let(client::validateAplusUrl),
    )
}

internal fun ExternalCourse.retainedWeightBytes(): Long =
    96L +
        name.utf8Bytes() +
        code.utf8Bytes() +
        instanceName.utf8Bytes() +
        htmlUrl.utf8Bytes() +
        endingTime.utf8Bytes() +
        imageUrl.utf8Bytes()

internal fun List<ExternalCourseTag>.retainedTagWeightBytes(): Long =
    96L +
        sumOf { tag ->
            80L +
                tag.slug.utf8Bytes() +
                tag.name.utf8Bytes() +
                tag.description.utf8Bytes() +
                tag.color.utf8Bytes()
        }

internal fun LtiMetadata.retainedWeightBytes(): Long = 64L + courseHtmlUrl.utf8Bytes() + loginUrl.utf8Bytes()

private fun List<CourseBriefDto>.projectCourseIds(role: String): Set<Long> {
    requireAplusProjection(size <= IdentityLimits.MAX_COURSES_PER_ROLE, "TOO_MANY_${role}_COURSES")
    val ids = map(CourseBriefDto::id)
    requireAplusProjection(
        ids.all(Long::isJavaScriptSafePositiveInteger) && ids.distinct().size == ids.size,
        "INVALID_${role}_COURSE_IDS",
    )
    return ids.toSet()
}

private fun List<CourseBriefDto>.projectTeacherCourses(client: AplusClient): Map<Long, CourseReference> {
    requireAplusProjection(size <= IdentityLimits.MAX_COURSES_PER_ROLE, "TOO_MANY_TEACHER_COURSES")
    val ids = HashSet<Long>(size)
    return associate { reference ->
        requireAplusProjection(
            reference.id.isJavaScriptSafePositiveInteger() &&
                ids.add(reference.id) &&
                reference.name.isValidOptionalText(IdentityLimits.MAX_COURSE_NAME_CHARS) &&
                reference.code.isValidOptionalText(IdentityLimits.MAX_COURSE_CODE_CHARS) &&
                reference.instanceName.isValidOptionalText(IdentityLimits.MAX_COURSE_INSTANCE_NAME_CHARS) &&
                reference.htmlUrl.isValidOptionalText(IdentityLimits.MAX_URL_CHARS),
            "INVALID_TEACHER_COURSE_REFERENCE",
        )
        reference.id to
            CourseReference(
                id = reference.id,
                name = reference.name,
                code = reference.code,
                instanceName = reference.instanceName,
                htmlUrl = reference.htmlUrl?.let(client::validateAplusUrl),
            )
    }
}

private fun String.isValidRequiredText(maxChars: Int): Boolean = isNotBlank() && length <= maxChars && none(Char::isISOControl)

private fun String?.isValidOptionalText(maxChars: Int): Boolean = this == null || (length <= maxChars && none(Char::isISOControl))

private fun String?.utf8Bytes(): Long = this?.encodeToByteArray()?.size?.toLong() ?: 0L

private const val MAX_COURSE_TIMESTAMP_CHARS = 64
