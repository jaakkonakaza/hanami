package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import io.ktor.server.application.ApplicationCall

internal fun ApplicationCall.positiveLongParameterOrNull(name: String): Long? =
    parameters[name]
        ?.toLongOrNull()
        ?.takeIf(Long::isJavaScriptSafePositiveInteger)

internal fun ApplicationCall.courseIdParameter(): Long = positiveLongParameterOrNull("courseId") ?: throw InputValidationException("invalid course id")

internal fun ApplicationCall.exerciseIdParameter(): Long = positiveLongParameterOrNull("exerciseId") ?: throw InputValidationException("invalid exercise id")

internal fun ApplicationCall.studentIdParameter(): Long = positiveLongParameterOrNull("studentId") ?: throw InputValidationException("invalid student id")

internal fun ApplicationCall.submissionIdParameter(): Long = positiveLongParameterOrNull("submissionId") ?: throw InputValidationException("invalid submission id")
