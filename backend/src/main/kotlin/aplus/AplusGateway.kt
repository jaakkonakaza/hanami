package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.GradeSubmissionRequest
import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.IdentitySource
import fi.aalto.cs.hanami.auth.InvalidTokenException
import fi.aalto.cs.hanami.auth.UserProfile
import fi.aalto.cs.hanami.concurrency.CacheEventListener
import fi.aalto.cs.hanami.concurrency.StaleCachePolicy
import fi.aalto.cs.hanami.concurrency.StaleCacheRuntime
import fi.aalto.cs.hanami.concurrency.StaleRefreshQueue
import fi.aalto.cs.hanami.concurrency.StaleWhileRevalidateCache
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.courses.CoursePoints
import fi.aalto.cs.hanami.courses.CourseSource
import fi.aalto.cs.hanami.courses.CourseStructure
import fi.aalto.cs.hanami.courses.DataFreshness
import fi.aalto.cs.hanami.courses.ExternalCourse
import fi.aalto.cs.hanami.courses.ExternalCourseTag
import fi.aalto.cs.hanami.courses.StudentBestSnapshot
import fi.aalto.cs.hanami.courses.StudentPointsSummary
import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.grading.GradeConfirmation
import fi.aalto.cs.hanami.grading.GradePublication
import fi.aalto.cs.hanami.grading.GradePublisher
import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import fi.aalto.cs.hanami.outbound.ValidatingOutboundResourceFetcher
import fi.aalto.cs.hanami.submissions.ExerciseRecord
import fi.aalto.cs.hanami.submissions.GradingSubmissionSummary
import fi.aalto.cs.hanami.submissions.SubmissionFileReference
import fi.aalto.cs.hanami.submissions.SubmissionRecord
import fi.aalto.cs.hanami.submissions.SubmissionSource
import java.util.HexFormat

private const val MAX_SUBMISSION_BODY_BYTES = 4 * 1024 * 1024
private const val MAX_EXERCISE_SUMMARY_BODY_BYTES = 64 * 1024
private const val MAX_CONFIRMATION_CANDIDATES = 100

internal class AplusGateway(
    private val client: AplusClient,
    private val settings: AplusGatewaySettings = AplusGatewaySettings(),
    private val refreshQueue: StaleRefreshQueue? = null,
    private val cacheEvents: (String, String) -> Unit = { _, _ -> },
    outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
    private val outboundResources: OutboundResourceFetcher = ValidatingOutboundResourceFetcher(outboundPolicy),
) : IdentitySource,
    CourseSource,
    SubmissionSource,
    GradePublisher,
    AutoCloseable {
    private data class StructureKey(
        val courseId: Long,
        val courseRevision: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private data class MetadataKey(
        val courseId: Long,
        val authorizationScope: AuthorizationScopeId,
    )

    private val profiles =
        AplusUserProfiles(
            aplus = client,
            settings =
                AplusProfileCacheSettings(
                    freshForMillis = settings.metadataFreshMillis,
                    maxAgeMillis = settings.metadataMaxAgeMillis,
                    maxEntries = settings.profileMaxEntries,
                    maxBytes = settings.metadataMaxBytesPerKind,
                ),
            runtime =
                AplusProfileCacheRuntime(
                    refreshQueue = refreshQueue,
                    cacheEvents = { cacheEvents("profile", it) },
                ),
        )
    private val structures =
        StaleWhileRevalidateCache<StructureKey, CourseStructureBase>(
            policy =
                StaleCachePolicy(
                    freshForMillis = settings.structureFreshMillis,
                    maxAgeMillis = settings.structureMaxAgeMillis,
                    maxEntries = settings.structureMaxEntries,
                    maxWeight = settings.structureMaxBytes,
                    weigh = CourseStructureBase::retainedWeightBytes,
                ),
            runtime = cacheRuntime("structure", refreshQueue, cacheEvents),
            partitionOf = StructureKey::authorizationScope,
        )
    private val courses =
        StaleWhileRevalidateCache<MetadataKey, ExternalCourse>(
            policy =
                metadataPolicy(
                    settings = settings,
                    weigh = ExternalCourse::retainedWeightBytes,
                ),
            runtime = cacheRuntime("course_metadata", refreshQueue, cacheEvents),
            partitionOf = MetadataKey::authorizationScope,
        )
    private val courseTags =
        StaleWhileRevalidateCache<MetadataKey, List<ExternalCourseTag>>(
            policy =
                metadataPolicy(
                    settings = settings,
                    weigh = List<ExternalCourseTag>::retainedTagWeightBytes,
                ),
            runtime = cacheRuntime("course_tags", refreshQueue, cacheEvents),
            partitionOf = MetadataKey::authorizationScope,
        )
    private val ltiLogins =
        StaleWhileRevalidateCache<String, LtiMetadata>(
            policy =
                metadataPolicy(
                    settings = settings,
                    weigh = LtiMetadata::retainedWeightBytes,
                ),
            runtime = cacheRuntime("lti_metadata", refreshQueue, cacheEvents),
        )

    private val unauthorizedListener =
        client.addUnauthorizedListener { token ->
            clearTokenCaches(token)
        }

    override val webUrl: String = client.webUrl

    override suspend fun currentIdentity(token: String): Identity =
        authenticatedRead(token) {
            projectIdentity(client.read(token, notifyUnauthorizedListeners = false) { it.me() }, client)
        }

    override suspend fun profile(
        userId: Long,
        token: String,
    ): UserProfile = authenticatedRead(token) { profiles.get(userId, token) }

    override suspend fun profileByExactEmail(
        email: String,
        token: String,
    ): UserProfile = authenticatedRead(token) { profiles.resolveExactEmail(email, token) }

    override suspend fun course(
        courseId: Long,
        token: String,
    ): ExternalCourse =
        authenticatedRead(token) {
            courses
                .get(MetadataKey(courseId, AuthorizationScopeId.fromToken(token))) {
                    projectExternalCourse(
                        courseId,
                        client.read(token) { it.course(courseId) },
                        client,
                    )
                }.value
        }

    override suspend fun tags(
        courseId: Long,
        token: String,
    ): List<ExternalCourseTag> =
        authenticatedRead(token) {
            courseTags
                .get(MetadataKey(courseId, AuthorizationScopeId.fromToken(token))) {
                    client
                        .read(token) { it.usertags(courseId, CourseConfigurationValidator.MAX_TAGS) }
                        .let(::projectExternalCourseTags)
                }.value
        }

    override suspend fun discoverLtiLoginUrl(courseHtmlUrl: String): String? {
        val projectedCourseUrl = projectCourseHtmlUrl(courseHtmlUrl, client)
        return ltiLogins
            .get(projectedCourseUrl) {
                projectLtiMetadata(
                    projectedCourseUrl,
                    discoverLtiLoginUrl(client, projectedCourseUrl, settings.ltiMenuLabel),
                    client,
                )
            }.value
            .loginUrl
    }

    override suspend fun students(
        entry: CourseEntry,
        token: String,
    ): List<StudentView> = authenticatedRead(token) { fetchStudents(client, token, entry) }

    override suspend fun studentsByIds(
        entry: CourseEntry,
        studentIds: Set<Long>,
        token: String,
    ): List<StudentView> =
        authenticatedRead(token) {
            fetchStudentsByIds(client, token, entry, studentIds)
        }

    override suspend fun studentPoints(
        courseId: Long,
        studentId: String,
        token: String,
    ): CoursePoints = authenticatedRead(token) { pointsData(client, token, courseId, studentId) }

    override suspend fun studentPointsSummary(
        courseId: Long,
        studentId: String,
        token: String,
    ): StudentPointsSummary = authenticatedRead(token) { fetchStudentPointsSummary(client, token, courseId, studentId) }

    override suspend fun courseStructure(
        entry: CourseEntry,
        lang: String,
        token: String,
    ): CourseStructure =
        authenticatedRead(token) {
            val cached =
                structures
                    .get(
                        StructureKey(
                            entry.id,
                            entry.revision,
                            AuthorizationScopeId.fromToken(token),
                        ),
                    ) {
                        buildCourseStructureBase(
                            client,
                            token,
                            entry,
                            outboundResources,
                            settings.exerciseFormConcurrency,
                        )
                    }
            val structure = localizeCourseStructure(entry, lang, cached.value)
            structure.copy(
                snapshot =
                    structure.snapshot.copy(
                        fetchedAtMillis = cached.fetchedAtMillis,
                        freshness = DataFreshness.valueOf(cached.freshness.name),
                        refreshing = cached.refreshing,
                        cacheDisposition = cached.disposition.name.lowercase(),
                    ),
            )
        }

    override fun invalidateCourse(courseId: Long) {
        structures.invalidateWhere { it.courseId == courseId }
        courses.invalidateWhere { it.courseId == courseId }
        courseTags.invalidateWhere { it.courseId == courseId }
        ltiLogins.clear()
    }

    override fun studentBestSnapshot(
        entry: CourseEntry,
        lang: String,
        studentId: String,
        structure: CourseStructure,
        points: CoursePoints,
    ): StudentBestSnapshot = mapStudentBestSnapshot(entry, lang, studentId, structure, points)

    override suspend fun submission(
        submissionId: Long,
        token: String,
    ): SubmissionRecord =
        authenticatedRead(token) {
            projectSubmissionDetail(
                body = client.read(token, maxBytes = MAX_SUBMISSION_BODY_BYTES) { it.submission(submissionId) },
                expectedSubmissionId = submissionId,
                validateUrl = client::validateAplusUrl,
            )
        }

    override suspend fun exercise(
        exerciseId: Long,
        token: String,
    ): ExerciseRecord =
        authenticatedRead(token) {
            projectExerciseSummary(
                exerciseId,
                client.read(token, maxBytes = MAX_EXERCISE_SUMMARY_BODY_BYTES) { it.exercise(exerciseId) },
            )
        }

    override suspend fun downloadFile(
        file: SubmissionFileReference,
        token: String,
        maxBytes: Int,
    ): ByteArray =
        authenticatedRead(token) {
            client.downloadFile(file.url, token, maxBytes)
        }

    override suspend fun gradingSubmissions(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): List<GradingSubmissionSummary> =
        authenticatedRead(token) {
            projectSubmissionData(
                client.read(token) { it.exerciseSubmissionData(courseId, exerciseId) },
            ).submissions
        }

    override suspend fun submissionTags(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): Map<Long, List<String>> =
        authenticatedRead(token) {
            projectSubmissionData(
                client.read(token) { it.exerciseSubmissionData(courseId, exerciseId) },
            ).tagsBySubmission
        }

    override suspend fun publish(
        token: String,
        grade: GradePublication,
    ) {
        client.write(token) {
            it.createGradedSubmission(
                grade.exerciseId,
                GradeSubmissionRequest(
                    grade.submitterIds,
                    grade.points,
                    grade.feedbackHtml + "\n" + publicationMarker(grade.publicationId),
                ),
            )
        }
    }

    override suspend fun confirmation(
        token: String,
        grade: GradePublication,
    ): GradeConfirmation? =
        authenticatedRead(token) {
            val submitterId = grade.submitterIds.firstOrNull() ?: return@authenticatedRead null
            val submissions =
                projectConfirmationBriefs(
                    client.read(token) {
                        it.latestExerciseSubmissions(grade.exerciseId, submitterId.toString(), MAX_CONFIRMATION_CANDIDATES)
                    },
                )
            for (brief in submissions) {
                if (brief.grade != grade.points) continue
                val body =
                    try {
                        client.read(token, maxBytes = MAX_SUBMISSION_BODY_BYTES) { it.submission(brief.id) }
                    } catch (_: AplusNotFoundException) {
                        continue
                    }
                val submission =
                    try {
                        projectGradeConfirmation(
                            body,
                            expectedSubmissionId = brief.id,
                            expectedExerciseId = grade.exerciseId,
                        )
                    } catch (_: AplusSubmissionValidationException) {
                        // Invalid sibling grading data cannot identify this publication.
                        // Unreadable confirmations propagate so the caller retains its send claim.
                        continue
                    }
                // A concurrent regrade can change the grade between the listing and the detail
                // fetch. The candidate no longer matches the publication.
                if (submission.grade != brief.grade) continue
                val identityMatches =
                    submission.publicationId == grade.publicationId ||
                        body.feedback?.endsWith(publicationMarker(grade.publicationId)) == true
                if (!identityMatches || body.grader == null ||
                    body.submitters.map { it.id }.toSet() != grade.submitterIds.toSet()
                ) {
                    continue
                }
                return@authenticatedRead GradeConfirmation(
                    submission.submissionId,
                    submission.status,
                    submission.grade,
                )
            }
            null
        }

    private suspend fun <T> authenticatedRead(
        token: String,
        block: suspend () -> T,
    ): T =
        try {
            block()
        } catch (_: AplusUnauthorizedException) {
            clearTokenCaches(token)
            throw InvalidTokenException()
        }

    private fun clearTokenCaches(token: String) {
        val scope = AuthorizationScopeId.fromToken(token)
        profiles.clearToken(token)
        structures.invalidatePartition(scope)
        courses.invalidatePartition(scope)
        courseTags.invalidatePartition(scope)
    }

    override fun close() {
        unauthorizedListener.close()
        structures.close()
        courses.close()
        courseTags.close()
        ltiLogins.close()
        profiles.close()
        outboundResources.close()
    }
}

private fun <V : Any> metadataPolicy(
    settings: AplusGatewaySettings,
    weigh: (V) -> Long,
) = StaleCachePolicy(
    freshForMillis = settings.metadataFreshMillis,
    maxAgeMillis = settings.metadataMaxAgeMillis,
    maxEntries = settings.metadataMaxEntriesPerKind,
    maxWeight = settings.metadataMaxBytesPerKind,
    weigh = weigh,
)

private fun cacheRuntime(
    name: String,
    refreshQueue: StaleRefreshQueue?,
    cacheEvents: (String, String) -> Unit,
) = StaleCacheRuntime(
    sharedRefreshQueue = refreshQueue,
    events = CacheEventListener { cacheEvents(name, it) },
)

// SubmissionCreateAndReviewForm accepts feedback and omits grading_data.
private fun publicationMarker(publicationId: String): String = "<!--hanami-publication:${HexFormat.of().formatHex(publicationId.toByteArray(Charsets.UTF_8))}-->"
