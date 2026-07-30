package fi.aalto.cs.hanami.codequestions

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.http.CourseAuthorizer
import fi.aalto.cs.hanami.http.authorizeCourse
import fi.aalto.cs.hanami.http.courseIdParameter
import fi.aalto.cs.hanami.http.parseRevision
import fi.aalto.cs.hanami.http.respondSafeError
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.validateInput
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

private val preconditionRequired = HttpStatusCode(428, "Precondition Required")

internal fun Route.codeQuestionRoutes(
    authorizer: CourseAuthorizer,
    service: CodeQuestionService,
) {
    route("/code-questions") {
        post {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val command = call.receiveCreateCommand()
            val created = service.create(request, command)
            call.respond(HttpStatusCode.Created, created)
        }

        get("/mine") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            call.respond(service.listMine(request))
        }

        get {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.ASSISTANT)
            val cursor = call.request.queryParameters["cursor"]
            val search =
                call.request.queryParameters["search"]
                    .orEmpty()
                    .trim()
            validateInput(search.length <= CodeQuestionLimits.MAX_SEARCH_CHARS) {
                "search must not exceed ${CodeQuestionLimits.MAX_SEARCH_CHARS} characters"
            }
            val limit =
                call.request.queryParameters["limit"]?.let {
                    it.toIntOrNull() ?: throw InputValidationException("invalid limit")
                } ?: 50
            val sort =
                CodeQuestionSort(
                    key =
                        call.request.queryParameters["sort"]
                            ?.uppercase()
                            ?.let {
                                runCatching { CodeQuestionSortKey.valueOf(it) }.getOrNull()
                                    ?: throw InputValidationException("invalid sort")
                            }
                            ?: CodeQuestionSortKey.EXPIRES,
                    direction =
                        call.request.queryParameters["direction"]
                            ?.uppercase()
                            ?.let {
                                runCatching { CodeQuestionSortDirection.valueOf(it) }.getOrNull()
                                    ?: throw InputValidationException("invalid direction")
                            }
                            ?: CodeQuestionSortDirection.ASC,
                )
            call.respond(service.listCourse(request, cursor, limit, sort, search))
        }

        get("/{requestId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val requestId = call.codeQuestionId("requestId")
            val detail =
                service.detail(request, requestId)
                    ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            call.response.header(HttpHeaders.ETag, "\"${detail.summary.updatedAtMillis}\"")
            call.respond(detail)
        }

        get("/{requestId}/files/{fileId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val requestId = call.codeQuestionId("requestId")
            val fileId = call.codeQuestionId("fileId")
            val file =
                service.file(request, requestId, fileId)
                    ?: return@get call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            call.respond(file)
        }

        post("/{requestId}/files") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val requestId = call.codeQuestionId("requestId")
            val expectedRevision =
                parseRevision(call)
                    ?: return@post call.respondSafeError(
                        preconditionRequired,
                        "revision_required",
                    )
            val changed =
                service.addFiles(
                    request,
                    requestId,
                    expectedRevision,
                    call.receiveCodeQuestionMultipart().files,
                )
            if (changed == null) {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            } else {
                call.response.header(HttpHeaders.ETag, "\"${changed.updatedAtMillis}\"")
                call.respond(HttpStatusCode.OK, changed)
            }
        }

        delete("/{requestId}/files/{fileId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val requestId = call.codeQuestionId("requestId")
            val fileId = call.codeQuestionId("fileId")
            val expectedRevision =
                parseRevision(call)
                    ?: return@delete call.respondSafeError(
                        preconditionRequired,
                        "revision_required",
                    )
            val changed = service.deleteFile(request, requestId, fileId, expectedRevision)
            if (changed == null) {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            } else {
                call.response.header(HttpHeaders.ETag, "\"${changed.updatedAtMillis}\"")
                call.respond(HttpStatusCode.OK, changed)
            }
        }

        put("/{requestId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val requestId = call.codeQuestionId("requestId")
            val expectedRevision =
                parseRevision(call)
                    ?: return@put call.respondSafeError(
                        preconditionRequired,
                        "revision_required",
                    )
            val revision =
                service.update(
                    request,
                    requestId,
                    expectedRevision,
                    call.receive<UpdateCodeQuestionRequest>(),
                )
            if (revision == null) {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            } else {
                call.response.header(HttpHeaders.ETag, "\"$revision\"")
                call.respond(HttpStatusCode.NoContent)
            }
        }

        delete("/{requestId}") {
            val request = call.authorizeCourse(authorizer, call.courseIdParameter(), Role.STUDENT)
            val requestId = call.codeQuestionId("requestId")
            val expectedRevision =
                parseRevision(call)
                    ?: return@delete call.respondSafeError(
                        preconditionRequired,
                        "revision_required",
                    )
            if (service.delete(request, requestId, expectedRevision)) {
                call.respond(HttpStatusCode.NoContent)
            } else {
                call.respondSafeError(HttpStatusCode.NotFound, "not_found")
            }
        }
    }
}

private suspend fun ApplicationCall.receiveCreateCommand(): CreateCodeQuestionCommand {
    val multipart = receiveCodeQuestionMultipart()
    return CreateCodeQuestionCommand(
        title = multipart.title ?: throw InputValidationException("title is required"),
        retentionDays = multipart.retentionDays ?: throw InputValidationException("retentionDays is required"),
        files = multipart.files,
    )
}

private data class CodeQuestionMultipart(
    val title: String?,
    val retentionDays: Int?,
    val files: List<UploadedCodeQuestionFile>,
)

private suspend fun ApplicationCall.receiveCodeQuestionMultipart(): CodeQuestionMultipart {
    val contentType = request.headers["Content-Type"]?.let(ContentType::parse)
    if (contentType?.withoutParameters() != ContentType.MultiPart.FormData) {
        throw InputValidationException("code-question uploads require multipart/form-data")
    }
    var title: String? = null
    var retentionDays: Int? = null
    var totalBytes = 0L
    val files = mutableListOf<UploadedCodeQuestionFile>()
    receiveMultipart().forEachPart { part ->
        try {
            when (part) {
                is PartData.FormItem -> {
                    when (part.name) {
                        "title" -> title = part.value
                        "retentionDays" -> retentionDays = part.value.toIntOrNull()
                    }
                }

                is PartData.FileItem -> {
                    if (part.name != "files") return@forEachPart
                    if (files.size >= CodeQuestionLimits.MAX_FILES_PER_REQUEST) {
                        throw InputValidationException("too many files")
                    }
                    val path = normalizePath(part.originalFileName)
                    val bytes =
                        part.provider().readRemaining((CodeQuestionLimits.MAX_FILE_BYTES + 1).toLong()).readByteArray()
                    if (bytes.size > CodeQuestionLimits.MAX_FILE_BYTES) {
                        throw InputValidationException("$path exceeds the per-file limit")
                    }
                    totalBytes += bytes.size
                    if (totalBytes > CodeQuestionLimits.MAX_ACTIVE_BYTES_PER_STUDENT) {
                        throw InputValidationException("uploaded files exceed the active content quota")
                    }
                    val content = strictUtf8(bytes, path)
                    val lineLengths = codeQuestionLineLengths(content)
                    if (lineLengths.size > CodeQuestionLimits.MAX_LINES_PER_FILE) {
                        throw InputValidationException("$path has too many lines")
                    }
                    if (lineLengths.any { it > CodeQuestionLimits.MAX_LINE_CHARS }) {
                        throw InputValidationException("$path contains an excessively long line")
                    }
                    files +=
                        UploadedCodeQuestionFile(
                            path = path,
                            content = content,
                            byteSize = bytes.size,
                            lineLengths = lineLengths,
                        )
                }

                else -> {}
            }
        } finally {
            part.release()
        }
    }
    validateUploadedFileSet(files)
    return CodeQuestionMultipart(title, retentionDays, files)
}

private fun validateUploadedFileSet(files: List<UploadedCodeQuestionFile>) {
    if (files.isEmpty()) throw InputValidationException("files are required")
    if (files.map { it.path }.toSet().size != files.size) {
        throw InputValidationException("file paths must be unique")
    }
}

private fun normalizePath(value: String?): String {
    val normalized =
        value
            ?.replace('\\', '/')
            ?.trim('/')
            ?.takeIf { it.isNotBlank() }
            ?: throw InputValidationException("file name is required")
    val parts = normalized.split('/')
    if (
        normalized.length > CodeQuestionLimits.MAX_PATH_CHARS ||
        parts.any { it.isBlank() || it == "." || it == ".." || it.any(::isUnsafeInlineTextCharacter) }
    ) {
        throw InputValidationException("invalid file path")
    }
    return parts.joinToString("/")
}

private fun strictUtf8(
    bytes: ByteArray,
    path: String,
): String {
    val content =
        runCatching {
            StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrElse { throw InputValidationException("$path is not valid UTF-8") }
    if ('\u0000' in content) throw InputValidationException("$path contains NUL bytes")
    if (content.any(::isUnsafeMultilineTextCharacter)) {
        throw InputValidationException("$path contains unsupported control characters")
    }
    return content
}

private fun ApplicationCall.codeQuestionId(name: String): String =
    parameters[name]?.takeIf(HanamiIds::isValid)
        ?: throw InputValidationException("invalid code-question id")
