package fi.aalto.cs.hanami.http

import fi.aalto.cs.hanami.AppServices
import fi.aalto.cs.hanami.auth.CreateFrontendSessionRequest
import fi.aalto.cs.hanami.auth.InvalidFrontendSessionException
import fi.aalto.cs.hanami.auth.frontendSessionRevocationRoute
import fi.aalto.cs.hanami.auth.ltiReplayProtectionRoutes
import fi.aalto.cs.hanami.auth.sessionRoutes
import fi.aalto.cs.hanami.codequestions.codeQuestionRoutes
import fi.aalto.cs.hanami.courses.courseConfigurationRoutes
import fi.aalto.cs.hanami.courses.courseDiscoveryRoutes
import fi.aalto.cs.hanami.courses.courseRoutes
import fi.aalto.cs.hanami.courses.publicCourseDiscoveryRoute
import fi.aalto.cs.hanami.courses.publicCourseSettingsApiRoutes
import fi.aalto.cs.hanami.feedback.feedbackRoutes
import fi.aalto.cs.hanami.grading.gradingExerciseRoutes
import fi.aalto.cs.hanami.grading.gradingOverviewRoutes
import fi.aalto.cs.hanami.grading.rubricRoutes
import fi.aalto.cs.hanami.grading.studentAssessmentRoutes
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.manualgrading.manualGradingRoutes
import fi.aalto.cs.hanami.preferences.preferenceRoutes
import fi.aalto.cs.hanami.submissions.studentSubmissionRoutes
import fi.aalto.cs.hanami.submissions.submissionRoutes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.OpenApiDoc
import io.ktor.openapi.OpenApiInfo
import io.ktor.server.application.Application
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.OpenApiDocSource
import io.ktor.server.routing.openapi.hide
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.utils.io.ExperimentalKtorApi

internal const val MAX_WRITE_BODY_BYTES = 2_000_000
internal const val MAX_CODE_QUESTION_UPLOAD_BODY_BYTES = 2_359_296
private val codeQuestionUploadPath =
    Regex(
        "^/internal/frontend/courses/[1-9][0-9]*/code-questions" +
            "(?:/[0-9A-Za-z]{${HanamiIds.LENGTH}}/files)?$",
    )

fun Application.configureRouting(services: AppServices) {
    routing {
        healthRoutes(services::isReady)
        metricsRoutes(services::scrapeMetrics)
        lateinit var publicApiV1: Route
        route("/api") {
            install(RequestBodyLimit) {
                bodyLimit { MAX_WRITE_BODY_BYTES.toLong() }
            }
            manualGradingRoutes(services.manualGradingAdmin)
            publicApiV1 =
                route("/v1") {
                    publicCourseSettingsApiRoutes(services.session, services.courseSettings)
                    @OptIn(ExperimentalKtorApi::class)
                    get("/openapi.json") {
                        val source = OpenApiDocSource.Routing(routes = { publicApiV1.descendants() })
                        val document =
                            source.read(
                                call.application,
                                OpenApiDoc(info = OpenApiInfo("Hanami public API", "1.0.0")),
                            )
                        call.respondText(finalizePublicOpenApi(document.content), ContentType.Application.Json)
                    }.hide()
                }
        }
        lateinit var frontendApi: Route
        frontendApi =
            route("/internal/frontend") {
                install(RequestBodyLimit) {
                    bodyLimit { call ->
                        if (
                            call.request.httpMethod == HttpMethod.Post &&
                            codeQuestionUploadPath.matches(call.request.path())
                        ) {
                            MAX_CODE_QUESTION_UPLOAD_BODY_BYTES.toLong()
                        } else {
                            MAX_WRITE_BODY_BYTES.toLong()
                        }
                    }
                }
                install(FrontendServiceAuthentication) {
                    sessions = services.frontendSessions
                }
                install(FrontendSessionAuthentication) {
                    sessions = services.frontendSessions
                }
                post("/sessions") {
                    if (call.request.headers[HttpHeaders.Authorization] != null) {
                        throw InvalidFrontendSessionException()
                    }
                    val request = call.receive<CreateFrontendSessionRequest>()
                    call.respond(
                        HttpStatusCode.Created,
                        services.frontendSessions.create(request.token, request.replacedSessionId),
                    )
                }
                @OptIn(ExperimentalKtorApi::class)
                get("/openapi.json") {
                    val source = OpenApiDocSource.Routing(routes = { frontendApi.descendants() })
                    val document =
                        source.read(
                            call.application,
                            OpenApiDoc(info = OpenApiInfo("Hanami frontend API", "2026.7.0")),
                        )
                    call.respondText(finalizeFrontendOpenApi(document.content), ContentType.Application.Json)
                }.hide()
                publicCourseDiscoveryRoute(services.courseSettings)
                ltiReplayProtectionRoutes(services.ltiReplayProtection)
                frontendSessionRevocationRoute(services.frontendSessions)
                sessionRoutes(
                    services.session,
                    services.preferenceService,
                )
                preferenceRoutes(services.session, services.preferenceService)
                courseConfigurationRoutes(
                    services.courseAuthorizer,
                    services.session,
                    services.courseSettings,
                    services.courseRefreshJobs,
                )
                courseDiscoveryRoutes(services.session, services.courseSettings)
                route("/courses/{courseId}") {
                    courseRoutes(services.courseAuthorizer, services.courseService)
                    feedbackRoutes(services.courseAuthorizer, services.feedback)
                    codeQuestionRoutes(services.courseAuthorizer, services.codeQuestions)
                    rubricRoutes(services.courseAuthorizer, services.grading)
                    studentAssessmentRoutes(services.courseAuthorizer, services.grading)
                    studentSubmissionRoutes(services.courseAuthorizer, services.submissionContent)
                    gradingOverviewRoutes(services.courseAuthorizer, services.grading)
                    route("/grading/{exerciseId}") {
                        gradingExerciseRoutes(services.courseAuthorizer, services.grading)
                        submissionRoutes(services.courseAuthorizer, services.submissionContent)
                    }
                }
            }
    }
}
