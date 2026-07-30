package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private val activationLogger = LoggerFactory.getLogger("fi.aalto.cs.hanami.Templates")

internal class TemplateModuleActivator(
    private val repository: TemplateCatalogRepository,
    private val provider: TemplateCatalogProvider,
    private val scope: CoroutineScope,
    private val databaseDispatcher: CoroutineDispatcher,
    private val downloadTimeoutMillis: Long,
    private val failureTtlMillis: Long,
    private val nowMillis: () -> Long,
) {
    private val downloads = ConcurrentHashMap<String, Deferred<String?>>()
    private val permits = Semaphore(4)

    fun clear() = downloads.clear()

    suspend fun ensureActive(
        course: CourseEntry,
        generation: Long,
        moduleName: String,
    ): String? {
        val module = withContext(databaseDispatcher) { repository.loadModule(course.id, moduleName) } ?: return null
        if (module.state == TemplateModuleState.ERROR && (module.retryAt == null || module.retryAt > nowMillis())) return null
        if (module.state == TemplateModuleState.READY && module.activeDescriptorHash == module.descriptor.descriptorHash) {
            return module.descriptor.descriptorHash
        }
        val key = "${course.id}:$moduleName:${module.descriptor.descriptorHash}"
        removeCompletedReplacedDownloads(course.id, moduleName, key)
        val deferred =
            downloads.computeIfAbsent(key) {
                scope.async(start = CoroutineStart.LAZY) {
                    permits.withPermit {
                        activateCurrentDescriptor(course, generation, moduleName, module)
                    }
                }
            }
        deferred.start()
        return try {
            deferred.await()
        } finally {
            if (deferred.isCompleted) downloads.remove(key, deferred)
        }
    }

    fun cancelCourse(courseId: Long) {
        downloads.entries.removeIf { (key, deferred) ->
            val matches = key.startsWith("$courseId:")
            if (matches) deferred.cancel()
            matches
        }
    }

    private fun removeCompletedReplacedDownloads(
        courseId: Long,
        moduleName: String,
        currentKey: String,
    ) {
        downloads.entries.removeIf { (key, deferred) ->
            deferred.isCompleted && key.startsWith("$courseId:$moduleName:") && key != currentKey
        }
    }

    private suspend fun activateCurrentDescriptor(
        course: CourseEntry,
        generation: Long,
        moduleName: String,
        expected: PersistedModule,
    ): String? {
        val current = withContext(databaseDispatcher) { repository.loadModule(course.id, moduleName) } ?: return null
        if (current.state == TemplateModuleState.READY && current.activeDescriptorHash == current.descriptor.descriptorHash) {
            return current.descriptor.descriptorHash
        }
        if (current.descriptor.descriptorHash != expected.descriptor.descriptorHash) return null
        return downloadAndActivate(course, generation, current.descriptor)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun downloadAndActivate(
        course: CourseEntry,
        generation: Long,
        descriptor: TemplateModuleDescriptor,
    ): String? {
        val policy = CourseConfigurationValidator.templateExtractionPolicy(course.configuration)
        val files =
            try {
                val archive = withTimeout(downloadTimeoutMillis.milliseconds) { provider.archive(descriptor, downloadTimeoutMillis) }
                extractTemplateFiles(archive, policy.extensions, policy.excludedPathSegments)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                activationLogger.warn(
                    "Template module download failed for course {} module {}: {}",
                    course.id,
                    descriptor.name,
                    error.message,
                )
                course.courseConfigUrl?.let { sourceUrl ->
                    withContext(databaseDispatcher) {
                        repository.recordModuleFailure(
                            course.id,
                            sourceUrl,
                            policy,
                            descriptor,
                            nowMillis() + failureTtlMillis,
                        )
                    }
                }
                return null
            }
        val sourceUrl = course.courseConfigUrl ?: return null
        return withContext(databaseDispatcher) {
            repository.activateModule(course.id, sourceUrl, policy, generation, descriptor, files)
        }
    }
}
