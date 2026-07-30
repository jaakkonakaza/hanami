package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidation
import fi.aalto.cs.hanami.courseconfig.TemplateConfigValidationException
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.milliseconds

private val catalogLogger = LoggerFactory.getLogger("fi.aalto.cs.hanami.Templates")

internal class TemplateCatalogRefresher(
    private val repository: TemplateCatalogRepository,
    private val provider: TemplateCatalogProvider,
    private val outboundPolicy: OutboundResourcePolicy,
    private val databaseDispatcher: CoroutineDispatcher,
    private val downloadTimeoutMillis: Long,
    private val nowMillis: () -> Long,
) {
    @Suppress("TooGenericExceptionCaught")
    suspend fun refresh(
        course: CourseEntry,
        sourceUrl: String,
    ): CatalogSnapshot? {
        val checkedAt = nowMillis()
        val manifest =
            try {
                withTimeout(downloadTimeoutMillis.milliseconds) { provider.manifest(sourceUrl, downloadTimeoutMillis) }
            } catch (error: TemplateConfigValidationException) {
                catalogLogger.warn(
                    "Template manifest validation failed for course {}: {}",
                    course.id,
                    error.validationError.code,
                )
                return catalogError(course, sourceUrl, checkedAt, error.validationError.code)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                catalogLogger.warn("Template manifest refresh failed for course {}: {}", course.id, error.message)
                return withContext(databaseDispatcher) {
                    repository.markCatalogRefreshFailure(course.id, sourceUrl, checkedAt, "FETCH_FAILED")
                }
            }
        validateManifest(course, sourceUrl, checkedAt, manifest)?.let { return it }
        return persist(course, sourceUrl, checkedAt, dropUnknownModuleMappings(course, manifest))
    }

    private fun dropUnknownModuleMappings(
        course: CourseEntry,
        manifest: TemplateManifest,
    ): TemplateManifest {
        val knownModules = manifest.modules.mapTo(mutableSetOf()) { it.name }
        val filtered =
            manifest.exerciseModules
                .mapValues { (_, byLanguage) -> byLanguage.filterValues { it in knownModules } }
                .filterValues { it.isNotEmpty() }
        val dropped =
            manifest.exerciseModules.values.sumOf { it.size } - filtered.values.sumOf { it.size }
        if (dropped == 0) return manifest
        catalogLogger.info(
            "Dropped {} exercise-to-module mapping(s) referencing unpublished modules for course {}",
            dropped,
            course.id,
        )
        return manifest.copy(exerciseModules = filtered)
    }

    private suspend fun validateManifest(
        course: CourseEntry,
        sourceUrl: String,
        checkedAt: Long,
        manifest: TemplateManifest,
    ): CatalogSnapshot? {
        val errorCode =
            when {
                manifest.courseId != course.id.toString() -> {
                    "COURSE_ID_MISMATCH"
                }

                else -> {
                    TemplateConfigValidation
                        .firstError(
                            TemplateConfigValidation.Input(
                                courseId = manifest.courseId,
                                modules = manifest.modules,
                                exerciseModules = manifest.exerciseModules,
                                moduleName = TemplateModuleDescriptor::name,
                                moduleUrl = TemplateModuleDescriptor::url,
                                moduleVersion = TemplateModuleDescriptor::version,
                            ),
                        )?.code ?: return null
                }
            }
        return catalogError(course, sourceUrl, checkedAt, errorCode)
    }

    private suspend fun catalogError(
        course: CourseEntry,
        sourceUrl: String,
        checkedAt: Long,
        errorCode: String,
    ): CatalogSnapshot? =
        withContext(databaseDispatcher) {
            repository.replaceWithCatalogError(course.id, sourceUrl, checkedAt, errorCode)
        }

    private suspend fun persist(
        course: CourseEntry,
        sourceUrl: String,
        checkedAt: Long,
        manifest: TemplateManifest,
    ): CatalogSnapshot? {
        val validModuleUrls =
            manifest.modules
                .filter { isValidAbsoluteTemplateUrl(it.url, outboundPolicy) }
                .mapTo(mutableSetOf()) { it.name }
        return withContext(databaseDispatcher) {
            repository.replaceCatalog(course.id, sourceUrl, checkedAt, manifest, validModuleUrls)
        }
    }
}
