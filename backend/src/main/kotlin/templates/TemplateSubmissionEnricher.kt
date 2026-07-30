package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.courses.TemplateCatalogState
import fi.aalto.cs.hanami.submissions.SubmissionContentResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Base64
import kotlin.time.Duration.Companion.milliseconds

internal class TemplateSubmissionEnricher(
    private val repository: TemplateCatalogRepository,
    private val moduleActivator: TemplateModuleActivator,
    private val ensureCatalog: suspend (CourseEntry, Boolean) -> CatalogSnapshot?,
    private val scope: CoroutineScope,
    private val databaseDispatcher: CoroutineDispatcher,
    private val downloadTimeoutMillis: Long,
    nowMillis: () -> Long,
    diffComputer: (String, String) -> List<Int>,
) {
    private val diffCache = UnchangedLineCache(nowMillis, diffComputer)

    fun clear() = diffCache.clear()

    suspend fun enrich(
        course: CourseEntry,
        exerciseId: Long,
        response: SubmissionContentResponse,
    ): SubmissionContentResponse {
        if (!shouldEnrich(course, response)) return response
        val catalog = ensureCatalog(course, false) ?: return response
        if (catalog.state == TemplateCatalogState.ERROR) return response
        val moduleNames =
            course.languages
                .mapNotNull(catalog.exerciseModules[exerciseId].orEmpty()::get)
                .distinct()
        if (moduleNames.isEmpty()) return response
        val submissionPaths = response.normalizedSubmissionPaths()
        if (submissionPaths.isEmpty()) return response

        val activeModules = activateModules(course, catalog.generation, moduleNames)
        if (activeModules.isEmpty()) return response
        val candidates =
            withContext(databaseDispatcher) {
                activeModules.map { (moduleName, descriptorHash) ->
                    repository.loadMatchingFiles(course.id, moduleName, descriptorHash, submissionPaths)
                }
            }
        val diffPermits = Semaphore(2)
        val files =
            response.files.map { file ->
                enrichFile(file, candidates, diffPermits)
            }
        return response.copy(files = files)
    }

    private fun shouldEnrich(
        course: CourseEntry,
        response: SubmissionContentResponse,
    ): Boolean =
        course.courseConfigUrl != null &&
            CourseConfigurationValidator.templateExtractionPolicy(course.configuration).extensions.isNotEmpty() &&
            response.files.any { it.contentBase64 != null && !it.isImage() }

    private fun SubmissionContentResponse.normalizedSubmissionPaths(): List<String> =
        files
            .mapNotNull { file ->
                if (file.contentBase64 == null || file.isImage()) {
                    null
                } else {
                    runCatching { normalizeTemplatePath(file.filename) }.getOrNull()
                }
            }.distinct()

    @Suppress("TooGenericExceptionCaught")
    private suspend fun activateModules(
        course: CourseEntry,
        generation: Long,
        moduleNames: List<String>,
    ): List<Pair<String, String>> {
        val loads =
            moduleNames.map { name ->
                scope.async { name to moduleActivator.ensureActive(course, generation, name) }
            }
        withTimeoutOrNull(downloadTimeoutMillis.milliseconds) { loads.awaitAll() }
        return loads.mapNotNull { load ->
            if (!load.isCompleted) return@mapNotNull null
            val activated =
                try {
                    load.await()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
            activated?.let { (name, hash) -> hash?.let { name to it } }
        }
    }

    private suspend fun enrichFile(
        file: fi.aalto.cs.hanami.submissions.SubmissionFileContent,
        candidates: List<Map<String, StoredTemplateFile>>,
        diffPermits: Semaphore,
    ): fi.aalto.cs.hanami.submissions.SubmissionFileContent {
        val encoded = file.contentBase64 ?: return file
        if (file.isImage()) return file
        val normalizedPath = runCatching { normalizeTemplatePath(file.filename) }.getOrNull() ?: return file
        val submission =
            runCatching { decodeUtf8(Base64.getDecoder().decode(encoded)) }.getOrNull()
                ?: return file
        val matches = candidates.mapNotNull { it[normalizedPath] }
        if (matches.isEmpty()) return file
        val submissionSha = sha256(submission)
        val results =
            coroutineScope {
                matches
                    .map { template ->
                        async {
                            diffPermits.withPermit {
                                template to diffCache.unchangedLines(template, submission, submissionSha)
                            }
                        }
                    }.awaitAll()
            }
        val submissionLineCount = submission.split(lineBreak).size
        return file.copy(
            unchangedLines = results.maxByOrNull { (_, lines) -> lines.size }?.second.orEmpty(),
            matchesTemplate =
                submission.isNotEmpty() &&
                    results.any { (template, lines) ->
                        lines.size == submissionLineCount &&
                            template.content.split(lineBreak).size == submissionLineCount
                    },
        )
    }
}
