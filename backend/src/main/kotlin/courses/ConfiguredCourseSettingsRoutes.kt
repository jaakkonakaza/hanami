package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.parseRevision
import fi.aalto.cs.hanami.http.requireRole
import fi.aalto.cs.hanami.http.respondSafeError
import io.ktor.http.*
import io.ktor.openapi.jsonSchema
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.callid.callId
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.routing.openapi.describe
import io.ktor.utils.io.ExperimentalKtorApi
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal fun Route.configuredCourseSettingsRoutes(
    authorizer: CourseAuthorizer,
    settings: CourseSettingsService,
    refreshJobs: CourseRefreshJobs,
) {
    route("/courses/{courseId}/settings") {
        @OptIn(ExperimentalKtorApi::class)
        get {
            val courseId = call.courseIdParameter()
            val request = call.authorizeCourse(authorizer, courseId, Role.TEACHER)
            val entry = request.entry
            val acceptsCsv = call.request.acceptItems().any { it.value.equals("text/csv", ignoreCase = true) }
            if (!acceptsCsv) {
                call.respondVersioned(entry)
            } else {
                call.response.header(HttpHeaders.ETag, "\"${entry.revision}\"")
                call.respondText(settings.exportGradersCsv(request), COURSE_SETTINGS_CSV)
            }
        }.describe {
            responses {
                response(HttpStatusCode.OK.value) {
                    description = "Course settings"
                    ContentType.Application.Json {
                        schema = jsonSchema<VersionedCourseConfiguration>()
                    }
                    COURSE_SETTINGS_CSV {
                        schema = jsonSchema<String>()
                    }
                    headers {
                        header(HttpHeaders.ETag) {
                            required = true
                            schema = jsonSchema<String>()
                        }
                    }
                }
            }
        }

        patch {
            val courseId = call.courseIdParameter()
            val request = call.authorizeCourse(authorizer, courseId, Role.TEACHER)
            val document = call.receive<VersionedCourseConfiguration>()
            call.respondVersioned(settings.updateSettings(request, document))
        }

        @OptIn(ExperimentalKtorApi::class)
        delete {
            val courseId = call.courseIdParameter()
            call.requireRole(authorizer, courseId, Role.TEACHER)
            val revision =
                parseRevision(call)
                    ?: return@delete call.respondSafeError(HttpStatusCode.BadRequest, "revision_required")
            val deleted = settings.delete(courseId, revision)
            if (deleted) {
                call.respond(HttpStatusCode.NoContent)
            } else {
                call.respondSafeError(HttpStatusCode.Conflict, "revision_conflict")
            }
        }.describe {
            parameters {
                header(HttpHeaders.IfMatch) {
                    required = true
                    schema = jsonSchema<String>()
                }
            }
        }

        courseRefreshRoutes(authorizer, settings, refreshJobs)

        @OptIn(ExperimentalKtorApi::class)
        post("/import") {
            val courseId = call.courseIdParameter()
            val request = call.authorizeCourse(authorizer, courseId, Role.TEACHER)
            if (call.request
                    .contentType()
                    .withoutParameters()
                    .match(COURSE_SETTINGS_CSV)
            ) {
                val expectedRevision =
                    parseRevision(call)
                        ?: return@post call.respondSafeError(HttpStatusCode.BadRequest, "revision_required")
                val rows = parseSemicolonCsv(call.receiveText())
                if (rows.firstOrNull() != listOf("email", "languages", "feedbackTags", "gradingTags")) {
                    return@post call.respondSafeError(
                        HttpStatusCode.BadRequest,
                        "invalid_csv",
                        "CSV header must be email;languages;feedbackTags;gradingTags",
                    )
                }
                val replaced = settings.importGraders(request, expectedRevision, rows.drop(1))
                call.respondVersioned(replaced)
            } else {
                call.respondSafeError(HttpStatusCode.UnsupportedMediaType, "unsupported_media_type")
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
                COURSE_SETTINGS_CSV {
                    schema = jsonSchema<String>()
                }
            }
        }
    }
}

private fun Route.courseRefreshRoutes(
    authorizer: CourseAuthorizer,
    settings: CourseSettingsService,
    refreshJobs: CourseRefreshJobs,
) {
    post("/refresh") {
        val courseId = call.courseIdParameter()
        val request = call.authorizeCourse(authorizer, courseId, Role.TEACHER)
        val body = call.receive<RevisionBody>()
        val job =
            refreshJobs.start(courseId, "tags", call.callId) { phase ->
                phase("fetching-course")
                phase("fetching-tags")
                settings.refreshFromUpstream(request, body.revision)
            }
        call.response.header(HttpHeaders.Location, "/internal/frontend/courses/$courseId/settings/refresh-jobs/${job.id}")
        call.respond(HttpStatusCode.Accepted, job)
    }

    post("/templates/refresh") {
        val courseId = call.courseIdParameter()
        call.requireRole(authorizer, courseId, Role.TEACHER)
        val job =
            refreshJobs.start(courseId, "templates", call.callId) { phase ->
                phase("fetching-course")
                phase("fetching-catalog")
                settings.refreshTemplates(courseId)
            }
        call.response.header(HttpHeaders.Location, "/internal/frontend/courses/$courseId/settings/refresh-jobs/${job.id}")
        call.respond(HttpStatusCode.Accepted, job)
    }

    get("/refresh-jobs/{jobId}") {
        val courseId = call.courseIdParameter()
        call.requireRole(authorizer, courseId, Role.TEACHER)
        val job =
            refreshJobs.find(courseId, call.parameters["jobId"].orEmpty())
                ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "refresh_interrupted")
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respond(job)
    }

    refreshJobEvents(authorizer, refreshJobs)
}

@OptIn(ExperimentalKtorApi::class)
private fun Route.refreshJobEvents(
    authorizer: CourseAuthorizer,
    refreshJobs: CourseRefreshJobs,
) {
    get("/refresh-jobs/{jobId}/events") {
        val courseId = call.courseIdParameter()
        call.requireRole(authorizer, courseId, Role.TEACHER)
        val jobId = call.parameters["jobId"].orEmpty()
        if (refreshJobs.find(courseId, jobId) == null) {
            return@get call.respondSafeError(HttpStatusCode.NotFound, "refresh_interrupted")
        }
        call.response.header(HttpHeaders.CacheControl, "no-store")
        call.respondTextWriter(contentType = ContentType.Text.EventStream) {
            var eventIndex = 0
            var heartbeatAt = System.currentTimeMillis()
            while (true) {
                val events = refreshJobs.eventsSince(courseId, jobId, eventIndex) ?: break
                for (event in events) {
                    write("event: ${event.phase}\n")
                    write("data: ${Json.encodeToString(event)}\n\n")
                    flush()
                    eventIndex += 1
                    heartbeatAt = System.currentTimeMillis()
                    if (event.phase == "completed" || event.phase == "failed") return@respondTextWriter
                }
                if (System.currentTimeMillis() - heartbeatAt >= 15_000) {
                    write(": keepalive\n\n")
                    flush()
                    heartbeatAt = System.currentTimeMillis()
                }
                delay(100)
            }
        }
    }.describe {
        responses {
            response(HttpStatusCode.OK.value) {
                ContentType.Text.EventStream { schema = jsonSchema<String>() }
            }
        }
    }
}

private suspend fun ApplicationCall.respondVersioned(entry: CourseEntry) {
    response.header(HttpHeaders.ETag, "\"${entry.revision}\"")
    respond(entry.versioned())
}
