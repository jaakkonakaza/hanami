package fi.aalto.cs.hanami.feedback

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.parseRevision
import fi.aalto.cs.hanami.http.receiveJsonText
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.http.studentIdParameter
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.*
import io.ktor.openapi.jsonSchema
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi

private fun ApplicationCall.documentIdOrNull(): String? = parameters["documentId"]?.takeIf(HanamiIds::isValid)

private val preconditionRequired = HttpStatusCode(428, "Precondition Required")

internal fun Route.feedbackRoutes(
    authorizer: CourseAuthorizer,
    feedback: FeedbackService,
) {
    feedbackQueryRoutes(authorizer, feedback)
    feedbackDocumentRoutes(authorizer, feedback)
    feedbackEmailRoute(authorizer, feedback)
    studentFeedbackRoutes(authorizer, feedback)
}

@OptIn(ExperimentalKtorApi::class)
private fun Route.feedbackQueryRoutes(
    authorizer: CourseAuthorizer,
    feedback: FeedbackService,
) {
    get("/documents") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val query = call.request.queryParameters
        val allowedQueryParameters =
            setOf("studentId", "hasContent", "sort", "direction", "limit", "cursor")
        validateInput(query.names().all(allowedQueryParameters::contains)) {
            "unsupported document query parameter"
        }
        allowedQueryParameters.forEach { name ->
            validateInput(query.getAll(name).orEmpty().size <= 1) {
                "document query parameters must not be repeated"
            }
        }
        val studentId =
            query["studentId"]?.let { value ->
                val parsed = value.toLongOrNull()
                validateInput(parsed?.isJavaScriptSafePositiveInteger() == true) { "invalid student id" }
                parsed
            }
        val hasContent =
            query["hasContent"]?.let { value ->
                validateInput(value == "true" || value == "false") { "invalid hasContent filter" }
                value.toBooleanStrict()
            }
        val sort =
            when (query["sort"]) {
                null, "modified" -> {
                    StaffDocumentSort.MODIFIED
                }

                "title" -> {
                    StaffDocumentSort.TITLE
                }

                "comments" -> {
                    StaffDocumentSort.COMMENTS
                }

                else -> {
                    validateInput(false) { "invalid document sort" }
                    error("unreachable")
                }
            }
        val direction =
            when (query["direction"]) {
                null, "desc" -> {
                    StaffDocumentDirection.DESC
                }

                "asc" -> {
                    StaffDocumentDirection.ASC
                }

                else -> {
                    validateInput(false) { "invalid document direction" }
                    error("unreachable")
                }
            }
        val rawLimit = query["limit"]
        val limit = rawLimit?.toIntOrNull() ?: DEFAULT_STAFF_DOCUMENT_PAGE_SIZE
        validateInput(rawLimit == null || rawLimit.toIntOrNull() != null) {
            "invalid document limit"
        }
        validateInput(limit in 1..MAX_STAFF_DOCUMENT_PAGE_SIZE) {
            "document limit must be between 1 and $MAX_STAFF_DOCUMENT_PAGE_SIZE"
        }
        call.respond(
            feedback.listDocuments(
                request = request,
                options =
                    StaffDocumentListOptions(
                        studentId = studentId,
                        hasContent = hasContent,
                        sort = sort,
                        direction = direction,
                        limit = limit,
                        cursor = query["cursor"],
                    ),
            ),
        )
    }.describe {
        parameters {
            query("studentId") {
                required = false
                schema = jsonSchema<Long>()
            }
            query("hasContent") {
                required = false
                schema = jsonSchema<Boolean>()
            }
            query("sort") {
                required = false
                schema = jsonSchema<StaffDocumentSort>()
            }
            query("direction") {
                required = false
                schema = jsonSchema<StaffDocumentDirection>()
            }
            query("limit") {
                required = false
                schema = jsonSchema<Int>()
            }
            query("cursor") {
                required = false
                schema = jsonSchema<String>()
            }
        }
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Bounded staff document page"
                schema = jsonSchema<StaffDocumentPage>()
            }
        }
    }

    get("/staff") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        call.respond(feedback.staff(request))
    }

    @OptIn(ExperimentalKtorApi::class)
    get("/documents/{documentId}") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val documentId =
            call.documentIdOrNull()
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        val visible =
            feedback.findVisibleStaff(request.entry.id, documentId, request.identity)
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
        call.respond(visible.toStaffDocumentResponse())
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                description = "Feedback document returned to staff"
                schema = jsonSchema<StaffDocumentResponse>()
            }
        }
    }
}

private fun Route.feedbackDocumentRoutes(
    authorizer: CourseAuthorizer,
    feedback: FeedbackService,
) {
    route("/students/{studentId}/documents") {
        @OptIn(ExperimentalKtorApi::class)
        post {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val studentId = call.studentIdParameter()
            when (val result = feedback.create(request, studentId, call.receiveJsonText())) {
                is CreateDocumentOutcome.Created -> {
                    call.respond(CreatedDocument(result.record.id, result.record.updatedAtMillis))
                }

                is CreateDocumentOutcome.Invalid -> {
                    call.respondSafeError(HttpStatusCode.BadRequest, "invalid_document", result.detail)
                }

                CreateDocumentOutcome.StudentMissing -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found")
                }

                CreateDocumentOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }
            }
        }.describe {
            requestBody {
                required = true
                schema = jsonSchema<StoredDocumentDraft>()
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        get("/{documentId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val studentId = call.studentIdParameter()
            val documentId =
                call.documentIdOrNull()
                    ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            val record = feedback.findOwned(request.entry.id, studentId, documentId, request.identity)
            if (record == null) {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            } else {
                call.respondText(record.content, ContentType.Application.Json)
            }
        }.describe {
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Stored feedback document"
                    schema = jsonSchema<StoredDocumentContract>()
                }
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        put("/{documentId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val studentId = call.studentIdParameter()
            val documentId =
                call.documentIdOrNull()
                    ?: return@put call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            val expectedUpdatedAtMillis =
                call.documentRevisionOrNull()
                    ?: return@put call.respondSafeError(preconditionRequired, "revision_required")
            when (
                val result =
                    feedback.update(
                        request,
                        studentId,
                        documentId,
                        call.receiveJsonText(),
                        expectedUpdatedAtMillis,
                    )
            ) {
                is UpdateDocumentOutcome.Updated -> {
                    call.response.header(HttpHeaders.ETag, "\"${result.revision}\"")
                    call.respond(HttpStatusCode.NoContent)
                }

                is UpdateDocumentOutcome.Invalid -> {
                    call.respondSafeError(HttpStatusCode.BadRequest, "invalid_document", result.detail)
                }

                UpdateDocumentOutcome.Missing -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found")
                }

                UpdateDocumentOutcome.RevisionConflict -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "revision_conflict")
                }

                UpdateDocumentOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
                }
            }
        }.describe {
            parameters {
                header(HttpHeaders.IfMatch) {
                    required = true
                    schema = jsonSchema<String>()
                }
            }
            requestBody {
                required = true
                schema = jsonSchema<StoredDocumentDraft>()
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        delete("/{documentId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val studentId = call.studentIdParameter()
            val documentId =
                call.documentIdOrNull()
                    ?: return@delete call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            val expectedUpdatedAtMillis =
                call.documentRevisionOrNull()
                    ?: return@delete call.respondSafeError(preconditionRequired, "revision_required")
            when (feedback.delete(request, studentId, documentId, expectedUpdatedAtMillis)) {
                DeleteDocumentOutcome.Deleted -> {
                    call.respond(HttpStatusCode.NoContent)
                }

                DeleteDocumentOutcome.Missing -> {
                    call.respondSafeError(HttpStatusCode.NotFound, "not_found")
                }

                DeleteDocumentOutcome.RevisionConflict -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "revision_conflict")
                }

                DeleteDocumentOutcome.StaleCourse -> {
                    call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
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

private fun ApplicationCall.documentRevisionOrNull(): Long? = parseRevision(this)?.takeIf { it in 0..JAVASCRIPT_MAX_SAFE_INTEGER }

private fun Route.feedbackEmailRoute(
    authorizer: CourseAuthorizer,
    feedback: FeedbackService,
) {
    post("/students/{studentId}/email") {
        val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
        val studentId = call.studentIdParameter()
        val body = call.receive<SendEmailBody>()
        when (
            val result =
                feedback.sendFeedback(
                    request,
                    SendFeedbackCommand(
                        studentId,
                        body.documentId,
                        body.expectedUpdatedAtMillis,
                        body.subject,
                        body.html,
                    ),
                )
        ) {
            is SendFeedbackOutcome.Sent -> {
                val sent = result.email
                call.respond(EmailResult(sent = true, sent.recipients, sent.updatedAtMillis))
            }

            SendFeedbackOutcome.SenderEmailMissing -> {
                call.respondSafeError(HttpStatusCode.BadGateway, "sender_email_missing")
            }

            SendFeedbackOutcome.StudentEmailMissing -> {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found", "student email")
            }

            SendFeedbackOutcome.DocumentMissing -> {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found", "document")
            }

            SendFeedbackOutcome.RevisionConflict -> {
                call.respondSafeError(HttpStatusCode.Conflict, "revision_conflict")
            }

            SendFeedbackOutcome.StaleCourse -> {
                call.respondSafeError(HttpStatusCode.Conflict, "stale_course")
            }
        }
    }
}

private fun Route.studentFeedbackRoutes(
    authorizer: CourseAuthorizer,
    feedback: FeedbackService,
) {
    route("/my") {
        @OptIn(ExperimentalKtorApi::class)
        get("/documents") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            call.respond(
                feedback.sharedDocuments(
                    request.entry.id,
                    request.identity.userId,
                    call.request.queryParameters["cursor"],
                ),
            )
        }.describe {
            parameters {
                query("cursor") {
                    required = false
                    schema = jsonSchema<String>()
                }
            }
        }

        @OptIn(ExperimentalKtorApi::class)
        get("/documents/{documentId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val documentId =
                call.documentIdOrNull()
                    ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            val document =
                feedback.findSharedForStudent(request.entry.id, request.identity.userId, documentId)
                    ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            call.respond(document.toStudentDocumentResponse())
        }.describe {
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Feedback document visible to the student"
                    schema = jsonSchema<StudentDocumentResponse>()
                }
            }
        }
    }
}
