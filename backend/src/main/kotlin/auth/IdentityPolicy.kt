package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger

internal object IdentityLimits {
    const val MAX_USERNAME_CHARS = 255
    const val MAX_FULL_NAME_CHARS = 512
    const val MAX_EMAIL_CHARS = 320
    const val MAX_COURSE_NAME_CHARS = 255
    const val MAX_COURSE_CODE_CHARS = 255
    const val MAX_COURSE_INSTANCE_NAME_CHARS = 255
    const val MAX_URL_CHARS = 2_048
    const val MAX_COURSES_PER_ROLE = 10_000
}

internal enum class IdentityValidationError {
    INVALID_USER,
    TOO_MANY_COURSES,
    INVALID_COURSE_ID,
    INVALID_COURSE_REFERENCE,
}

internal class IdentityValidationException(
    val validationError: IdentityValidationError,
) : IllegalStateException("Identity source returned invalid data: ${validationError.name}")

internal fun Identity.validated(): Identity {
    requireValidIdentity(
        userId.isJavaScriptSafePositiveInteger() &&
            username.isRequiredBoundedText(IdentityLimits.MAX_USERNAME_CHARS) &&
            fullName.isOptionalBoundedText(IdentityLimits.MAX_FULL_NAME_CHARS) &&
            email.isOptionalBoundedText(IdentityLimits.MAX_EMAIL_CHARS),
        IdentityValidationError.INVALID_USER,
    )
    listOf(teacherCourses, assistantCourses, staffCourses, enrolledCourses).forEach { courseIds ->
        requireValidIdentity(
            courseIds.size <= IdentityLimits.MAX_COURSES_PER_ROLE,
            IdentityValidationError.TOO_MANY_COURSES,
        )
        requireValidIdentity(
            courseIds.all(Long::isJavaScriptSafePositiveInteger),
            IdentityValidationError.INVALID_COURSE_ID,
        )
    }
    requireValidIdentity(
        teacherCourseDetails.size <= IdentityLimits.MAX_COURSES_PER_ROLE,
        IdentityValidationError.TOO_MANY_COURSES,
    )
    requireValidIdentity(
        teacherCourseDetails.all { (courseId, reference) ->
            courseId in teacherCourses &&
                reference.id == courseId &&
                reference.isValid()
        },
        IdentityValidationError.INVALID_COURSE_REFERENCE,
    )
    return copy(
        teacherCourses = teacherCourses.toSet(),
        teacherCourseDetails = teacherCourseDetails.toMap(),
        assistantCourses = assistantCourses.toSet(),
        staffCourses = staffCourses.toSet(),
        enrolledCourses = enrolledCourses.toSet(),
    )
}

internal fun UserProfile.validated(): UserProfile {
    requireValidIdentity(
        id.isJavaScriptSafePositiveInteger() &&
            username.isRequiredBoundedText(IdentityLimits.MAX_USERNAME_CHARS) &&
            fullName.isOptionalBoundedText(IdentityLimits.MAX_FULL_NAME_CHARS) &&
            email.isOptionalBoundedText(IdentityLimits.MAX_EMAIL_CHARS),
        IdentityValidationError.INVALID_USER,
    )
    listOf(enrolledCourseIds, staffCourseIds, teacherCourseIds, assistantCourseIds).forEach { courseIds ->
        requireValidIdentity(
            courseIds.size <= IdentityLimits.MAX_COURSES_PER_ROLE,
            IdentityValidationError.TOO_MANY_COURSES,
        )
        requireValidIdentity(
            courseIds.all(Long::isJavaScriptSafePositiveInteger),
            IdentityValidationError.INVALID_COURSE_ID,
        )
    }
    return copy(
        enrolledCourseIds = enrolledCourseIds.toSet(),
        staffCourseIds = staffCourseIds.toSet(),
        teacherCourseIds = teacherCourseIds.toSet(),
        assistantCourseIds = assistantCourseIds.toSet(),
    )
}

internal fun Identity.retainedWeightBytes(): Long {
    var bytes = 128L + username.utf8Bytes() + fullName.utf8Bytes() + email.utf8Bytes()
    bytes += (teacherCourses.size + assistantCourses.size + staffCourses.size + enrolledCourses.size) * 40L
    teacherCourseDetails.forEach { (_, reference) ->
        bytes +=
            96L +
            reference.name.utf8Bytes() +
            reference.code.utf8Bytes() +
            reference.instanceName.utf8Bytes() +
            reference.htmlUrl.utf8Bytes()
    }
    return bytes
}

internal fun UserProfile.retainedWeightBytes(): Long =
    128L +
        username.utf8Bytes() +
        fullName.utf8Bytes() +
        email.utf8Bytes() +
        (enrolledCourseIds.size + staffCourseIds.size + teacherCourseIds.size + assistantCourseIds.size) * 40L

private fun CourseReference.isValid(): Boolean =
    id.isJavaScriptSafePositiveInteger() &&
        name.isOptionalBoundedText(IdentityLimits.MAX_COURSE_NAME_CHARS) &&
        code.isOptionalBoundedText(IdentityLimits.MAX_COURSE_CODE_CHARS) &&
        instanceName.isOptionalBoundedText(IdentityLimits.MAX_COURSE_INSTANCE_NAME_CHARS) &&
        htmlUrl.isOptionalBoundedText(IdentityLimits.MAX_URL_CHARS)

private fun String.isRequiredBoundedText(maxChars: Int): Boolean = isNotBlank() && length <= maxChars && none(Char::isISOControl)

private fun String?.isOptionalBoundedText(maxChars: Int): Boolean = this == null || (length <= maxChars && none(Char::isISOControl))

private fun String?.utf8Bytes(): Long = this?.encodeToByteArray()?.size?.toLong() ?: 0L

private fun requireValidIdentity(
    condition: Boolean,
    error: IdentityValidationError,
) {
    if (!condition) throw IdentityValidationException(error)
}
