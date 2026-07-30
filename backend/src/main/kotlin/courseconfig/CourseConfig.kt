package fi.aalto.cs.hanami.courseconfig

import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

object CourseConfig {
    @Serializable
    data class Document(
        val id: String,
        val name: String,
        val modules: List<Module>,
        val exerciseModules: Map<Long, Map<String, String>>,
    )

    @Serializable
    data class Module(
        val name: String,
        val url: String,
        val version: Version = Version.DEFAULT,
    )

    suspend fun fetch(
        url: String,
        fetcher: OutboundResourceFetcher,
    ): Document =
        deserialize(
            fetcher.fetch(url, MAX_BYTES, FETCH_TIMEOUT_MILLIS).decodeToString(),
        )

    fun deserialize(json: String): Document {
        val config =
            try {
                serializer.decodeFromString<Document>(json)
            } catch (error: IllegalArgumentException) {
                throw TemplateConfigValidationException(
                    TemplateConfigValidationError.INVALID_DOCUMENT,
                    error,
                )
            }
        TemplateConfigValidation.requireValid(
            TemplateConfigValidation.Input(
                courseId = config.id,
                courseName = config.name,
                modules = config.modules,
                exerciseModules = config.exerciseModules,
                moduleName = Module::name,
                moduleUrl = Module::url,
                moduleVersion = { it.version.toString() },
            ),
        )
        return config
    }

    private val serializer = Json { ignoreUnknownKeys = true }
    private const val MAX_BYTES = 5 * 1024 * 1024
    private const val FETCH_TIMEOUT_MILLIS = 30_000L
}
