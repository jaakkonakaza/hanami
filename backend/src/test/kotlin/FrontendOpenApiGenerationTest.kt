package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.codequestions.CodeQuestionLimits
import fi.aalto.cs.hanami.content.MAX_FEEDBACK_HTML_LENGTH
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_QUERY_CHARS
import fi.aalto.cs.hanami.courses.MAX_STUDENT_SEARCH_TAGS
import fi.aalto.cs.hanami.grading.MAX_GRADING_OVERVIEW_EXERCISES
import fi.aalto.cs.hanami.grading.MAX_GRADING_OVERVIEW_WORKLOADS
import fi.aalto.cs.hanami.grading.MAX_GRADING_PAGE_SIZE
import fi.aalto.cs.hanami.grading.MAX_GRADING_QUERY_ENTRIES
import fi.aalto.cs.hanami.http.FRONTEND_SERVICE_HEADER
import fi.aalto.cs.hanami.ids.HanamiIds
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.swagger.v3.parser.OpenAPIV3Parser
import io.swagger.v3.parser.core.models.ParseOptions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FrontendOpenApiGenerationTest {
    @Test
    fun `frontend specification is valid and scoped`() =
        testApplication {
            application { mainModule(testServices()) }

            val response =
                client.get("/internal/frontend/openapi.json") {
                    header(FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
                }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.bodyAsText()
            val document = Json.parseToJsonElement(body).jsonObject
            val paths = document.getValue("paths").jsonObject.keys
            assertTrue(paths.isNotEmpty())
            assertTrue(paths.all { it.startsWith("/internal/frontend") })
            val operations = document.getValue("paths").jsonObject
            validateSemantics(body)
            assertEquals(EXPECTED_OPERATIONS, operationInventory(operations))
            validateOperations(operations)
            assertTrue(
                operations.values
                    .flatMap { it.jsonObject.values }
                    .filterIsInstance<JsonObject>()
                    .all {
                        it
                            .getValue("summary")
                            .jsonPrimitive.content
                            .isNotBlank()
                    },
            )
            val protectedSecurity =
                operations
                    .getValue("/internal/frontend/session")
                    .jsonObject
                    .getValue("get")
                    .jsonObject
                    .getValue("security")
                    .jsonArray
            assertEquals(1, protectedSecurity.size)
            assertEquals(setOf("frontendService", "frontendSession"), protectedSecurity.single().jsonObject.keys)
            val inferredHeaders =
                operations.values
                    .flatMap { it.jsonObject.values }
                    .filterIsInstance<JsonObject>()
                    .flatMap { it["parameters"]?.jsonArray.orEmpty() }
                    .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.content }
            assertTrue("Authorization" !in inferredHeaders)
            assertTrue("Content-Type" !in inferredHeaders)
            assertTrue(FRONTEND_SERVICE_HEADER !in inferredHeaders)
            val rubricCatalogLanguage =
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/rubric-exercises",
                    "get",
                ).getValue("parameters")
                    .jsonArray
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "lang" }
                    .jsonObject
            assertTrue(rubricCatalogLanguage.getValue("required").jsonPrimitive.boolean)
            assertTrue(
                "JsonElement" !in
                    document
                        .getValue("components")
                        .jsonObject
                        .getValue("schemas")
                        .jsonObject,
            )
            assertTrue("#/components/schemas/JsonElement" !in body)
            val versionedCourseConfiguration =
                document
                    .getValue("components")
                    .jsonObject
                    .getValue("schemas")
                    .jsonObject
                    .getValue("VersionedCourseConfiguration")
                    .jsonObject
            assertTrue(
                versionedCourseConfiguration
                    .getValue("required")
                    .jsonArray
                    .mapTo(mutableSetOf()) { it.jsonPrimitive.content }
                    .containsAll(setOf("courseConfigUrl", "ltiLoginUrl")),
            )
            val feedbackHtml =
                document
                    .getValue("components")
                    .jsonObject
                    .getValue("schemas")
                    .jsonObject
                    .getValue("FeedbackHtmlBody")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
                    .getValue("feedbackHtml")
                    .jsonObject
            assertEquals(MAX_FEEDBACK_HTML_LENGTH, feedbackHtml.getValue("maxLength").jsonPrimitive.int)
            assertJsonRequestReference(
                operations,
                "/internal/frontend/course-configurations",
                "post",
                "CourseConfigurationCreateBody",
            )
            assertJsonRequestReference(
                operations,
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents",
                "post",
                "StoredDocumentDraft",
            )
            assertJsonRequestReference(
                operations,
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents/{documentId}",
                "put",
                "StoredDocumentDraft",
            )
            assertJsonRequestReference(
                operations,
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}",
                "put",
                "AssessmentPutBody",
            )
            assertJsonRequestReference(
                operations,
                "/internal/frontend/preferences",
                "patch",
                "UserPreferencesPatch",
            )
            assertJsonRequestReference(
                operations,
                "/internal/frontend/lti/nonces",
                "post",
                "ConsumeLtiNonceRequest",
            )
            val codeQuestionUpload =
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/code-questions",
                    "post",
                ).getValue("requestBody")
                    .jsonObject
                    .getValue("content")
                    .jsonObject
                    .getValue("multipart/form-data")
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
            assertEquals(
                "Create a code question",
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/code-questions",
                    "post",
                ).getValue("summary")
                    .jsonPrimitive
                    .content,
            )
            assertEquals(
                "List the current student's code questions",
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/code-questions/mine",
                    "get",
                ).getValue("summary")
                    .jsonPrimitive
                    .content,
            )
            assertEquals(
                setOf("title", "retentionDays", "files"),
                codeQuestionUpload
                    .getValue("required")
                    .jsonArray
                    .mapTo(mutableSetOf()) { it.jsonPrimitive.content },
            )
            val codeQuestionFileUpload =
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files",
                    "post",
                ).getValue("requestBody")
                    .jsonObject
                    .getValue("content")
                    .jsonObject
                    .getValue("multipart/form-data")
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
            assertEquals(
                setOf("files"),
                codeQuestionFileUpload
                    .getValue("required")
                    .jsonArray
                    .mapTo(mutableSetOf()) { it.jsonPrimitive.content },
            )
            listOf(
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}" to "put",
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files" to "post",
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files/{fileId}" to "delete",
            ).forEach { (path, method) ->
                val revision =
                    operation(operations, path, method)
                        .getValue("parameters")
                        .jsonArray
                        .single { it.jsonObject["name"]?.jsonPrimitive?.content == "If-Match" }
                        .jsonObject
                assertTrue(revision.getValue("required").jsonPrimitive.boolean)
            }
            val schemas =
                document
                    .getValue("components")
                    .jsonObject
                    .getValue("schemas")
                    .jsonObject
            listOf(
                "AssignmentOverviewEntry",
                "AssignmentOverviewPage",
                "GradingQueueEntry",
                "GradingQueueEntry.Member",
                "GradingQueue",
                "StaffDocumentSummary",
                "StaffDocumentStudent",
            ).forEach { assertAllPropertiesRequired(schemas, it) }
            val gradingQueueEntryProperties =
                schemas
                    .getValue("GradingQueueEntry")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
            assertEquals(
                JAVASCRIPT_MAX_SAFE_INTEGER,
                gradingQueueEntryProperties
                    .getValue("studentId")
                    .jsonObject
                    .getValue("maximum")
                    .jsonPrimitive.content
                    .toLong(),
            )
            val submissionTags = gradingQueueEntryProperties.getValue("submissionTags").jsonObject
            assertTrue(
                JsonNull in
                    gradingQueueEntryProperties
                        .getValue("assessmentStatus")
                        .jsonObject
                        .getValue("enum")
                        .jsonArray,
                "nullable grading statuses must include null in their enum",
            )
            assertEquals(
                CourseConfigurationValidator.MAX_TAGS,
                submissionTags.getValue("maxItems").jsonPrimitive.int,
            )
            assertTrue(submissionTags.getValue("uniqueItems").jsonPrimitive.boolean)
            assertEquals(
                CourseConfigurationValidator.TAG_SLUG.pattern,
                submissionTags
                    .getValue("items")
                    .jsonObject
                    .getValue("pattern")
                    .jsonPrimitive.content,
            )
            assertEquals(
                MAX_GRADING_PAGE_SIZE,
                schemas
                    .getValue("GradingQueue")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
                    .getValue("entries")
                    .jsonObject
                    .getValue("maxItems")
                    .jsonPrimitive.int,
            )
            assertEquals(
                MAX_GRADING_QUERY_ENTRIES,
                schemas
                    .getValue("GradingQueueSummary")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
                    .getValue("total")
                    .jsonObject
                    .getValue("maximum")
                    .jsonPrimitive.int,
            )
            val overviewProperties =
                schemas
                    .getValue("GradingOverviewSnapshot")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
            assertEquals(
                MAX_GRADING_OVERVIEW_EXERCISES,
                overviewProperties
                    .getValue("exercises")
                    .jsonObject
                    .getValue("maxItems")
                    .jsonPrimitive.int,
            )
            assertEquals(
                MAX_GRADING_OVERVIEW_WORKLOADS,
                overviewProperties
                    .getValue("workloads")
                    .jsonObject
                    .getValue("maxItems")
                    .jsonPrimitive.int,
            )
            mapOf(
                "StaffDocumentSummary" to listOf("id"),
                "StoredCommentBlock" to listOf("id"),
                "StoredFileBlock" to listOf("id"),
                "StoredCommentBlockDraft" to listOf("id"),
                "StoredFileBlockDraft" to listOf("id"),
                "StudentStoredCommentBlock" to listOf("id"),
                "StudentStoredFileBlock" to listOf("id"),
                "FileAnnotation" to listOf("id", "categoryId", "phraseId"),
                "FileAnnotationDraft" to listOf("id", "categoryId", "phraseId"),
                "StudentAnnotationView" to listOf("id", "categoryId", "phraseId"),
                "CreatedDocument" to listOf("id"),
                "StudentDocumentSummary" to listOf("id"),
                "StaffDocumentResponse" to listOf("id"),
                "StudentDocumentResponse" to listOf("id"),
                "SendEmailBody" to listOf("documentId"),
                "Rubric.Category" to listOf("id"),
                "Rubric.Phrase" to listOf("id"),
                "Assessment.GeneralItem" to listOf("id", "phraseId"),
                "AssessmentItemDraft" to listOf("id", "phraseId"),
                "StudentAssessmentView.CategoryView" to listOf("id"),
                "StudentAssessmentView.ItemView" to listOf("id"),
                "CreatedCodeQuestion" to listOf("id"),
                "CodeQuestionSummary" to listOf("id"),
                "CodeQuestionFileManifest" to listOf("id"),
                "CodeQuestionAnnotation" to listOf("id", "fileId"),
                "CodeQuestionFileResponse" to listOf("id"),
            ).forEach { (schemaName, fields) ->
                val properties =
                    schemas
                        .getValue(schemaName)
                        .jsonObject
                        .getValue("properties")
                        .jsonObject
                fields.forEach { field ->
                    assertGeneratedIdSchema(properties.getValue(field).jsonObject, "$schemaName.$field")
                }
            }
            assertGeneratedIdSchema(
                schemas
                    .getValue("Assessment")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject
                    .getValue("selections")
                    .jsonObject
                    .getValue("propertyNames")
                    .jsonObject,
                "Assessment.selections keys",
            )
            listOf(
                "Assessment",
                "AssessmentDraft",
                "StudentAssessmentView",
            ).forEach { schemaName ->
                assertGeneratedIdSchema(
                    schemas
                        .getValue(schemaName)
                        .jsonObject
                        .getValue("properties")
                        .jsonObject
                        .getValue("sourceExcerpts")
                        .jsonObject
                        .getValue("propertyNames")
                        .jsonObject,
                    "$schemaName.sourceExcerpts keys",
                )
            }
            assertTrue(
                schemas
                    .getValue("CodeQuestionSummary")
                    .jsonObject
                    .getValue("required")
                    .jsonArray
                    .mapTo(mutableSetOf()) { it.jsonPrimitive.content }
                    .containsAll(setOf("studentName", "participantPageUrl")),
            )
            assertTrue(
                "nextCursor" in
                    schemas
                        .getValue("CodeQuestionListResponse")
                        .jsonObject
                        .getValue("required")
                        .jsonArray
                        .map { it.jsonPrimitive.content },
            )
            assertTrue(
                "rubric" in
                    schemas
                        .getValue("RubricExerciseCatalogEntry")
                        .jsonObject
                        .getValue("required")
                        .jsonArray
                        .map { it.jsonPrimitive.content },
            )
            listOf(
                "StaffDocumentPage",
                "StudentDocumentPage",
                "GradingAssignmentPage",
                "AssignmentOverviewPage",
                "GradingQueue",
            ).forEach { schemaName ->
                assertTrue(
                    "nextCursor" in
                        schemas
                            .getValue(schemaName)
                            .jsonObject
                            .getValue("required")
                            .jsonArray
                            .map { it.jsonPrimitive.content },
                    "$schemaName must expose an explicit nullable nextCursor",
                )
            }
            assertEquals(
                setOf("id", "region", "markdown", "tone", "staffOnly", "categoryId", "phraseId", "authorUserId"),
                schemas
                    .getValue("FileAnnotation")
                    .jsonObject
                    .getValue("properties")
                    .jsonObject.keys,
            )
            mapOf(
                "FileAnnotation" to setOf("tone", "staffOnly"),
                "FileAnnotationDraft" to setOf("tone", "staffOnly"),
                "StudentAnnotationView" to setOf("tone"),
            ).forEach { (schemaName, requiredFields) ->
                val required =
                    schemas
                        .getValue(schemaName)
                        .jsonObject
                        .getValue("required")
                        .jsonArray
                        .mapTo(mutableSetOf()) { it.jsonPrimitive.content }
                assertTrue(required.containsAll(requiredFields), "$schemaName must require $requiredFields")
            }
            mapOf(
                "StaffDocumentResponse" to "StoredDocumentContract",
                "StudentDocumentResponse" to "StudentStoredDocumentContract",
            ).forEach { (response, documentSchema) ->
                assertEquals(
                    "#/components/schemas/$documentSchema",
                    schemas
                        .getValue(response)
                        .jsonObject
                        .getValue("properties")
                        .jsonObject
                        .getValue("document")
                        .jsonObject
                        .getValue("\$ref")
                        .jsonPrimitive.content,
                )
            }
            assertEquals(
                100,
                operation(operations, "/internal/frontend/courses/{courseId}/code-questions", "get")
                    .getValue("parameters")
                    .jsonArray
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "limit" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
                    .getValue("maximum")
                    .jsonPrimitive
                    .content
                    .toInt(),
            )
            val studentTagSchema =
                operation(operations, "/internal/frontend/courses/{courseId}/students", "get")
                    .getValue("parameters")
                    .jsonArray
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "tag" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
            assertEquals("array", studentTagSchema.getValue("type").jsonPrimitive.content)
            assertEquals(
                MAX_STUDENT_SEARCH_TAGS,
                studentTagSchema
                    .getValue("maxItems")
                    .jsonPrimitive.content
                    .toInt(),
            )
            assertEquals(
                "string",
                studentTagSchema
                    .getValue("items")
                    .jsonObject
                    .getValue("type")
                    .jsonPrimitive.content,
            )
            val codeQuestionListParameters =
                operation(operations, "/internal/frontend/courses/{courseId}/code-questions", "get")
                    .getValue("parameters")
                    .jsonArray
            assertEquals(
                CodeQuestionLimits.MAX_CURSOR_CHARS,
                codeQuestionListParameters
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "cursor" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
                    .getValue("maxLength")
                    .jsonPrimitive
                    .content
                    .toInt(),
            )
            assertEquals(
                setOf("question", "files", "questions", "expires"),
                codeQuestionListParameters
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "sort" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
                    .getValue("enum")
                    .jsonArray
                    .mapTo(mutableSetOf()) { it.jsonPrimitive.content },
            )
            assertEquals(
                setOf("asc", "desc"),
                codeQuestionListParameters
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "direction" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
                    .getValue("enum")
                    .jsonArray
                    .mapTo(mutableSetOf()) { it.jsonPrimitive.content },
            )
            assertEquals(
                HanamiIds.PATTERN,
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/code-questions/{requestId}",
                    "get",
                ).getValue("parameters")
                    .jsonArray
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "requestId" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
                    .getValue("pattern")
                    .jsonPrimitive
                    .content,
            )
            assertGeneratedIdSchema(
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/documents/{documentId}",
                    "get",
                ).getValue("parameters")
                    .jsonArray
                    .single { it.jsonObject["name"]?.jsonPrimitive?.content == "documentId" }
                    .jsonObject
                    .getValue("schema")
                    .jsonObject,
                "documentId path parameter",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}",
                "put",
                "204",
                "400",
                "401",
                "403",
                "404",
                "412",
                "413",
                "415",
                "428",
                "500",
            )
            assertEquals(
                setOf("204", "400", "401", "409", "413", "415", "500"),
                operation(operations, "/internal/frontend/lti/nonces", "post")
                    .getValue("responses")
                    .jsonObject.keys,
            )
            assertStatuses(
                operations,
                "/internal/frontend/sessions",
                "post",
                "201",
                "400",
                "401",
                "413",
                "415",
                "500",
                "502",
                "503",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/settings",
                "get",
                "200",
                "400",
                "401",
                "403",
                "404",
                "500",
                "502",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/settings",
                "patch",
                "200",
                "400",
                "401",
                "403",
                "404",
                "409",
                "413",
                "415",
                "500",
                "502",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/students/{studentId}/email",
                "post",
                "200",
                "400",
                "401",
                "403",
                "404",
                "409",
                "413",
                "415",
                "500",
                "502",
                "503",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}/send",
                "post",
                "200",
                "400",
                "401",
                "403",
                "404",
                "409",
                "413",
                "415",
                "500",
                "502",
                "503",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/archive",
                "get",
                "200",
                "400",
                "401",
                "403",
                "404",
                "500",
                "502",
                "503",
            )
            assertStatuses(
                operations,
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue",
                "get",
                "200",
                "400",
                "401",
                "403",
                "404",
                "413",
                "422",
                "500",
                "502",
            )
            val csvSchema =
                operation(operations, "/internal/frontend/courses/{courseId}/settings/import", "post")
                    .getValue("requestBody")
                    .jsonObject
                    .getValue("content")
                    .jsonObject
                    .getValue("text/csv")
                    .jsonObject
                    .getValue("schema")
                    .jsonObject
            assertEquals("string", csvSchema.getValue("type").jsonPrimitive.content)
            assertSuccessSchema(
                operations,
                "/internal/frontend/courses/{courseId}/settings",
                SuccessSchemaExpectation("text/csv", type = "string"),
            )
            assertSuccessSchema(
                operations,
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents/{documentId}",
                SuccessSchemaExpectation("application/json", reference = "StoredDocumentContract"),
            )
            assertSuccessSchema(
                operations,
                "/internal/frontend/courses/{courseId}/documents/{documentId}",
                SuccessSchemaExpectation("application/json", reference = "StaffDocumentResponse"),
            )
            assertSuccessSchema(
                operations,
                "/internal/frontend/courses/{courseId}/my/documents/{documentId}",
                SuccessSchemaExpectation("application/json", reference = "StudentDocumentResponse"),
            )
            assertSuccessSchema(
                operations,
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/archive",
                SuccessSchemaExpectation("application/zip", type = "string", format = "binary"),
            )
            val studentSearchParameters =
                operation(operations, "/internal/frontend/courses/{courseId}/students", "get")
                    .getValue("parameters")
                    .jsonArray
                    .map { it.jsonObject }
            val limit = studentSearchParameters.single { it.getValue("name").jsonPrimitive.content == "limit" }
            assertEquals(
                "integer",
                limit
                    .getValue("schema")
                    .jsonObject
                    .getValue("type")
                    .jsonPrimitive.content,
            )
            val query = studentSearchParameters.single { it.getValue("name").jsonPrimitive.content == "q" }
            assertEquals(
                MAX_STUDENT_SEARCH_QUERY_CHARS,
                query
                    .getValue("schema")
                    .jsonObject
                    .getValue("maxLength")
                    .jsonPrimitive
                    .int,
            )
            val assignee =
                operation(operations, "/internal/frontend/courses/{courseId}/grading/assignments", "get")
                    .getValue("parameters")
                    .jsonArray
                    .map { it.jsonObject }
                    .single { it.getValue("name").jsonPrimitive.content == "assignee" }
            assertEquals(
                setOf("me", "all"),
                assignee
                    .getValue("schema")
                    .jsonObject
                    .getValue("enum")
                    .jsonArray
                    .map { it.jsonPrimitive.content }
                    .toSet(),
            )
            val queueParameters =
                operation(
                    operations,
                    "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue",
                    "get",
                ).getValue("parameters")
                    .jsonArray
                    .map { it.jsonObject }
                    .associateBy { it.getValue("name").jsonPrimitive.content }
            assertEquals(
                "^(?:all|unassigned|[1-9][0-9]{0,15})$",
                queueParameters
                    .getValue("assignee")
                    .getValue("schema")
                    .jsonObject
                    .getValue("pattern")
                    .jsonPrimitive.content,
            )
            assertEquals(
                setOf("ALL", "NOT_STARTED", "DRAFT", "READY", "SENT"),
                queueParameters
                    .getValue("status")
                    .getValue("schema")
                    .jsonObject
                    .getValue("enum")
                    .jsonArray
                    .map { it.jsonPrimitive.content }
                    .toSet(),
            )
            assertEquals(
                MAX_GRADING_PAGE_SIZE,
                queueParameters
                    .getValue("limit")
                    .getValue("schema")
                    .jsonObject
                    .getValue("maximum")
                    .jsonPrimitive.content
                    .toInt(),
            )

            System.getProperty("frontendOpenApiOutput")?.let { output ->
                val path = Path.of(output)
                Files.createDirectories(path.parent)
                Files.writeString(path, canonicalOpenApiJson(document) + "\n")
            }
        }

    private fun validateSemantics(document: String) {
        val options =
            ParseOptions().apply {
                isResolve = true
                isResolveFully = false
            }
        val result = OpenAPIV3Parser().readContents(document, null, options)
        assertNotNull(result.openAPI, result.messages.orEmpty().joinToString("\n"))
        assertTrue(result.messages.orEmpty().isEmpty(), result.messages.orEmpty().joinToString("\n"))
    }

    private fun assertGeneratedIdSchema(
        schema: JsonObject,
        location: String,
    ) {
        assertEquals(
            HanamiIds.LENGTH,
            schema
                .getValue("minLength")
                .jsonPrimitive.content
                .toInt(),
            location,
        )
        assertEquals(
            HanamiIds.LENGTH,
            schema
                .getValue("maxLength")
                .jsonPrimitive.content
                .toInt(),
            location,
        )
        assertEquals(HanamiIds.PATTERN, schema.getValue("pattern").jsonPrimitive.content, location)
    }

    private fun assertAllPropertiesRequired(
        schemas: JsonObject,
        schemaName: String,
    ) {
        val schema = schemas.getValue(schemaName).jsonObject
        assertEquals(
            schema.getValue("properties").jsonObject.keys,
            schema
                .getValue("required")
                .jsonArray
                .mapTo(linkedSetOf()) { it.jsonPrimitive.content },
            "$schemaName must distinguish nullable fields from omitted fields",
        )
    }

    private fun validateOperations(paths: JsonObject) {
        val operations =
            paths.flatMap { (path, pathItem) ->
                pathItem.jsonObject
                    .filterKeys { it in HTTP_METHODS }
                    .map { (method, value) -> Triple(path, method, value.jsonObject) }
            }
        val operationIds =
            operations.map {
                it.third
                    .getValue("operationId")
                    .jsonPrimitive.content
            }
        assertEquals(operationIds.size, operationIds.toSet().size, "operation IDs must be unique")
        operations.forEach { (path, method, operation) ->
            assertEquals(
                listOf(expectedFeatureTag(path)),
                operation.getValue("tags").jsonArray.map { it.jsonPrimitive.content },
                "$path has the wrong feature tag",
            )
            val responses = operation.getValue("responses").jsonObject
            assertTrue(responses.keys.any { it.startsWith('2') }, "$path has no success response")
            assertTrue("401" in responses, "$path has no authentication response")
            assertTrue("500" in responses, "$path has no internal error response")
            if (operation["requestBody"] != null) {
                assertTrue(
                    operation
                        .getValue("requestBody")
                        .jsonObject
                        .getValue("required")
                        .jsonPrimitive.boolean,
                )
                assertTrue("400" in responses, "$path has no malformed-body response")
                assertTrue("413" in responses, "$path has no oversized-body response")
                assertTrue("415" in responses, "$path has no unsupported-media-type response")
            }
            val security = operation.getValue("security").jsonArray
            assertEquals(1, security.size, "$path must use one security requirement object")
            val expectedSchemes =
                if (path in SERVICE_ONLY_PATHS) {
                    setOf("frontendService")
                } else {
                    setOf("frontendService", "frontendSession")
                }
            assertEquals(expectedSchemes, security.single().jsonObject.keys, "$path has incorrect authentication")
            operation["parameters"]?.jsonArray.orEmpty().map { it.jsonObject }.forEach { parameter ->
                val name = parameter.getValue("name").jsonPrimitive.content
                val location = parameter.getValue("in").jsonPrimitive.content
                assertTrue(name != "Authorization" && name != FRONTEND_SERVICE_HEADER, "$path exposes an authentication parameter")
                assertTrue(name != "revision" || location != "query", "$path exposes an unsupported revision query parameter")
                if (name == "If-Match") {
                    val alternativeCreatePrecondition =
                        path == RUBRIC_PATH && method == "put"
                    assertTrue(
                        alternativeCreatePrecondition || parameter.getValue("required").jsonPrimitive.boolean,
                        "$path has an optional If-Match header",
                    )
                }
                if (location == "path" && name in POSITIVE_LONG_PARAMETERS) {
                    val schema = parameter.getValue("schema").jsonObject
                    assertEquals("integer", schema.getValue("type").jsonPrimitive.content, "$path has a textual $name")
                    assertEquals("int64", schema.getValue("format").jsonPrimitive.content, "$path has a narrow $name")
                    assertEquals("1", schema.getValue("minimum").jsonPrimitive.content, "$path permits a non-positive $name")
                }
            }
            if (path == RUBRIC_PATH && method == "put") {
                val headerNames =
                    operation["parameters"]
                        ?.jsonArray
                        .orEmpty()
                        .map { it.jsonObject }
                        .filter { it.getValue("in").jsonPrimitive.content == "header" }
                        .map { it.getValue("name").jsonPrimitive.content }
                        .toSet()
                assertEquals(setOf("If-Match", "If-None-Match"), headerNames)
                assertTrue("412" in responses)
                assertTrue("428" in responses)
            }
            if (path == CODE_QUESTION_DETAIL_PATH && method == "put") {
                val ifMatch =
                    operation
                        .getValue("parameters")
                        .jsonArray
                        .map { it.jsonObject }
                        .single {
                            it.getValue("name").jsonPrimitive.content == "If-Match"
                        }
                assertEquals("header", ifMatch.getValue("in").jsonPrimitive.content)
                assertTrue(ifMatch.getValue("required").jsonPrimitive.boolean)
            }
            if (path == RUBRIC_PATH && method in setOf("get", "put")) {
                val success =
                    responses.entries
                        .single { it.key.startsWith('2') }
                        .value.jsonObject
                assertTrue("ETag" in success.getValue("headers").jsonObject)
            }
            responses.values.map { it.jsonObject }.forEach { response ->
                assertTrue(
                    "X-Request-ID" in response.getValue("headers").jsonObject,
                    "$path has a response without request correlation",
                )
            }
            responses
                .filterKeys { it.startsWith('2') }
                .values
                .map { it.jsonObject }
                .forEach { response ->
                    response["content"]?.jsonObject.orEmpty().forEach { (contentType, mediaType) ->
                        val schema = mediaType.jsonObject["schema"]?.jsonObject
                        assertTrue(!schema.isNullOrEmpty(), "$path has an untyped $contentType success body")
                    }
                    response.getValue("headers").jsonObject.forEach { (name, header) ->
                        val value = header.jsonObject
                        assertTrue(
                            value.getValue("required").jsonPrimitive.boolean,
                            "$path has an optional $name response header",
                        )
                        assertEquals(
                            "string",
                            value
                                .getValue("schema")
                                .jsonObject
                                .getValue("type")
                                .jsonPrimitive.content,
                        )
                    }
                }
            responses.filterKeys { !it.startsWith('2') }.values.map { it.jsonObject }.forEach { response ->
                assertEquals(setOf("X-Request-ID"), response.getValue("headers").jsonObject.keys, "$path leaks success headers on errors")
                val schema =
                    response
                        .getValue("content")
                        .jsonObject
                        .getValue("application/json")
                        .jsonObject
                        .getValue("schema")
                        .jsonObject
                assertEquals("#/components/schemas/ErrorBody", schema.getValue($$"$ref").jsonPrimitive.content)
            }
            operation["requestBody"]
                ?.jsonObject
                ?.get("content")
                ?.jsonObject
                ?.get("application/json")
                ?.jsonObject
                ?.get("schema")
                ?.jsonObject
                ?.let { schema ->
                    assertTrue(
                        $$"$ref" in schema || "oneOf" in schema || "properties" in schema || schema["type"]?.jsonPrimitive?.content != "object",
                        "$path has an unrestricted JSON request body",
                    )
                    assertTrue(schema["additionalProperties"]?.jsonPrimitive?.content != "true", "$path accepts arbitrary JSON fields")
                }
        }
    }

    private data class SuccessSchemaExpectation(
        val contentType: String,
        val type: String? = null,
        val format: String? = null,
        val reference: String? = null,
    )

    private fun assertSuccessSchema(
        paths: JsonObject,
        path: String,
        expectation: SuccessSchemaExpectation,
    ) {
        val schema =
            operation(paths, path, "get")
                .getValue("responses")
                .jsonObject
                .getValue("200")
                .jsonObject
                .getValue("content")
                .jsonObject
                .getValue(expectation.contentType)
                .jsonObject
                .getValue("schema")
                .jsonObject
        expectation.type?.let { assertEquals(it, schema.getValue("type").jsonPrimitive.content) }
        expectation.format?.let { assertEquals(it, schema.getValue("format").jsonPrimitive.content) }
        expectation.reference?.let {
            assertEquals("#/components/schemas/$it", schema.getValue($$"$ref").jsonPrimitive.content)
        }
    }

    private fun assertJsonRequestReference(
        paths: JsonObject,
        path: String,
        method: String,
        component: String,
    ) {
        val schema =
            operation(paths, path, method)
                .getValue("requestBody")
                .jsonObject
                .getValue("content")
                .jsonObject
                .getValue("application/json")
                .jsonObject
                .getValue("schema")
                .jsonObject
        assertEquals("#/components/schemas/$component", schema.getValue($$"$ref").jsonPrimitive.content)
    }

    private fun operation(
        paths: JsonObject,
        path: String,
        method: String,
    ) = paths
        .getValue(path)
        .jsonObject
        .getValue(method)
        .jsonObject

    private fun operationInventory(paths: JsonObject): Map<String, Set<String>> = paths.mapValues { (_, pathItem) -> pathItem.jsonObject.keys.intersect(HTTP_METHODS) }

    private fun assertStatuses(
        paths: JsonObject,
        path: String,
        method: String,
        vararg expected: String,
    ) {
        assertEquals(
            expected.toSet(),
            operation(paths, path, method).getValue("responses").jsonObject.keys,
            "$method $path has inaccurate responses",
        )
    }

    private companion object {
        val HTTP_METHODS = setOf("get", "put", "post", "delete", "patch", "head", "options", "trace")
        val POSITIVE_LONG_PARAMETERS = setOf("courseId", "exerciseId", "studentId", "submissionId", "week")
        val SERVICE_ONLY_PATHS =
            setOf(
                "/internal/frontend/sessions",
                "/internal/frontend/courses/all",
                "/internal/frontend/courses/all/{slug}",
                "/internal/frontend/lti/nonces",
            )
        val SETTINGS_PATHS =
            setOf(
                "/internal/frontend/courses/{courseId}/settings",
                "/internal/frontend/courses/{courseId}/settings/refresh",
                "/internal/frontend/courses/{courseId}/settings/templates/refresh",
                "/internal/frontend/courses/{courseId}/settings/refresh-jobs/{jobId}",
                "/internal/frontend/courses/{courseId}/settings/refresh-jobs/{jobId}/events",
                "/internal/frontend/courses/{courseId}/settings/import",
                "/internal/frontend/course-configurations",
                "/internal/frontend/course-configurations/{courseId}/draft-context",
                "/internal/frontend/course-configurations/{courseId}/grader-profile",
                "/internal/frontend/course-configurations/{courseId}/grader-profiles",
            )
        val FEEDBACK_PATHS =
            setOf(
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents",
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents/{documentId}",
                "/internal/frontend/courses/{courseId}/students/{studentId}/email",
                "/internal/frontend/courses/{courseId}/my/documents",
                "/internal/frontend/courses/{courseId}/my/documents/{documentId}",
                "/internal/frontend/courses/{courseId}/documents",
                "/internal/frontend/courses/{courseId}/documents/{documentId}",
                "/internal/frontend/courses/{courseId}/staff",
            )
        val GRADING_PATHS =
            setOf(
                "/internal/frontend/courses/{courseId}/my/assessments",
                "/internal/frontend/courses/{courseId}/my/assessments/{assessmentRef}",
                "/internal/frontend/courses/{courseId}/rubric-exercises",
                "/internal/frontend/courses/{courseId}/rubrics/{exerciseId}",
                "/internal/frontend/courses/{courseId}/grading/assignments",
                "/internal/frontend/courses/{courseId}/grading/overview",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue/{studentId}",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments/{studentId}",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments/auto",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}/send",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/ready",
            )
        val CODE_QUESTION_PATHS =
            setOf(
                "/internal/frontend/courses/{courseId}/code-questions",
                "/internal/frontend/courses/{courseId}/code-questions/mine",
                CODE_QUESTION_DETAIL_PATH,
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files",
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files/{fileId}",
            )
        val SUBMISSION_PATHS =
            setOf(
                "/internal/frontend/courses/{courseId}/my/submissions/{submissionId}",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/content",
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/archive",
            )
        val SESSION_PATHS =
            setOf(
                "/internal/frontend/sessions",
                "/internal/frontend/session",
                "/internal/frontend/lti/nonces",
            )
        const val RUBRIC_PATH = "/internal/frontend/courses/{courseId}/rubrics/{exerciseId}"
        const val CODE_QUESTION_DETAIL_PATH =
            "/internal/frontend/courses/{courseId}/code-questions/{requestId}"
        val EXPECTED_OPERATIONS =
            mapOf(
                "/internal/frontend/sessions" to setOf("post"),
                "/internal/frontend/courses/all" to setOf("get"),
                "/internal/frontend/courses/all/{slug}" to setOf("get"),
                "/internal/frontend/courses/by-slug/{slug}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/catalog" to setOf("get"),
                "/internal/frontend/courses/{courseId}/settings" to setOf("get", "patch", "delete"),
                "/internal/frontend/courses/{courseId}/settings/refresh" to setOf("post"),
                "/internal/frontend/courses/{courseId}/settings/templates/refresh" to setOf("post"),
                "/internal/frontend/courses/{courseId}/settings/refresh-jobs/{jobId}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/settings/refresh-jobs/{jobId}/events" to setOf("get"),
                "/internal/frontend/courses/{courseId}/settings/import" to setOf("post"),
                "/internal/frontend/courses/{courseId}/students" to setOf("get"),
                "/internal/frontend/courses/{courseId}/students/{studentId}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/students/{studentId}/points" to setOf("get"),
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents" to setOf("post"),
                "/internal/frontend/courses/{courseId}/students/{studentId}/documents/{documentId}" to
                    setOf("get", "put", "delete"),
                "/internal/frontend/courses/{courseId}/students/{studentId}/email" to setOf("post"),
                "/internal/frontend/courses/{courseId}/usertags" to setOf("get"),
                "/internal/frontend/courses/{courseId}/{lang}/snapshot" to setOf("get"),
                "/internal/frontend/courses/{courseId}/{lang}/students/{studentId}/best" to setOf("get"),
                "/internal/frontend/courses/{courseId}/my/documents" to setOf("get"),
                "/internal/frontend/courses/{courseId}/my/documents/{documentId}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/my/assessments" to setOf("get"),
                "/internal/frontend/courses/{courseId}/my/assessments/{assessmentRef}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/my/submissions/{submissionId}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/documents" to setOf("get"),
                "/internal/frontend/courses/{courseId}/documents/{documentId}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/staff" to setOf("get"),
                "/internal/frontend/courses/{courseId}/code-questions" to setOf("get", "post"),
                "/internal/frontend/courses/{courseId}/code-questions/mine" to setOf("get"),
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}" to
                    setOf("get", "put", "delete"),
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files" to
                    setOf("post"),
                "/internal/frontend/courses/{courseId}/code-questions/{requestId}/files/{fileId}" to
                    setOf("get", "delete"),
                "/internal/frontend/courses/{courseId}/rubric-exercises" to setOf("get"),
                "/internal/frontend/courses/{courseId}/rubrics/{exerciseId}" to setOf("get", "put", "delete"),
                "/internal/frontend/courses/{courseId}/grading/assignments" to setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/overview" to setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue" to setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/queue/{studentId}" to setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments" to setOf("get", "put"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments/{studentId}" to
                    setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assignments/auto" to setOf("post"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}" to setOf("get", "put"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/assessments/{studentId}/send" to setOf("post"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/ready" to setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/content" to setOf("get"),
                "/internal/frontend/courses/{courseId}/grading/{exerciseId}/submissions/{submissionId}/archive" to setOf("get"),
                "/internal/frontend/courses" to setOf("get"),
                "/internal/frontend/lti/nonces" to setOf("post"),
                "/internal/frontend/session" to setOf("get", "delete"),
                "/internal/frontend/preferences" to setOf("get", "patch"),
                "/internal/frontend/course-configurations" to setOf("get", "post"),
                "/internal/frontend/course-configurations/{courseId}/draft-context" to setOf("get"),
                "/internal/frontend/course-configurations/{courseId}/grader-profile" to setOf("post"),
                "/internal/frontend/course-configurations/{courseId}/grader-profiles" to setOf("post"),
            )

        fun expectedFeatureTag(path: String): String =
            when (path) {
                in SETTINGS_PATHS -> "settings"
                in FEEDBACK_PATHS -> "feedback"
                in CODE_QUESTION_PATHS -> "code-questions"
                in GRADING_PATHS -> "grading"
                in SUBMISSION_PATHS -> "submissions"
                in SESSION_PATHS -> "session"
                "/internal/frontend/preferences" -> "preferences"
                else -> "courses"
            }
    }
}
