package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.exerciseIdParameter
import fi.aalto.cs.hanami.http.parseStrongNumericEtag
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.validation.InputValidationException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.openapi.jsonSchema
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.openapi.describe
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.ExperimentalKtorApi

internal fun Route.rubricRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    @OptIn(ExperimentalKtorApi::class)
    get("/rubric-exercises") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val languages =
            call.request.queryParameters.getAll("lang")
                ?: throw InputValidationException("lang is required")
        if (languages.size != 1) throw InputValidationException("lang must be provided exactly once")
        val lang = request.entry.clampLang(languages.single())
        call.respond(grading.rubricExerciseCatalog(request, lang))
    }.describe {
        parameters {
            query("lang") {
                required = true
                schema = jsonSchema<String>()
            }
        }
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Course exercises with their rubric summaries"
                schema = jsonSchema<RubricExerciseCatalog>()
            }
        }
    }
    route("/rubrics/{exerciseId}") {
        @OptIn(ExperimentalKtorApi::class)
        get {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val resource = grading.rubric(request, call.exerciseIdParameter())
            if (resource == null) {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            } else {
                call.response.header(HttpHeaders.ETag, "\"${resource.revision}\"")
                call.respond(resource.rubric)
            }
        }.describe {
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Rubric"
                    schema = jsonSchema<Rubric>()
                    headers {
                        header(HttpHeaders.ETag) {
                            required = true
                            schema = jsonSchema<String>()
                        }
                    }
                }
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        put {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
            val expectedRevision =
                when (val precondition = call.rubricWritePrecondition()) {
                    is RubricWritePrecondition.Valid -> {
                        precondition.revision
                    }

                    RubricWritePrecondition.Missing -> {
                        return@put call.respondSafeError(preconditionRequired, "precondition_required")
                    }

                    RubricWritePrecondition.Invalid -> {
                        return@put call.respondSafeError(HttpStatusCode.PreconditionFailed, "precondition_failed")
                    }
                }
            val rubric = call.receive<Rubric>()
            val outcome =
                try {
                    grading.putRubric(request, call.exerciseIdParameter(), rubric, expectedRevision)
                } catch (error: InputValidationException) {
                    return@put call.respondSafeError(
                        HttpStatusCode.BadRequest,
                        "invalid_rubric",
                        error.message,
                    )
                }
            when (outcome) {
                is RubricWriteOutcome.Saved -> {
                    call.response.header(HttpHeaders.ETag, "\"${outcome.revision}\"")
                    call.respond(HttpStatusCode.NoContent)
                }

                RubricWriteOutcome.PreconditionFailed -> {
                    call.respondSafeError(HttpStatusCode.PreconditionFailed, "precondition_failed")
                }

                RubricWriteOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }

                RubricWriteOutcome.PublicationInProgress -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "rubric_publication_in_progress")
                }
            }
        }.describe {
            parameters {
                header(HttpHeaders.IfMatch) {
                    required = false
                    schema = jsonSchema<String>()
                }
                header(HttpHeaders.IfNoneMatch) {
                    required = false
                    schema = jsonSchema<String>()
                }
            }
            requestBody {
                required = true
                schema = jsonSchema<Rubric>()
            }
            responses {
                response(HttpStatusCode.NoContent.value) {
                    description = "Rubric saved"
                    headers {
                        header(HttpHeaders.ETag) {
                            required = true
                            schema = jsonSchema<String>()
                        }
                    }
                }
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        delete {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.TEACHER)
            val ifMatch =
                call.request.headers[HttpHeaders.IfMatch]
                    ?: return@delete call.respondSafeError(preconditionRequired, "precondition_required")
            val expectedRevision =
                parseStrongNumericEtag(ifMatch)
                    ?: return@delete call.respondSafeError(HttpStatusCode.PreconditionFailed, "precondition_failed")
            when (grading.deleteRubric(request, call.exerciseIdParameter(), expectedRevision)) {
                RubricDeleteOutcome.Deleted -> {
                    call.respond(HttpStatusCode.NoContent)
                }

                RubricDeleteOutcome.PreconditionFailed -> {
                    call.respondSafeError(HttpStatusCode.PreconditionFailed, "precondition_failed")
                }

                RubricDeleteOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }

                RubricDeleteOutcome.PublicationInProgress -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "rubric_publication_in_progress")
                }
            }
        }.describe {
            parameters {
                header(HttpHeaders.IfMatch) {
                    required = true
                    schema = jsonSchema<String>()
                }
            }
        }
    }
}

private sealed interface RubricWritePrecondition {
    data class Valid(
        val revision: Long?,
    ) : RubricWritePrecondition

    data object Missing : RubricWritePrecondition

    data object Invalid : RubricWritePrecondition
}

private fun io.ktor.server.application.ApplicationCall.rubricWritePrecondition(): RubricWritePrecondition {
    val ifMatch = request.headers[HttpHeaders.IfMatch]
    val ifNoneMatch = request.headers[HttpHeaders.IfNoneMatch]
    if (ifMatch == null && ifNoneMatch == null) return RubricWritePrecondition.Missing
    if (ifMatch != null && ifNoneMatch != null) return RubricWritePrecondition.Invalid
    if (ifNoneMatch != null) {
        return if (ifNoneMatch.trim() == "*") RubricWritePrecondition.Valid(null) else RubricWritePrecondition.Invalid
    }
    return parseStrongNumericEtag(ifMatch)?.let(RubricWritePrecondition::Valid) ?: RubricWritePrecondition.Invalid
}

private val preconditionRequired = HttpStatusCode(428, "Precondition Required")
