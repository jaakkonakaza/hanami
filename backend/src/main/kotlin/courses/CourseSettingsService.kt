package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.IdentitySource
import fi.aalto.cs.hanami.auth.Role
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

internal data class CourseSettingsPersistence(
    val registry: CourseConfigurationRepository,
    val replacements: CourseReplacementStore,
    val databaseDispatcher: CoroutineDispatcher,
)

internal data class CourseSettingsUpstream(
    val identities: IdentitySource,
    val source: CourseSource,
    val templates: CourseTemplates,
)

internal data class CourseSettingsRuntime(
    val courses: CourseService,
    val invalidateManualGradingCourse: (Long) -> Unit,
    val invalidateCourseCaches: (Long) -> Unit,
)

/**
 * Owns course discovery, validation, replacement, and cache invalidation.
 *
 * Configuration replacement commits before related template, course, availability, and
 * manual-grading caches are invalidated.
 */
class CourseSettingsService internal constructor(
    persistence: CourseSettingsPersistence,
    upstream: CourseSettingsUpstream,
    runtime: CourseSettingsRuntime,
) {
    private val registry = persistence.registry
    private val replacements = persistence.replacements
    private val databaseDispatcher = persistence.databaseDispatcher
    private val source = upstream.source
    private val templates = upstream.templates
    private val courses = runtime.courses
    private val invalidateManualGradingCourse = runtime.invalidateManualGradingCourse
    private val invalidateCourseCaches = runtime.invalidateCourseCaches
    private val graderSettings = CourseGraderSettings(upstream.identities)

    data class UpstreamMetadata(
        val tags: List<ExternalCourseTag>,
        val ltiLoginUrl: String?,
    )

    suspend fun exists(courseId: Long): Boolean = withContext(databaseDispatcher) { registry.exists(courseId) }

    suspend fun get(courseId: Long): CourseEntry = withContext(databaseDispatcher) { registry.get(courseId) }

    suspend fun find(courseId: Long): CourseEntry? = withContext(databaseDispatcher) { registry.find(courseId) }

    suspend fun visibleCourses(
        identity: Identity,
        token: String,
        afterCourseId: Long? = null,
        limit: Int = DEFAULT_COURSE_PAGE_SIZE,
        search: String? = null,
    ): CoursesResponse {
        val alwaysVisibleCourseIds =
            identity.teacherCourses + identity.assistantCourses + identity.staffCourses
        val candidateCourseIds = alwaysVisibleCourseIds + identity.enrolledCourses
        val page =
            withContext(databaseDispatcher) {
                registry.visibleSummaries(
                    courseIds = candidateCourseIds,
                    alwaysVisibleCourseIds = alwaysVisibleCourseIds,
                    afterCourseId = afterCourseId,
                    limit = limit,
                    search = search,
                )
            }
        val visible =
            page.items.map { summary ->
                val role = identity.roleFor(summary.id)
                courses.visibleCourseEntry(summary, token, role)
            }
        return CoursesResponse(
            aplusUrl = courses.aplusWebUrl,
            courses = visible,
            nextCursor = page.nextCursor?.toString(),
        )
    }

    suspend fun publicCourses(
        afterCourseId: Long? = null,
        limit: Int = DEFAULT_COURSE_PAGE_SIZE,
        search: String? = null,
    ): AllCoursesResponse {
        val page =
            withContext(databaseDispatcher) {
                registry.publicSummaries(afterCourseId, limit, search)
            }
        val visible =
            page.items.map {
                AllCoursesResponse.Entry(it.id, it.slug, it.name, it.languages, it.ltiLoginUrl)
            }
        return AllCoursesResponse(
            aplusUrl = courses.aplusWebUrl,
            courses = visible,
            nextCursor = page.nextCursor?.toString(),
        )
    }

    suspend fun visibleCourse(
        identity: Identity,
        token: String,
        courseId: Long,
    ): CourseResponse? {
        val summary = withContext(databaseDispatcher) { registry.summary(courseId) } ?: return null
        val role = identity.roleFor(courseId)
        if (role < Role.STUDENT || (!summary.listed && role < Role.ASSISTANT)) return null
        return CourseResponse(
            aplusUrl = courses.aplusWebUrl,
            course = courses.visibleCourseEntry(summary, token, role),
        )
    }

    suspend fun publicCourseBySlug(slug: String): PublicCourseResponse? {
        val summary = withContext(databaseDispatcher) { registry.summaryBySlug(slug) }
        if (summary == null || !summary.listed) return null
        return PublicCourseResponse(
            aplusUrl = courses.aplusWebUrl,
            course =
                AllCoursesResponse.Entry(
                    summary.id,
                    summary.slug,
                    summary.name,
                    summary.languages,
                    summary.ltiLoginUrl,
                ),
        )
    }

    suspend fun visibleCourseBySlug(
        identity: Identity,
        token: String,
        slug: String,
    ): CourseResponse? {
        val summary = withContext(databaseDispatcher) { registry.summaryBySlug(slug) } ?: return null
        val role = identity.roleFor(summary.id)
        if (role < Role.STUDENT || (!summary.listed && role < Role.ASSISTANT)) return null
        return CourseResponse(
            aplusUrl = courses.aplusWebUrl,
            course = courses.visibleCourseEntry(summary, token, role),
        )
    }

    suspend fun discoverConfigurations(
        identity: Identity,
        afterCourseId: Long? = null,
        limit: Int = DEFAULT_COURSE_PAGE_SIZE,
        search: String? = null,
    ): CourseConfigurationDiscoveryResponse {
        val normalizedSearch = search?.let(::normalizeCourseSearch)
        val candidates =
            identity.teacherCourses
                .asSequence()
                .filter(Long::isJavaScriptSafePositiveInteger)
                .filter { afterCourseId == null || it > afterCourseId }
                .map { id -> id to identity.teacherCourseDetails[id] }
                .filter { (id, ref) ->
                    normalizedSearch.isNullOrBlank() ||
                        id.toString().contains(normalizedSearch) ||
                        ref?.let(::courseRefName)?.let(::normalizeCourseSearch)?.contains(normalizedSearch) == true ||
                        ref?.code?.let(::normalizeCourseSearch)?.contains(normalizedSearch) == true
                }.sortedBy { it.first }
                .take(limit + 1)
                .toList()
        val page = candidates.take(limit)
        val configured =
            withContext(databaseDispatcher) {
                registry.existingIds(page.map { it.first })
            }
        return CourseConfigurationDiscoveryResponse(
            courses =
                page.map { (id, ref) ->
                    CourseConfigurationDiscovery(
                        id = id,
                        name = ref?.let(::courseRefName) ?: "Course $id",
                        code = ref?.code,
                        htmlUrl = ref?.htmlUrl,
                        configured = id in configured,
                    )
                },
            nextCursor = if (candidates.size > limit) page.lastOrNull()?.first?.toString() else null,
        )
    }

    internal suspend fun courseForManualGradingExercise(exerciseId: Long): ManualGradingCourseReference? =
        withContext(databaseDispatcher) {
            registry.courseForManualGradingExercise(exerciseId)
        }

    suspend fun templateStatus(courseId: Long): TemplateCatalogStatus? {
        val course = find(courseId) ?: return null
        return templates.status(course)
    }

    suspend fun refreshTemplates(courseId: Long): TemplateCatalogStatus = templates.refresh(get(courseId))

    suspend fun configuredGraderByEmail(
        courseId: Long,
        email: String,
        token: String,
    ): ConfiguredGraderView = graderSettings.configuredByEmail(courseId, email, token)

    suspend fun configuredGraderProfiles(
        courseId: Long,
        userIds: List<Long>,
        token: String,
    ): List<ConfiguredGraderView> = graderSettings.configuredProfiles(courseId, userIds, token)

    fun exportGradersCsv(request: AuthorizedCourseRequest): String = graderSettings.exportCsv(request)

    suspend fun upstreamMetadata(
        courseId: Long,
        token: String,
    ): UpstreamMetadata =
        coroutineScope {
            val tags = async { source.tags(courseId, token) }
            val course = async { source.course(courseId, token) }
            UpstreamMetadata(tags.await(), source.discoverLtiLoginUrl(course.await().htmlUrl))
        }

    suspend fun create(configuration: CourseConfiguration): CourseEntry = withContext(databaseDispatcher) { registry.create(configuration) }

    suspend fun createCourse(
        identity: Identity,
        token: String,
        body: CourseConfigurationCreateBody,
        courseConfigUrlSpecified: Boolean,
    ): CourseEntry {
        validateInput(body.courseId in identity.teacherCourses) { "target course is not teacher-owned" }
        validateInput(body.copyFromCourseId == null || body.copyFromCourseId in identity.teacherCourses) {
            "source course is not teacher-owned"
        }
        validateInput(!exists(body.courseId)) { "course is already configured" }

        val targetName =
            identity.teacherCourseDetails[body.courseId]
                ?.let(::courseRefName)
                ?: "Course ${body.courseId}"
        val metadata = upstreamMetadata(body.courseId, token)
        val targetTags = metadata.tags.toCourseTags()
        val sourceConfiguration = body.copyFromCourseId?.let { get(it).configuration }
        val graders =
            graderSettings.verified(
                body.courseId,
                token,
                body.graders ?: sourceConfiguration?.graders.orEmpty(),
            )

        val configuration =
            if (sourceConfiguration == null) {
                CourseConfiguration(
                    id = body.courseId,
                    slug = body.slug ?: defaultCourseSlug(targetName, body.courseId),
                    name = body.name ?: targetName,
                    languages = body.languages ?: listOf("en"),
                    highlightLanguages = body.highlightLanguages,
                    listed = body.listed ?: true,
                    courseConfigUrl = body.courseConfigUrl,
                    templates = CourseTemplateSettings.automatic(),
                    ltiLoginUrl = metadata.ltiLoginUrl,
                    tags = targetTags,
                    visibleTagSlugs = body.visibleTagSlugs ?: targetTags.map { it.slug },
                    graders = graders,
                    manualGradingExercises = body.manualGradingExercises.orEmpty(),
                )
            } else {
                val targetTagSlugs = targetTags.mapTo(mutableSetOf()) { it.slug }
                val visibleTagSlugs = body.visibleTagSlugs ?: sourceConfiguration.visibleTagSlugs
                validateInput(visibleTagSlugs.all { it in targetTagSlugs }) {
                    "copied visible tags are not present on the target course"
                }
                validateInput(graders.flatMap { it.feedbackTags + it.gradingTags }.all { it in targetTagSlugs }) {
                    "copied grader tags are not present on the target course"
                }
                sourceConfiguration.copy(
                    id = body.courseId,
                    slug = body.slug ?: defaultCourseSlug(targetName, body.courseId),
                    name = body.name ?: targetName,
                    languages = body.languages ?: sourceConfiguration.languages,
                    highlightLanguages = body.highlightLanguages,
                    listed = body.listed ?: sourceConfiguration.listed,
                    courseConfigUrl = if (courseConfigUrlSpecified) body.courseConfigUrl else sourceConfiguration.courseConfigUrl,
                    ltiLoginUrl = metadata.ltiLoginUrl,
                    tags = targetTags,
                    visibleTagSlugs = visibleTagSlugs,
                    graders = graders,
                    manualGradingExercises = body.manualGradingExercises.orEmpty(),
                )
            }
        return create(configuration)
    }

    suspend fun updateSettings(
        request: AuthorizedCourseRequest,
        document: VersionedCourseConfiguration,
    ): CourseEntry {
        registry.validate(document.configuration())
        val knownTags = request.entry.tags
        val knownSlugs = knownTags.mapTo(mutableSetOf()) { it.slug }
        val visibleSlugs = document.visibleTagSlugs.filter { it in knownSlugs }
        val normalized =
            document.configuration().copy(
                tags = knownTags,
                visibleTagSlugs = visibleSlugs,
                graders =
                    document.graders.map { grader ->
                        grader.copy(
                            feedbackTags = grader.feedbackTags.filter { it in knownSlugs && it in visibleSlugs },
                            gradingTags = grader.gradingTags.filter { it in knownSlugs && it in visibleSlugs },
                        )
                    },
                ltiLoginUrl = request.entry.ltiLoginUrl,
            )
        return replaceValidated(request.entry.id, request.token, document.revision, normalized)
    }

    suspend fun refreshFromUpstream(
        request: AuthorizedCourseRequest,
        expectedRevision: Long,
    ): CourseEntry {
        source.invalidateCourse(request.entry.id)
        val (metadata, graders) =
            coroutineScope {
                val metadata = async { upstreamMetadata(request.entry.id, request.token) }
                val graders = async { graderSettings.verified(request.entry.id, request.token, request.entry.graders) }
                metadata.await() to graders.await()
            }
        return replace(
            request.entry.id,
            expectedRevision,
            request.entry.refreshedFromAplus(metadata.tags, metadata.ltiLoginUrl).copy(graders = graders),
        )
    }

    suspend fun importGraders(
        request: AuthorizedCourseRequest,
        expectedRevision: Long,
        rows: List<List<String>>,
    ): CourseEntry {
        val graders = graderSettings.imported(request, rows)
        return replace(
            request.entry.id,
            expectedRevision,
            request.entry.configuration.copy(graders = graders),
        )
    }

    suspend fun replace(
        courseId: Long,
        expectedRevision: Long,
        configuration: CourseConfiguration,
    ): CourseEntry =
        withContext(databaseDispatcher) {
            val result = replacements.replace(courseId, expectedRevision, configuration)
            if (result.templateCatalogInvalidated) templates.invalidateCourse(courseId)
            invalidateCourseCaches(courseId)
            result.course
        }

    suspend fun replaceValidated(
        courseId: Long,
        token: String,
        expectedRevision: Long,
        configuration: CourseConfiguration,
    ): CourseEntry {
        val normalized = registry.validate(configuration)
        val verified = normalized.copy(graders = graderSettings.verified(courseId, token, normalized.graders))
        return replace(courseId, expectedRevision, verified)
    }

    suspend fun delete(
        courseId: Long,
        expectedRevision: Long,
    ): Boolean =
        withContext(databaseDispatcher) {
            replacements.delete(courseId, expectedRevision).also { deleted ->
                if (deleted) {
                    templates.invalidateCourse(courseId)
                    invalidateManualGradingCourse(courseId)
                    invalidateCourseCaches(courseId)
                }
            }
        }
}

private fun CourseService.visibleCourseEntry(
    summary: CourseSummaryProjection,
    token: String,
    role: Role,
): CoursesResponse.Entry =
    CoursesResponse.Entry(
        id = summary.id,
        slug = summary.slug,
        name = summary.name,
        languages = summary.languages,
        highlightLanguages = summary.highlightLanguages,
        role = role,
        available = cachedOrOptimisticAvailability(summary.id, token),
    )

internal const val DEFAULT_COURSE_PAGE_SIZE = 100
internal const val MAX_COURSE_PAGE_SIZE = 200
internal const val MAX_COURSE_SEARCH_CHARS = 100
