package fi.aalto.cs.hanami.courseconfig

import fi.aalto.cs.aplus.courseconfig.ConfigVersion
import fi.aalto.cs.aplus.courseconfig.CourseConfig
import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher

object CourseConfigLoader {
    suspend fun fetch(
        url: String,
        fetcher: OutboundResourceFetcher,
    ): CourseConfig.Document = deserialize(fetcher.fetch(url, MAX_BYTES, FETCH_TIMEOUT_MILLIS).decodeToString())

    fun deserialize(json: String): CourseConfig.Document {
        val config =
            try {
                CourseConfig.parse(json).also { document ->
                    document.modules.forEach { ConfigVersion.parse(it.version) }
                }
            } catch (error: IllegalArgumentException) {
                throw TemplateConfigValidationException(TemplateConfigValidationError.INVALID_DOCUMENT, error)
            }
        TemplateConfigValidation.requireValid(
            TemplateConfigValidation.Input(
                courseId = config.id,
                courseName = config.name,
                modules = config.modules,
                exerciseModules = config.exerciseModules,
                moduleName = CourseConfig.Module::name,
                moduleUrl = CourseConfig.Module::url,
                moduleVersion = CourseConfig.Module::version,
            ),
        )
        return config
    }

    private const val MAX_BYTES = 5 * 1024 * 1024
    private const val FETCH_TIMEOUT_MILLIS = 30_000L
}
