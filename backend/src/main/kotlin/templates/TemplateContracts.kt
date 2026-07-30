package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.courses.TemplateCatalogState
import fi.aalto.cs.hanami.encoding.LengthPrefixedFields

internal enum class TemplateModuleState { PENDING, READY, ERROR }

data class TemplateManifest(
    val courseId: String,
    val modules: List<TemplateModuleDescriptor>,
    val exerciseModules: Map<Long, Map<String, String>>,
)

data class TemplateModuleDescriptor(
    val name: String,
    val url: String,
    val version: String,
) {
    val descriptorHash: String =
        sha256(
            LengthPrefixedFields.encodeUtf8(
                TEMPLATE_MODULE_DESCRIPTOR_DOMAIN,
                url,
                version,
            ),
        )
}

internal data class CatalogSnapshot(
    val generation: Long,
    val state: TemplateCatalogState,
    val exerciseModules: Map<Long, Map<String, String>>,
)

internal data class PersistedCatalog(
    val sourceUrl: String,
    val lastSuccessfulCheckAt: Long?,
    val snapshot: CatalogSnapshot,
)

internal data class PersistedModule(
    val descriptor: TemplateModuleDescriptor,
    val activeDescriptorHash: String?,
    val retryAt: Long?,
    val state: TemplateModuleState,
)

data class StoredTemplateFile(
    val normalizedPath: String,
    val basename: String,
    val content: String,
    val sha256: String,
)

private const val TEMPLATE_MODULE_DESCRIPTOR_DOMAIN = "template-module-descriptor/v1"
