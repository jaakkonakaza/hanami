package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.aplus.AplusException
import fi.aalto.cs.hanami.aplus.AplusForbiddenException
import fi.aalto.cs.hanami.aplus.AplusNotFoundException
import fi.aalto.cs.hanami.aplus.AplusUnauthorizedException
import fi.aalto.cs.hanami.aplus.AplusWriteException
import fi.aalto.cs.hanami.aplus.AplusWriteRejectedException
import fi.aalto.cs.hanami.auth.ForbiddenException
import fi.aalto.cs.hanami.auth.FrontendSessionCreationDisabledException
import fi.aalto.cs.hanami.auth.FrontendSessionService
import fi.aalto.cs.hanami.auth.InvalidFrontendServiceCredentialException
import fi.aalto.cs.hanami.auth.InvalidFrontendSessionException
import fi.aalto.cs.hanami.auth.InvalidLtiNonceException
import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.auth.MissingFrontendServiceCredentialException
import fi.aalto.cs.hanami.auth.MissingTokenException
import fi.aalto.cs.hanami.auth.ReplayedLtiNonceException
import fi.aalto.cs.hanami.codequestions.CodeQuestionRevisionConflictException
import fi.aalto.cs.hanami.courses.CoursePublicationInProgressException
import fi.aalto.cs.hanami.courses.CourseRefreshQueueFullException
import fi.aalto.cs.hanami.courses.DuplicateCourseException
import fi.aalto.cs.hanami.courses.ManualGradingExerciseConflictException
import fi.aalto.cs.hanami.courses.RevisionConflictException
import fi.aalto.cs.hanami.courses.StaleCourseException
import fi.aalto.cs.hanami.courses.UnknownCourseException
import fi.aalto.cs.hanami.courses.UnknownCourseExerciseException
import fi.aalto.cs.hanami.courses.isPublicApiV1
import fi.aalto.cs.hanami.courses.respondApiV1Error
import fi.aalto.cs.hanami.feedback.MailSendException
import fi.aalto.cs.hanami.feedback.MailUnavailableException
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityConflictException
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityExpiredException
import fi.aalto.cs.hanami.manualgrading.ManualGradingDeliveryException
import fi.aalto.cs.hanami.manualgrading.ManualGradingDisabledException
import fi.aalto.cs.hanami.manualgrading.ManualGradingException
import fi.aalto.cs.hanami.manualgrading.ManualGradingExerciseNotFoundException
import fi.aalto.cs.hanami.manualgrading.ManualGradingSecretException
import fi.aalto.cs.hanami.outbound.OutboundResourceException
import fi.aalto.cs.hanami.submissions.GradingSubmissionLimitExceededException
import fi.aalto.cs.hanami.submissions.InvalidSubmissionContentException
import fi.aalto.cs.hanami.submissions.SubmissionLoadOverloadedException
import fi.aalto.cs.hanami.validation.InputValidationException
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.plugins.callid.callId
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
data class ErrorBody(
    val code: String,
    val detail: String? = null,
    val requestId: String,
    val fieldErrors: Map<String, List<String>>? = null,
)

fun Application.configureErrorHandling(frontendSessions: FrontendSessionService? = null) {
    install(StatusPages) {
        configureAuthenticationErrorHandling(frontendSessions)
        configureAplusErrorHandling(frontendSessions)
        configureCourseErrorHandling()
        configureMailAndOutboundErrorHandling()
        configureManualGradingErrorHandling()
        configureCodeQuestionErrorHandling()
        configureRequestErrorHandling()
        configureSubmissionErrorHandling()
        configureFallbackErrorHandling()
    }
}

private fun StatusPagesConfig.configureAuthenticationErrorHandling(frontendSessions: FrontendSessionService?) {
    exception<MissingTokenException> { call, _ ->
        call.respondAuthenticationError()
    }
    exception<MissingFrontendServiceCredentialException> { call, _ ->
        call.respondError(HttpStatusCode.Unauthorized, "invalid_frontend_service", "Authentication failed")
    }
    exception<InvalidFrontendServiceCredentialException> { call, _ ->
        call.respondError(HttpStatusCode.Unauthorized, "invalid_frontend_service", "Authentication failed")
    }
    exception<InvalidFrontendSessionException> { call, _ ->
        call.respondError(HttpStatusCode.Unauthorized, "invalid_session", "Authentication failed")
    }
    exception<FrontendSessionCreationDisabledException> { call, _ ->
        call.respondError(
            HttpStatusCode.ServiceUnavailable,
            "session_creation_disabled",
            "Sign-in is temporarily unavailable",
        )
    }
    exception<InvalidLtiNonceException> { call, _ ->
        call.respondError(HttpStatusCode.BadRequest, "invalid_lti_nonce", "LTI nonce or timestamp is invalid")
    }
    exception<ReplayedLtiNonceException> { call, _ ->
        call.respondError(HttpStatusCode.Conflict, "lti_nonce_replayed", "LTI launch has already been used")
    }
    exception<InvalidTokenException> { call, _ ->
        if (call.isFrontendSessionCreation()) {
            call.respondSafeError(HttpStatusCode.Unauthorized, "invalid_token", "Authentication failed")
        } else {
            if (call.isFrontendApi()) call.revokeFrontendSession(frontendSessions)
            call.respondAuthenticationError()
        }
    }
    exception<ForbiddenException> { call, _ ->
        call.respondError(HttpStatusCode.Forbidden, "forbidden", "Teacher access is required")
    }
}

private fun StatusPagesConfig.configureAplusErrorHandling(frontendSessions: FrontendSessionService?) {
    exception<AplusUnauthorizedException> { call, _ ->
        if (call.isFrontendApi()) call.revokeFrontendSession(frontendSessions)
        call.respondAuthenticationError()
    }
    exception<AplusForbiddenException> { call, _ ->
        call.respondError(HttpStatusCode.Forbidden, "forbidden", "Teacher access is required")
    }
    exception<AplusNotFoundException> { call, _ ->
        call.respondError(HttpStatusCode.NotFound, "not_found", "A+ resource was not found")
    }
    exception<AplusWriteRejectedException> { call, cause ->
        call.application.log.warn("A+ rejected write: {}", cause.message)
        call.respondError(HttpStatusCode.BadGateway, "aplus_rejected", "A+ rejected the request")
    }
    exception<AplusWriteException> { call, cause ->
        call.application.log.warn("A+ write outcome is unknown: {}", cause.message)
        call.respondError(HttpStatusCode.BadGateway, "aplus_unavailable", "A+ is unavailable")
    }
    exception<AplusException> { call, cause ->
        call.application.log.warn("A+ request failed: {}", cause.message)
        call.respondError(HttpStatusCode.BadGateway, "aplus_unavailable", "A+ is unavailable")
    }
}

private fun StatusPagesConfig.configureCourseErrorHandling() {
    exception<UnknownCourseException> { call, _ ->
        call.respondError(HttpStatusCode.NotFound, "not_found", "Course was not found")
    }
    exception<UnknownCourseExerciseException> { call, _ ->
        call.respondError(HttpStatusCode.NotFound, "not_found", "Exercise was not found")
    }
    exception<RevisionConflictException> { call, _ ->
        call.respondError(
            internalStatus = HttpStatusCode.Conflict,
            error = "revision_conflict",
            publicDetail = "Course settings changed since they were read",
            publicStatus = HttpStatusCode.PreconditionFailed,
        )
    }
    exception<StaleCourseException> { call, _ ->
        call.respondError(HttpStatusCode.Conflict, "stale_course", "Course settings changed since authorization")
    }
    exception<CoursePublicationInProgressException> { call, _ ->
        call.respondError(
            HttpStatusCode.Conflict,
            "course_publication_in_progress",
            "Course settings cannot change while feedback is being published",
        )
    }
    exception<DuplicateCourseException> { call, _ ->
        call.respondError(HttpStatusCode.Conflict, "course_conflict", "Course settings conflict")
    }
    exception<CourseRefreshQueueFullException> { call, _ ->
        call.respondError(HttpStatusCode.ServiceUnavailable, "refresh_overloaded", "Refresh queue is full")
    }
    exception<ManualGradingExerciseConflictException> { call, _ ->
        call.respondError(
            HttpStatusCode.Conflict,
            "manual_grading_exercise_conflict",
            "Manual grading exercise is already assigned to another course",
        )
    }
}

private fun StatusPagesConfig.configureMailAndOutboundErrorHandling() {
    exception<MailUnavailableException> { call, _ ->
        call.respondError(HttpStatusCode.ServiceUnavailable, "mail_unavailable", "Email is unavailable")
    }
    exception<MailSendException> { call, cause ->
        call.application.log.warn("Mail send failed: {}", cause.message)
        call.respondError(HttpStatusCode.BadGateway, "mail_failed", "Email delivery failed")
    }
    exception<OutboundResourceException> { call, cause ->
        call.application.log.warn("Outbound resource request failed: {}", cause.message)
        call.respondError(
            HttpStatusCode.BadGateway,
            "outbound_resource_unavailable",
            "Outbound resource is unavailable",
        )
    }
}

private fun StatusPagesConfig.configureManualGradingErrorHandling() {
    exception<ManualGradingCapabilityExpiredException> { call, cause ->
        call.application.log.warn("Manual grading capability expired: {}", cause.message)
        call.respondError(HttpStatusCode.Gone, "manual_grading_expired", "Manual grading capability expired")
    }
    exception<ManualGradingCapabilityConflictException> { call, cause ->
        call.application.log.warn("Manual grading conflict: {}", cause.message)
        call.respondError(HttpStatusCode.Conflict, "manual_grading_conflict", "Manual grading state conflict")
    }
    exception<ManualGradingDeliveryException> { call, cause ->
        call.application.log.warn("Manual grading failed: {}", cause.message)
        call.respondError(HttpStatusCode.BadGateway, "manual_grading_failed", "Manual grading delivery failed")
    }
    exception<ManualGradingException> { call, cause ->
        call.application.log.error("Unhandled manual grading failure", cause)
        call.respondError(HttpStatusCode.InternalServerError, "manual_grading_failed", "Manual grading failed")
    }
    exception<ManualGradingSecretException> { call, _ ->
        call.respondError(HttpStatusCode.Forbidden, "forbidden", "Authentication failed")
    }
    exception<ManualGradingDisabledException> { call, _ ->
        call.respondError(HttpStatusCode.ServiceUnavailable, "manual_grading_disabled", "Manual grading is disabled")
    }
    exception<ManualGradingExerciseNotFoundException> { call, _ ->
        call.respondError(HttpStatusCode.NotFound, "manual_grading_exercise_not_found", "Exercise was not found")
    }
}

private fun StatusPagesConfig.configureRequestErrorHandling() {
    exception<PayloadTooLargeException> { call, _ ->
        call.respondError(HttpStatusCode.PayloadTooLarge, "payload_too_large", "Request body exceeds 2 MB")
    }
    exception<UnsupportedMediaTypeException> { call, _ ->
        call.respondError(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type", "Content-Type is not supported")
    }
    exception<InputValidationException> { call, _ ->
        call.respondError(
            internalStatus = HttpStatusCode.BadRequest,
            error = "bad_request",
            publicDetail = "Request validation failed",
            publicError = "validation_failed",
        )
    }
    exception<BadRequestException> { call, _ ->
        call.respondError(
            internalStatus = HttpStatusCode.BadRequest,
            error = "bad_request",
            publicDetail = "Request could not be read",
            publicError = "invalid_request",
        )
    }
}

private fun StatusPagesConfig.configureFallbackErrorHandling() {
    exception<CancellationException> { _, cause ->
        throw cause
    }
    exception<Throwable> { call, cause ->
        call.application.log.error("Unhandled error", cause)
        call.respondError(HttpStatusCode.InternalServerError, "internal", "Internal server error")
    }
}

private fun StatusPagesConfig.configureCodeQuestionErrorHandling() {
    exception<CodeQuestionRevisionConflictException> { call, _ ->
        call.respondError(
            HttpStatusCode.PreconditionFailed,
            "revision_conflict",
            "Code question changed since it was read",
        )
    }
}

private fun StatusPagesConfig.configureSubmissionErrorHandling() {
    exception<GradingSubmissionLimitExceededException> { call, _ ->
        call.respondError(
            HttpStatusCode.UnprocessableEntity,
            "grading_queue_too_large",
            "Grading queue exceeds the configured submission limit",
        )
    }
    exception<InvalidSubmissionContentException> { call, cause ->
        call.application.log.warn("Invalid upstream submission content: {}", cause.message)
        call.respondError(HttpStatusCode.BadGateway, "submission_unavailable", "Submission content is unavailable")
    }
    exception<SubmissionLoadOverloadedException> { call, _ ->
        call.respondError(
            HttpStatusCode.ServiceUnavailable,
            "submission_overloaded",
            "Submission content is temporarily unavailable",
        )
    }
}

@Suppress("TooGenericExceptionCaught")
private suspend fun ApplicationCall.revokeFrontendSession(frontendSessions: FrontendSessionService?) {
    val sessionId = frontendSessionIdOrNull() ?: return
    if (frontendSessions == null) return
    try {
        frontendSessions.revoke(sessionId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        application.log.error("Frontend session revocation failed; requestId={}", callId, error)
    }
}

private suspend fun ApplicationCall.respondAuthenticationError() {
    val code = if (isFrontendApi()) "invalid_session" else "invalid_token"
    respondError(HttpStatusCode.Unauthorized, code, "Authentication failed")
}

private fun ApplicationCall.isFrontendApi(): Boolean = request.path().startsWith("/internal/frontend/")

private fun ApplicationCall.isFrontendSessionCreation(): Boolean = request.httpMethod == HttpMethod.Post && request.path() == "/internal/frontend/sessions"

internal suspend fun ApplicationCall.respondSafeError(
    status: HttpStatusCode,
    code: String,
    detail: String? = null,
    fieldErrors: Map<String, List<String>>? = null,
) {
    respond(status, ErrorBody(code, detail, requireNotNull(callId), fieldErrors))
}

private suspend fun ApplicationCall.respondError(
    internalStatus: HttpStatusCode,
    error: String,
    publicDetail: String,
    publicStatus: HttpStatusCode = internalStatus,
    publicError: String = error,
) {
    if (isPublicApiV1()) {
        respondApiV1Error(publicStatus, publicError, publicDetail)
    } else {
        respondSafeError(internalStatus, error, publicDetail)
    }
}
