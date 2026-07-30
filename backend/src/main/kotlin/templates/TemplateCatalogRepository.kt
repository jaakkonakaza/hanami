package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.courses.CourseConfiguration
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.TemplateCatalogState
import fi.aalto.cs.hanami.courses.TemplateCatalogStatus
import fi.aalto.cs.hanami.courses.TemplateExtractionPolicy
import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert

internal class TemplateCatalogRepository(
    private val db: Database,
) {
    internal fun status(
        courseId: Long,
        sourceUrl: String,
        effectiveExtensions: List<String>,
    ): TemplateCatalogStatus =
        transaction(db) {
            val catalog =
                TemplateCatalogsTable
                    .selectAll()
                    .where {
                        (TemplateCatalogsTable.courseId eq courseId) and
                            (TemplateCatalogsTable.sourceUrl eq sourceUrl)
                    }.singleOrNull()
            val modules =
                if (catalog == null) {
                    emptyList()
                } else {
                    TemplateModulesTable
                        .selectAll()
                        .where { TemplateModulesTable.courseId eq courseId }
                        .toList()
                }
            TemplateCatalogStatus(
                source = sourceUrl,
                state =
                    catalog
                        ?.get(TemplateCatalogsTable.state)
                        ?.let(TemplateCatalogState::valueOf) ?: TemplateCatalogState.UNCONFIGURED,
                discoveredModules = modules.size,
                cachedModules =
                    modules.count {
                        it[TemplateModulesTable.state] == TemplateModuleState.READY.name &&
                            it[TemplateModulesTable.activeDescriptorHash] == it[TemplateModulesTable.desiredDescriptorHash]
                    },
                failedModules = modules.count { it[TemplateModulesTable.state] == TemplateModuleState.ERROR.name },
                lastSuccessfulCheckAt = catalog?.get(TemplateCatalogsTable.lastSuccessfulCheckAt),
                errorCode = catalog?.get(TemplateCatalogsTable.errorCode),
                effectiveExtensions = effectiveExtensions,
            )
        }

    internal fun loadCatalog(courseId: Long): PersistedCatalog? =
        transaction(db) {
            val row =
                TemplateCatalogsTable
                    .selectAll()
                    .where { TemplateCatalogsTable.courseId eq courseId }
                    .singleOrNull() ?: return@transaction null
            PersistedCatalog(
                sourceUrl = row[TemplateCatalogsTable.sourceUrl],
                lastSuccessfulCheckAt = row[TemplateCatalogsTable.lastSuccessfulCheckAt],
                snapshot =
                    CatalogSnapshot(
                        generation = row[TemplateCatalogsTable.generation],
                        state = TemplateCatalogState.valueOf(row[TemplateCatalogsTable.state]),
                        exerciseModules = manifestJson.decodeFromString(row[TemplateCatalogsTable.exerciseModulesJson]),
                    ),
            )
        }

    internal fun markCatalogRefreshFailure(
        courseId: Long,
        sourceUrl: String,
        checkedAt: Long,
        errorCode: String,
    ): CatalogSnapshot? =
        transaction(db) {
            if (!lockCourseConfiguration(courseId, sourceUrl)) return@transaction null
            val old =
                TemplateCatalogsTable
                    .selectAll()
                    .where { TemplateCatalogsTable.courseId eq courseId }
                    .singleOrNull()
            val state =
                if (old == null || old[TemplateCatalogsTable.sourceUrl] != sourceUrl) {
                    TemplateCatalogState.ERROR
                } else {
                    TemplateCatalogState.STALE
                }
            val mappings: Map<Long, Map<String, String>> =
                if (old == null || state == TemplateCatalogState.ERROR) {
                    emptyMap()
                } else {
                    manifestJson.decodeFromString(old[TemplateCatalogsTable.exerciseModulesJson])
                }
            val generation = (old?.get(TemplateCatalogsTable.generation) ?: 0) + 1
            if (state == TemplateCatalogState.ERROR) deleteCourseRows(courseId)
            upsertCatalog(
                CatalogRecord(
                    courseId = courseId,
                    sourceUrl = sourceUrl,
                    generation = generation,
                    state = state,
                    checkedAt = checkedAt,
                    successfulAt = old?.get(TemplateCatalogsTable.lastSuccessfulCheckAt),
                    errorCode = errorCode,
                    mappings = mappings,
                ),
            )
            CatalogSnapshot(generation, state, mappings)
        }

    internal fun replaceWithCatalogError(
        courseId: Long,
        sourceUrl: String,
        checkedAt: Long,
        errorCode: String,
    ): CatalogSnapshot? =
        transaction(db) {
            if (!lockCourseConfiguration(courseId, sourceUrl)) return@transaction null
            val oldGeneration =
                TemplateCatalogsTable
                    .selectAll()
                    .where { TemplateCatalogsTable.courseId eq courseId }
                    .singleOrNull()
                    ?.get(TemplateCatalogsTable.generation) ?: 0
            deleteCourseRows(courseId)
            upsertCatalog(
                CatalogRecord(
                    courseId = courseId,
                    sourceUrl = sourceUrl,
                    generation = oldGeneration + 1,
                    state = TemplateCatalogState.ERROR,
                    checkedAt = checkedAt,
                    successfulAt = null,
                    errorCode = errorCode,
                    mappings = emptyMap(),
                ),
            )
            CatalogSnapshot(oldGeneration + 1, TemplateCatalogState.ERROR, emptyMap())
        }

    internal fun replaceCatalog(
        courseId: Long,
        sourceUrl: String,
        checkedAt: Long,
        manifest: TemplateManifest,
        validModuleUrls: Set<String>,
    ): CatalogSnapshot? =
        transaction(db) {
            if (!lockCourseConfiguration(courseId, sourceUrl)) return@transaction null
            val previous =
                TemplateCatalogsTable
                    .selectAll()
                    .where { TemplateCatalogsTable.courseId eq courseId }
                    .singleOrNull()
            val generation = (previous?.get(TemplateCatalogsTable.generation) ?: 0) + 1
            val previousModules =
                TemplateModulesTable
                    .selectAll()
                    .where { TemplateModulesTable.courseId eq courseId }
                    .associateBy { it[TemplateModulesTable.moduleName] }
            val incomingNames = manifest.modules.mapTo(mutableSetOf()) { it.name }
            (previousModules.keys - incomingNames).forEach { name ->
                TemplateFilesTable.deleteWhere {
                    (TemplateFilesTable.courseId eq courseId) and (TemplateFilesTable.moduleName eq name)
                }
                TemplateModulesTable.deleteWhere {
                    (TemplateModulesTable.courseId eq courseId) and (TemplateModulesTable.moduleName eq name)
                }
            }
            manifest.modules.forEach { descriptor ->
                upsertModule(courseId, descriptor, descriptor.name in validModuleUrls, previousModules)
            }
            upsertCatalog(
                CatalogRecord(
                    courseId = courseId,
                    sourceUrl = sourceUrl,
                    generation = generation,
                    state = TemplateCatalogState.READY,
                    checkedAt = checkedAt,
                    successfulAt = checkedAt,
                    errorCode = null,
                    mappings = manifest.exerciseModules,
                ),
            )
            CatalogSnapshot(generation, TemplateCatalogState.READY, manifest.exerciseModules)
        }

    internal fun loadModule(
        courseId: Long,
        moduleName: String,
    ): PersistedModule? =
        transaction(db) {
            val row =
                TemplateModulesTable
                    .selectAll()
                    .where {
                        (TemplateModulesTable.courseId eq courseId) and (TemplateModulesTable.moduleName eq moduleName)
                    }.singleOrNull() ?: return@transaction null
            PersistedModule(
                descriptor =
                    TemplateModuleDescriptor(
                        name = moduleName,
                        url = row[TemplateModulesTable.desiredUrl],
                        version = row[TemplateModulesTable.desiredVersion],
                    ),
                activeDescriptorHash = row[TemplateModulesTable.activeDescriptorHash],
                retryAt = row[TemplateModulesTable.retryAt],
                state = TemplateModuleState.valueOf(row[TemplateModulesTable.state]),
            )
        }

    internal fun recordModuleFailure(
        courseId: Long,
        sourceUrl: String,
        extractionPolicy: TemplateExtractionPolicy,
        descriptor: TemplateModuleDescriptor,
        retryAt: Long,
    ) {
        transaction(db) {
            if (lockCourseConfiguration(courseId, sourceUrl, extractionPolicy)) {
                TemplateModulesTable.update({
                    (TemplateModulesTable.courseId eq courseId) and
                        (TemplateModulesTable.moduleName eq descriptor.name) and
                        (TemplateModulesTable.desiredDescriptorHash eq descriptor.descriptorHash)
                }) {
                    it[state] = TemplateModuleState.ERROR.name
                    it[TemplateModulesTable.retryAt] = retryAt
                    it[errorCode] = "DOWNLOAD_FAILED"
                }
            }
        }
    }

    internal fun activateModule(
        courseId: Long,
        sourceUrl: String,
        extractionPolicy: TemplateExtractionPolicy,
        generation: Long,
        descriptor: TemplateModuleDescriptor,
        files: List<StoredTemplateFile>,
    ): String? =
        transaction(db) {
            if (!lockCourseConfiguration(courseId, sourceUrl, extractionPolicy)) return@transaction null
            val catalog =
                TemplateCatalogsTable
                    .selectAll()
                    .where {
                        (TemplateCatalogsTable.courseId eq courseId) and
                            (TemplateCatalogsTable.generation eq generation)
                    }.forUpdate()
                    .singleOrNull() ?: return@transaction null
            if (catalog[TemplateCatalogsTable.sourceUrl] != sourceUrl) return@transaction null
            val module =
                TemplateModulesTable
                    .selectAll()
                    .where {
                        (TemplateModulesTable.courseId eq courseId) and
                            (TemplateModulesTable.moduleName eq descriptor.name) and
                            (TemplateModulesTable.desiredDescriptorHash eq descriptor.descriptorHash)
                    }.forUpdate()
                    .singleOrNull() ?: return@transaction null
            if (module[TemplateModulesTable.desiredUrl] != descriptor.url ||
                module[TemplateModulesTable.desiredVersion] != descriptor.version
            ) {
                return@transaction null
            }
            replaceFiles(courseId, descriptor, files)
            val activated =
                TemplateModulesTable.update({
                    (TemplateModulesTable.courseId eq courseId) and
                        (TemplateModulesTable.moduleName eq descriptor.name) and
                        (TemplateModulesTable.desiredDescriptorHash eq descriptor.descriptorHash)
                }) {
                    it[activeDescriptorHash] = descriptor.descriptorHash
                    it[state] = TemplateModuleState.READY.name
                    it[retryAt] = null
                    it[errorCode] = null
                }
            check(activated == 1) { "template descriptor changed during activation" }
            TemplateFilesTable.deleteWhere {
                (TemplateFilesTable.courseId eq courseId) and
                    (TemplateFilesTable.moduleName eq descriptor.name) and
                    (TemplateFilesTable.descriptorHash neq descriptor.descriptorHash)
            }
            descriptor.descriptorHash
        }

    internal fun loadMatchingFiles(
        courseId: Long,
        moduleName: String,
        descriptorHash: String,
        normalizedPaths: List<String>,
    ): Map<String, StoredTemplateFile> {
        if (normalizedPaths.isEmpty()) return emptyMap()
        val basenames = normalizedPaths.map { it.substringAfterLast('/') }.distinct()
        val pathHashes = normalizedPaths.map(::sha256)
        val files =
            transaction(db) {
                TemplateFilesTable
                    .selectAll()
                    .where {
                        (TemplateFilesTable.courseId eq courseId) and
                            (TemplateFilesTable.moduleName eq moduleName) and
                            (TemplateFilesTable.descriptorHash eq descriptorHash) and
                            (
                                (TemplateFilesTable.normalizedPathHash inList pathHashes) or
                                    (TemplateFilesTable.basename inList basenames)
                            )
                    }.map {
                        StoredTemplateFile(
                            it[TemplateFilesTable.normalizedPath],
                            it[TemplateFilesTable.basename],
                            it[TemplateFilesTable.content],
                            it[TemplateFilesTable.sha256],
                        )
                    }
            }
        val exact = files.associateBy(StoredTemplateFile::normalizedPath)
        val byBasename = files.groupBy(StoredTemplateFile::basename)
        return normalizedPaths
            .mapNotNull { path ->
                val match = exact[path] ?: byBasename[path.substringAfterLast('/')]?.singleOrNull()
                match?.let { path to it }
            }.toMap()
    }

    private fun upsertModule(
        courseId: Long,
        descriptor: TemplateModuleDescriptor,
        urlValid: Boolean,
        previousModules: Map<String, ResultRow>,
    ) {
        val old = previousModules[descriptor.name]
        val state =
            when {
                !urlValid -> TemplateModuleState.ERROR
                old?.get(TemplateModulesTable.activeDescriptorHash) == descriptor.descriptorHash -> TemplateModuleState.READY
                else -> TemplateModuleState.PENDING
            }
        TemplateModulesTable.upsert(onUpdateExclude = listOf(TemplateModulesTable.activeDescriptorHash)) {
            it[TemplateModulesTable.courseId] = courseId
            it[moduleName] = descriptor.name
            it[desiredUrl] = descriptor.url
            it[desiredVersion] = descriptor.version
            it[desiredDescriptorHash] = descriptor.descriptorHash
            it[activeDescriptorHash] = null
            it[TemplateModulesTable.state] = state.name
            it[retryAt] = null
            it[errorCode] = if (urlValid) null else "INVALID_URL"
        }
    }

    private data class CatalogRecord(
        val courseId: Long,
        val sourceUrl: String,
        val generation: Long,
        val state: TemplateCatalogState,
        val checkedAt: Long?,
        val successfulAt: Long?,
        val errorCode: String?,
        val mappings: Map<Long, Map<String, String>>,
    )

    private fun upsertCatalog(record: CatalogRecord) {
        TemplateCatalogsTable.upsert {
            it[TemplateCatalogsTable.courseId] = record.courseId
            it[TemplateCatalogsTable.sourceUrl] = record.sourceUrl
            it[TemplateCatalogsTable.generation] = record.generation
            it[TemplateCatalogsTable.state] = record.state.name
            it[lastCheckedAt] = record.checkedAt
            it[lastSuccessfulCheckAt] = record.successfulAt
            it[TemplateCatalogsTable.errorCode] = record.errorCode
            it[exerciseModulesJson] = manifestJson.encodeToString(record.mappings)
        }
    }

    private fun lockCourseConfiguration(
        courseId: Long,
        sourceUrl: String,
        extractionPolicy: TemplateExtractionPolicy? = null,
    ): Boolean {
        val row =
            CourseConfigsTable
                .selectAll()
                .where { CourseConfigsTable.courseId eq courseId }
                .forUpdate()
                .singleOrNull() ?: return false
        val configuration = manifestJson.decodeFromString<CourseConfiguration>(row[CourseConfigsTable.configuration])
        return configuration.courseConfigUrl == sourceUrl &&
            (extractionPolicy == null || CourseConfigurationValidator.templateExtractionPolicy(configuration) == extractionPolicy)
    }

    private fun replaceFiles(
        courseId: Long,
        descriptor: TemplateModuleDescriptor,
        files: List<StoredTemplateFile>,
    ) {
        TemplateFilesTable.deleteWhere {
            (TemplateFilesTable.courseId eq courseId) and
                (TemplateFilesTable.moduleName eq descriptor.name) and
                (TemplateFilesTable.descriptorHash eq descriptor.descriptorHash)
        }
        TemplateFilesTable.batchInsert(files) { file ->
            this[TemplateFilesTable.courseId] = courseId
            this[TemplateFilesTable.moduleName] = descriptor.name
            this[TemplateFilesTable.descriptorHash] = descriptor.descriptorHash
            this[TemplateFilesTable.normalizedPathHash] = sha256(file.normalizedPath)
            this[TemplateFilesTable.normalizedPath] = file.normalizedPath
            this[TemplateFilesTable.basename] = file.basename
            this[TemplateFilesTable.content] = file.content
            this[TemplateFilesTable.sha256] = file.sha256
        }
    }

    private fun deleteCourseRows(courseId: Long) {
        TemplateFilesTable.deleteWhere { TemplateFilesTable.courseId eq courseId }
        TemplateModulesTable.deleteWhere { TemplateModulesTable.courseId eq courseId }
        TemplateCatalogsTable.deleteWhere { TemplateCatalogsTable.courseId eq courseId }
    }
}
