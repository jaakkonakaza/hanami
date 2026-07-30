package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.aplus.internal.AplusCoursesApi
import fi.aalto.cs.hanami.aplus.internal.AplusExercisesApi
import fi.aalto.cs.hanami.aplus.internal.AplusSubmissionsApi
import fi.aalto.cs.hanami.aplus.internal.AplusUsersApi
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
import fi.aalto.cs.hanami.submissions.readSubmissionFile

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
            projectIdentity(AplusUsersApi.Users.Me().get(client, token), client)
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
                        AplusCoursesApi.Course(courseId).get(client, token),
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
                    AplusCoursesApi.Course
                        .UserTags(AplusCoursesApi.Course(courseId))
                        .get(client, token, CourseConfigurationValidator.MAX_TAGS)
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
                body = AplusSubmissionsApi.Submission(submissionId).getDetail(client, token),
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
                AplusExercisesApi.Exercise(exerciseId).getSummary(client, token),
            )
        }

    override suspend fun downloadFile(
        file: SubmissionFileReference,
        token: String,
        maxBytes: Int,
    ): ByteArray =
        authenticatedRead(token) {
            val response = client.get(file.url, token)
            try {
                readSubmissionFile(response, maxBytes)
            } finally {
                client.complete(response)
            }
        }

    override suspend fun gradingSubmissions(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): List<GradingSubmissionSummary> =
        authenticatedRead(token) {
            projectSubmissionData(
                AplusCoursesApi.Course
                    .SubmissionData(AplusCoursesApi.Course(courseId), exerciseId)
                    .get(client, token),
            ).submissions
        }

    override suspend fun submissionTags(
        courseId: Long,
        exerciseId: Long,
        token: String,
    ): Map<Long, List<String>> =
        authenticatedRead(token) {
            projectSubmissionData(
                AplusCoursesApi.Course
                    .SubmissionData(AplusCoursesApi.Course(courseId), exerciseId)
                    .get(client, token),
            ).tagsBySubmission
        }

    override suspend fun publish(
        token: String,
        grade: GradePublication,
    ) {
        AplusExercisesApi.Exercise.Submissions(AplusExercisesApi.Exercise(grade.exerciseId)).postGrade(
            client,
            token,
            AplusExercisesApi.Exercise.Submissions.GradePayload(
                studentsByUserId = grade.submitterIds,
                points = grade.points,
                feedback = grade.feedbackHtml,
                gradingData = grade.gradingData,
            ),
        )
    }

    override suspend fun confirmation(
        token: String,
        grade: GradePublication,
    ): GradeConfirmation? =
        authenticatedRead(token) {
            val submitterId = grade.submitterIds.firstOrNull() ?: return@authenticatedRead null
            val submissions =
                projectConfirmationBriefs(
                    AplusExercisesApi.Exercise.Submissions
                        .ByUser(
                            AplusExercisesApi.Exercise.Submissions(AplusExercisesApi.Exercise(grade.exerciseId)),
                            submitterId,
                        ).firstPage(client, token),
                )
            for (brief in submissions) {
                if (brief.grade != grade.points) continue
                val body =
                    try {
                        AplusSubmissionsApi.Submission(brief.id).getConfirmation(client, token)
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
                        // Sibling submissions can carry foreign or malformed grading data, so a
                        // candidate that fails projection cannot be the sought publication.
                        continue
                    }
                // A concurrent regrade can change the grade between the listing and the detail
                // fetch, which makes the candidate a non-match rather than invalid data.
                if (submission.grade != brief.grade) continue
                if (submission.publicationId != grade.publicationId) continue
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
