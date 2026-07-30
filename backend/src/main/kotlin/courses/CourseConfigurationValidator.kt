package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import kotlinx.serialization.json.Json
import java.net.URI

internal object CourseConfigurationValidator {
    const val MAX_NAME_CHARS = 100
    const val MAX_URL_CHARS = 2_048
    const val MAX_ENCODED_BYTES = 1_750_000
    const val MAX_LANGUAGES = 20
    const val MAX_HIGHLIGHT_LANGUAGES = 256
    const val MAX_TAGS = 256
    const val MAX_GRADERS = 256
    const val MAX_MANUAL_GRADING_EXERCISES = 2_048
    const val MAX_TAG_NAME_CHARS = 255
    const val MAX_TAG_DESCRIPTION_CHARS = 2_000
    const val MAX_TAG_COLOR_CHARS = 64
    const val MAX_TAG_SLUG_CHARS = 50
    const val MAX_GRADER_USERNAME_CHARS = 255
    const val MAX_GRADER_FULL_NAME_CHARS = 512
    const val MAX_GRADER_EMAIL_CHARS = 320

    val SLUG_PATTERN = Regex("^[a-z][a-z0-9-]{0,99}$")
    val LANGUAGE_SLUG = Regex("^[a-z]{2,20}$")
    val TAG_SLUG = Regex("^[a-z0-9][a-z0-9-]{0,49}$")
    val RESERVED_SLUGS =
        setOf("api", "auth", "courses", "preview", "privacy", "settings", "signin", "lti")

    private val templateExtensionPattern = Regex("^[a-z0-9][a-z0-9+#_-]{0,15}$")

    fun validate(
        configuration: CourseConfiguration,
        outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
        aplusOrigin: URI? = null,
    ): CourseConfiguration {
        check(
            configuration.schemaVersion == CourseConfiguration.CURRENT_SCHEMA_VERSION,
            "$.schemaVersion",
            "unsupported schemaVersion",
        )
        check(
            configuration.id in 1..JAVASCRIPT_MAX_SAFE_INTEGER,
            "$.id",
            "course id must be a positive safe integer",
        )
        check(SLUG_PATTERN.matches(configuration.slug), "$.slug", "invalid slug")
        check(configuration.slug !in RESERVED_SLUGS, "$.slug", "reserved slug")
        check(configuration.name.isNotBlank(), "$.name", "name must not be blank")
        check(configuration.name.length <= MAX_NAME_CHARS, "$.name", "name is too long")
        validateLanguages(configuration)
        validateHighlightLanguages(configuration)
        val courseConfigUrl = validateCourseConfigUrl(configuration.courseConfigUrl, outboundPolicy)
        val templates = normalizeTemplates(configuration.templates)
        val ltiLoginUrl = validateLtiLoginUrl(configuration.ltiLoginUrl, aplusOrigin)
        validateTagsAndGraders(configuration)
        check(
            configuration.manualGradingExercises.size <= MAX_MANUAL_GRADING_EXERCISES,
            "$.manualGradingExercises",
            "too many manual grading exercises",
        )
        check(
            configuration.manualGradingExercises.all { it in 1..JAVASCRIPT_MAX_SAFE_INTEGER },
            "$.manualGradingExercises",
            "manual grading exercise ids must be positive safe integers",
        )
        check(
            configuration.manualGradingExercises.distinct().size == configuration.manualGradingExercises.size,
            "$.manualGradingExercises",
            "manual grading exercise ids must be unique",
        )
        val normalized =
            configuration.copy(
                courseConfigUrl = courseConfigUrl,
                templates = templates,
                ltiLoginUrl = ltiLoginUrl,
            )
        check(
            json.encodeToString(normalized).toByteArray(Charsets.UTF_8).size <= MAX_ENCODED_BYTES,
            "$",
            "configuration is too large",
        )
        return normalized
    }

    fun effectiveTemplateExtensions(configuration: CourseConfiguration): List<String> =
        if (configuration.templates.automaticExtensions) {
            HighlightLanguageCatalog.extensionsFor(configuration.highlightLanguages)
        } else {
            configuration.templates.extensions
        }

    fun templateExtractionPolicy(configuration: CourseConfiguration) =
        TemplateExtractionPolicy(
            extensions = effectiveTemplateExtensions(configuration).toSet(),
            excludedPathSegments = configuration.templates.excludedPathSegments.toSet(),
        )

    private fun validateLanguages(configuration: CourseConfiguration) {
        check(configuration.languages.isNotEmpty(), "$.languages", "at least one language is required")
        check(configuration.languages.size <= MAX_LANGUAGES, "$.languages", "too many languages")
        check(
            configuration.languages.distinct().size == configuration.languages.size,
            "$.languages",
            "languages must be unique",
        )
        check(configuration.languages.all(LANGUAGE_SLUG::matches), "$.languages", "invalid language")
    }

    private fun validateHighlightLanguages(configuration: CourseConfiguration) {
        check(
            configuration.highlightLanguages.size <= MAX_HIGHLIGHT_LANGUAGES,
            "$.highlightLanguages",
            "too many highlight languages",
        )
        check(
            configuration.highlightLanguages.distinct().size == configuration.highlightLanguages.size,
            "$.highlightLanguages",
            "highlight languages must be unique",
        )
        check(
            configuration.highlightLanguages.all(HighlightLanguageCatalog.ids::contains),
            "$.highlightLanguages",
            "invalid highlight language",
        )
    }

    private fun validateCourseConfigUrl(
        value: String?,
        outboundPolicy: OutboundResourcePolicy,
    ): String? {
        val normalized = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
        check(normalized.length <= MAX_URL_CHARS, "$.courseConfigUrl", "courseConfigUrl is too long")
        try {
            outboundPolicy.validateUrl(normalized)
        } catch (error: IllegalArgumentException) {
            throw CourseConfigurationValidationException(
                "$.courseConfigUrl",
                error.message ?: "invalid courseConfigUrl",
                error,
            )
        }
        return normalized
    }

    private fun normalizeTemplates(settings: CourseTemplateSettings): CourseTemplateSettings {
        val extensions = settings.extensions.map { it.trim().removePrefix(".").lowercase() }.distinct()
        check(extensions.size <= 64, "$.templates.extensions", "templates.extensions may contain at most 64 entries")
        check(extensions.all(templateExtensionPattern::matches), "$.templates.extensions", "invalid template extension")
        check(
            !settings.automaticExtensions || extensions.isEmpty(),
            "$.templates.extensions",
            "templates.extensions must be empty when automatic extensions are enabled",
        )
        val excludedSegments = settings.excludedPathSegments.map { it.trim().lowercase() }.distinct()
        check(
            excludedSegments.size <= 64,
            "$.templates.excludedPathSegments",
            "templates.excludedPathSegments may contain at most 64 entries",
        )
        check(
            excludedSegments.all {
                it.isNotEmpty() && it.length <= 64 && it != "." && it != ".." && '/' !in it && '\\' !in it
            },
            "$.templates.excludedPathSegments",
            "invalid excluded template path segment",
        )
        return CourseTemplateSettings(settings.automaticExtensions, extensions, excludedSegments)
    }

    private fun validateLtiLoginUrl(
        value: String?,
        aplusOrigin: URI?,
    ): String? {
        val normalized = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
        check(normalized.length <= MAX_URL_CHARS, "$.ltiLoginUrl", "ltiLoginUrl is too long")
        val uri = URI(normalized).normalize()
        check(uri.scheme.equals("http", true) || uri.scheme.equals("https", true), "$.ltiLoginUrl", "ltiLoginUrl must be http(s)")
        check(!uri.host.isNullOrBlank(), "$.ltiLoginUrl", "ltiLoginUrl must have a host")
        check(
            uri.userInfo == null && uri.query == null && uri.fragment == null,
            "$.ltiLoginUrl",
            "ltiLoginUrl must not contain user info, a query, or a fragment",
        )
        check(
            Regex("/lti-login/[0-9]+/?$").containsMatchIn(uri.path),
            "$.ltiLoginUrl",
            "ltiLoginUrl must identify an A+ LTI login endpoint",
        )
        if (aplusOrigin != null) {
            val origin = URI(uri.scheme, null, uri.host, uri.port, null, null, null)
            check(origin == aplusOrigin, "$.ltiLoginUrl", "ltiLoginUrl must use the configured A+ origin")
        }
        return uri.toString()
    }

    private fun validateTagsAndGraders(configuration: CourseConfiguration) {
        check(configuration.tags.size <= MAX_TAGS, "$.tags", "too many tags")
        check(
            configuration.tags
                .map { it.slug }
                .distinct()
                .size == configuration.tags.size,
            "$.tags",
            "tag slugs must be unique",
        )
        check(configuration.tags.all { TAG_SLUG.matches(it.slug) }, "$.tags", "invalid tag slug")
        configuration.tags.forEachIndexed { index, tag ->
            val path = "$.tags[$index]"
            check(tag.name.isNotBlank(), "$path.name", "tag name must not be blank")
            check(tag.name.length <= MAX_TAG_NAME_CHARS, "$path.name", "tag name is too long")
            check(
                tag.description.length <= MAX_TAG_DESCRIPTION_CHARS,
                "$path.description",
                "tag description is too long",
            )
            check(tag.color.length <= MAX_TAG_COLOR_CHARS, "$path.color", "tag color is too long")
        }
        val knownTags = configuration.tags.mapTo(mutableSetOf()) { it.slug }
        check(
            configuration.visibleTagSlugs.size <= MAX_TAGS,
            "$.visibleTagSlugs",
            "too many visible tags",
        )
        check(
            configuration.visibleTagSlugs.distinct().size == configuration.visibleTagSlugs.size,
            "$.visibleTagSlugs",
            "visible tag slugs must be unique",
        )
        check(configuration.visibleTagSlugs.all { it in knownTags }, "$.visibleTagSlugs", "visible tag is unknown")
        check(configuration.graders.size <= MAX_GRADERS, "$.graders", "too many graders")
        check(
            configuration.graders
                .map { it.userId }
                .distinct()
                .size == configuration.graders.size,
            "$.graders",
            "grader user ids must be unique",
        )
        configuration.graders.forEachIndexed { index, grader ->
            validateGrader(configuration, knownTags, index, grader)
        }
    }

    private fun validateGrader(
        configuration: CourseConfiguration,
        knownTags: Set<String>,
        index: Int,
        grader: CourseGrader,
    ) {
        val path = "$.graders[$index]"
        check(
            grader.userId in 1..JAVASCRIPT_MAX_SAFE_INTEGER,
            "$path.userId",
            "grader user id must be a positive safe integer",
        )
        check(
            grader.role == Role.ASSISTANT || grader.role == Role.TEACHER,
            "$path.role",
            "grader role must be assistant or teacher",
        )
        check(grader.languages.size <= MAX_LANGUAGES, "$path.languages", "too many grader languages")
        check(grader.languages.distinct().size == grader.languages.size, "$path.languages", "grader languages must be unique")
        check(grader.languages.all { it in configuration.languages }, "$path.languages", "grader language is not configured")
        check(grader.feedbackTags.size <= MAX_TAGS, "$path.feedbackTags", "too many grader feedback tags")
        check(grader.gradingTags.size <= MAX_TAGS, "$path.gradingTags", "too many grader grading tags")
        check(grader.feedbackTags.distinct().size == grader.feedbackTags.size, "$path.feedbackTags", "grader feedback tags must be unique")
        check(grader.gradingTags.distinct().size == grader.gradingTags.size, "$path.gradingTags", "grader grading tags must be unique")
        check(
            grader.feedbackTags.all { it in knownTags && it in configuration.visibleTagSlugs },
            "$path.feedbackTags",
            "grader feedback tag must be known and visible to assistants",
        )
        check(
            grader.gradingTags.all { it in knownTags && it in configuration.visibleTagSlugs },
            "$path.gradingTags",
            "grader grading tag must be known and visible to assistants",
        )
        check(grader.username.length <= MAX_GRADER_USERNAME_CHARS, "$path.username", "grader username is too long")
        check(
            grader.fullName == null || grader.fullName.length <= MAX_GRADER_FULL_NAME_CHARS,
            "$path.fullName",
            "grader full name is too long",
        )
        check(
            grader.email == null || grader.email.length <= MAX_GRADER_EMAIL_CHARS,
            "$path.email",
            "grader email is too long",
        )
    }

    private fun check(
        condition: Boolean,
        path: String,
        message: String,
    ) {
        if (!condition) throw CourseConfigurationValidationException(path, message)
    }

    private val json = Json { encodeDefaults = true }
}
