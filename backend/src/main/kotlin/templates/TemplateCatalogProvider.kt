package fi.aalto.cs.hanami.templates

import fi.aalto.cs.aplus.courseconfig.ConfigVersion
import fi.aalto.cs.aplus.courseconfig.CourseConfig
import fi.aalto.cs.hanami.courseconfig.CourseConfigLoader
import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.outbound.ValidatingOutboundResourceFetcher

/**
 * Fetches a course template manifest and its module archives within caller-supplied deadlines.
 *
 * Implementations must apply the shared outbound URL, redirect, and byte-limit policies.
 */
interface TemplateCatalogProvider : AutoCloseable {
    /** Returns the validated manifest at [sourceUrl]. */
    suspend fun manifest(
        sourceUrl: String,
        timeoutMillis: Long,
    ): TemplateManifest

    /** Returns the bounded archive described by [descriptor]. */
    suspend fun archive(
        descriptor: TemplateModuleDescriptor,
        timeoutMillis: Long,
    ): ByteArray

    override fun close() {}
}

internal class CourseConfigZipTemplateProvider(
    outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
    private val fetcher: OutboundResourceFetcher = ValidatingOutboundResourceFetcher(outboundPolicy),
) : TemplateCatalogProvider {
    override suspend fun manifest(
        sourceUrl: String,
        timeoutMillis: Long,
    ): TemplateManifest {
        val bytes = fetcher.fetch(sourceUrl, MAX_TEMPLATE_MANIFEST_BYTES, timeoutMillis)
        val config = CourseConfigLoader.deserialize(decodeUtf8(bytes))
        return TemplateManifest(
            courseId = config.id,
            modules = config.modules.map { TemplateModuleDescriptor(it.name, it.url, ConfigVersion.parse(it.version).toString()) },
            exerciseModules = config.exerciseModules,
        )
    }

    override suspend fun archive(
        descriptor: TemplateModuleDescriptor,
        timeoutMillis: Long,
    ): ByteArray = fetcher.fetch(descriptor.url, MAX_TEMPLATE_ARCHIVE_BYTES, timeoutMillis)

    override fun close() {
        fetcher.close()
    }
}
