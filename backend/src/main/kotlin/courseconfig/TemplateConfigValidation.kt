package fi.aalto.cs.hanami.courseconfig

import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.outbound.OutboundResourceException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger

internal enum class TemplateConfigValidationError(
    val code: String,
) {
    INVALID_DOCUMENT("INVALID_DOCUMENT"),
    INVALID_COURSE_ID("INVALID_COURSE_ID"),
    INVALID_COURSE_NAME("INVALID_COURSE_NAME"),
    TOO_MANY_MODULES("TOO_MANY_MODULES"),
    DUPLICATE_MODULE_NAME("DUPLICATE_MODULE_NAME"),
    INVALID_MODULE_DESCRIPTOR("INVALID_MODULE_DESCRIPTOR"),
    TOO_MANY_EXERCISE_MAPPINGS("TOO_MANY_EXERCISE_MAPPINGS"),
    TOO_MANY_LANGUAGE_MAPPINGS("TOO_MANY_LANGUAGE_MAPPINGS"),
    INVALID_EXERCISE_MAPPING("INVALID_EXERCISE_MAPPING"),
}

internal class TemplateConfigValidationException(
    val validationError: TemplateConfigValidationError,
    cause: Throwable? = null,
) : OutboundResourceException(
        "outbound course configuration is invalid: ${validationError.code}",
        cause,
    )

internal object TemplateConfigValidation {
    const val MAX_COURSE_ID_CHARS = 64
    const val MAX_MODULES = 512
    const val MAX_MODULE_NAME_CHARS = 255
    const val MAX_MODULE_URL_CHARS = 2_048
    const val MAX_MODULE_VERSION_CHARS = 21 // "2147483647.2147483647"
    const val MAX_LANGUAGES = 20
    const val MAX_LANGUAGE_CHARS = 64
    const val MAX_EXERCISES = 2_048
    const val MAX_LANGUAGE_MAPPINGS = 10_000

    data class Input<T>(
        val courseId: String,
        val courseName: String? = null,
        val modules: List<T>,
        val exerciseModules: Map<Long, Map<String, String>>,
        val moduleName: (T) -> String,
        val moduleUrl: (T) -> String,
        val moduleVersion: (T) -> String,
    )

    fun <T> requireValid(input: Input<T>) {
        firstError(input)?.let { throw TemplateConfigValidationException(it) }
    }

    fun <T> firstError(input: Input<T>): TemplateConfigValidationError? {
        if (invalidText(input.courseId, MAX_COURSE_ID_CHARS)) {
            return TemplateConfigValidationError.INVALID_COURSE_ID
        }
        if (input.courseName?.let { invalidText(it, CourseStructureLimits.MAX_COURSE_CONFIG_NAME_CHARS) } == true) {
            return TemplateConfigValidationError.INVALID_COURSE_NAME
        }
        if (input.modules.size > MAX_MODULES) {
            return TemplateConfigValidationError.TOO_MANY_MODULES
        }
        val names = HashSet<String>(input.modules.size)
        input.modules.forEach { module ->
            val name = input.moduleName(module)
            val url = input.moduleUrl(module)
            val version = input.moduleVersion(module)
            if (invalidModuleDescriptor(name, url, version)) {
                return TemplateConfigValidationError.INVALID_MODULE_DESCRIPTOR
            }
            if (!names.add(name)) {
                return TemplateConfigValidationError.DUPLICATE_MODULE_NAME
            }
        }
        if (input.exerciseModules.size > MAX_EXERCISES) {
            return TemplateConfigValidationError.TOO_MANY_EXERCISE_MAPPINGS
        }
        var mappingCount = 0
        input.exerciseModules.forEach { (exerciseId, mappings) ->
            if (!exerciseId.isJavaScriptSafePositiveInteger()) {
                return TemplateConfigValidationError.INVALID_EXERCISE_MAPPING
            }
            if (mappings.size > MAX_LANGUAGES) {
                return TemplateConfigValidationError.TOO_MANY_LANGUAGE_MAPPINGS
            }
            mappingCount += mappings.size
            if (mappingCount > MAX_LANGUAGE_MAPPINGS) {
                return TemplateConfigValidationError.TOO_MANY_LANGUAGE_MAPPINGS
            }
            mappings.forEach { (language, module) ->
                if (invalidLanguage(language) || invalidText(module, MAX_MODULE_NAME_CHARS)) {
                    return TemplateConfigValidationError.INVALID_EXERCISE_MAPPING
                }
            }
        }
        return null
    }

    private fun invalidModuleDescriptor(
        name: String,
        url: String,
        version: String,
    ): Boolean =
        invalidText(name, MAX_MODULE_NAME_CHARS) ||
            invalidText(url, MAX_MODULE_URL_CHARS) ||
            invalidText(version, MAX_MODULE_VERSION_CHARS)

    private fun invalidLanguage(language: String): Boolean = invalidText(language, MAX_LANGUAGE_CHARS)

    private fun invalidText(
        value: String,
        maxChars: Int,
    ): Boolean = value.isBlank() || value.length > maxChars || value.any(Char::isISOControl)
}
