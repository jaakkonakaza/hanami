package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.*
import fi.aalto.cs.hanami.courses.ExternalCourseTag
import fi.aalto.cs.hanami.courses.refreshedFromAplus
import fi.aalto.cs.hanami.grading.*
import fi.aalto.cs.hanami.grading.CourseAssignmentRow
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityRegistration
import fi.aalto.cs.hanami.manualgrading.ManualGradingOrigin
import fi.aalto.cs.hanami.persistence.ExposedCourseReplacementStore
import fi.aalto.cs.hanami.templates.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseConfigurationPersistenceTest : DatabaseTestSupport() {
    @Test
    fun `course mutation is serialized with assessment publication`() =
        runBlocking {
            val database = testDatabase("course-publication-fence-${java.util.UUID.randomUUID()}")
            val services = testServices(options = TestServiceOptions(database = database))
            val original = services.courseSettings.get(1)
            val rubric = persistTestRubric(database)
            val assessments = AssessmentStore(database)
            val assessmentRevision =
                assessments
                    .put(
                        courseId = 1,
                        exerciseId = 100,
                        studentId = 12,
                        assessment = Assessment(feedbackLanguage = "en").versionedWith(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 10,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                assessments.claimForSend(
                    1,
                    100,
                    12,
                    assessmentRevision,
                    "course-fence",
                    allowExpiredTakeover = false,
                    manualSubmissionId = null,
                    expectedCourseRevision = original.revision,
                ),
            )

            assertFailsWith<CoursePublicationInProgressException> {
                services.courseSettings.replace(
                    1,
                    original.revision,
                    original.configuration.copy(name = "Blocked replacement"),
                )
            }
            assertFailsWith<CoursePublicationInProgressException> {
                services.courseSettings.delete(1, original.revision)
            }

            assertTrue(assessments.releaseSendClaim(1, 100, 12, assessmentRevision, "course-fence"))
            val replaced =
                services.courseSettings.replace(
                    1,
                    original.revision,
                    original.configuration.copy(name = "Allowed replacement"),
                )
            assertEquals(
                AssessmentSendClaimOutcome.COURSE_CHANGED,
                assessments.claimForSend(
                    1,
                    100,
                    12,
                    assessmentRevision,
                    "stale-course",
                    allowExpiredTakeover = false,
                    manualSubmissionId = null,
                    expectedCourseRevision = original.revision,
                ),
            )
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                assessments.claimForSend(
                    1,
                    100,
                    12,
                    assessmentRevision,
                    "current-course",
                    allowExpiredTakeover = false,
                    manualSubmissionId = null,
                    expectedCourseRevision = replaced.revision,
                ),
            )
            assertTrue(assessments.releaseSendClaim(1, 100, 12, assessmentRevision, "current-course"))
            services.close()
        }

    @Test
    fun `replacement clears course cache and assignments for removed graders`() =
        runBlocking {
            val database = testDatabase("replace-course-${java.util.UUID.randomUUID()}")
            val services = testServices(options = TestServiceOptions(database = database))
            val assignments = GradingAssignmentStore(database)
            val original = services.courseSettings.get(1)
            val withGrader =
                services.courseSettings.replace(
                    1,
                    original.revision,
                    original.configuration.copy(graders = listOf(CourseGrader(11, listOf("en")))),
                )
            assignments.bulkSet(
                1,
                100,
                listOf(12L to 11L),
                byUserId = 10,
                expectedCourseRevision = withGrader.revision,
            )
            val cacheRequest = teacherRequest(withGrader)
            services.courseService.students(cacheRequest)
            assertTrue(services.courseService.hasCachedRoster(cacheRequest))

            services.courseSettings.replace(
                1,
                withGrader.revision,
                withGrader.configuration.copy(graders = emptyList()),
            )

            assertNull(assignments.get(1, 100, 12))
            assertFalse(services.courseService.hasCachedRoster(cacheRequest))
        }

    @Test
    fun `failed replacement keeps removed grader assignments`() =
        runBlocking {
            val database = testDatabase("failed-replace-${java.util.UUID.randomUUID()}")
            val services = testServices(options = TestServiceOptions(database = database))
            val assignments = GradingAssignmentStore(database)
            val original = services.courseSettings.get(1)
            val configured =
                services.courseSettings.replace(
                    1,
                    original.revision,
                    original.configuration.copy(graders = listOf(CourseGrader(11, listOf("en")))),
                )
            assignments.bulkSet(
                1,
                100,
                listOf(12L to 11L),
                byUserId = 10,
                expectedCourseRevision = configured.revision,
            )

            assertFailsWith<RevisionConflictException> {
                services.courseSettings.replace(
                    1,
                    configured.revision - 1,
                    configured.configuration.copy(graders = emptyList()),
                )
            }

            assertEquals(GradingAssignment(12, 11), assignments.get(1, 100, 12))
        }

    @Test
    fun `stale replacement does not invalidate the persisted template catalog`() =
        runBlocking {
            val configuration =
                testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/original.json")
            val database = testDatabase("stale-template-replace-${java.util.UUID.randomUUID()}")
            val services =
                testServices(
                    configuration = configuration,
                    options = TestServiceOptions(database = database, templateProvider = emptyTemplateProvider()),
                )
            assertEquals(TemplateCatalogState.READY, services.courseSettings.refreshTemplates(1).state)
            val original = services.courseSettings.get(1)
            val updated =
                services.courseSettings.replace(
                    1,
                    original.revision,
                    original.configuration.copy(name = "Current settings"),
                )

            assertFailsWith<RevisionConflictException> {
                services.courseSettings.replace(
                    1,
                    original.revision,
                    original.configuration.copy(courseConfigUrl = "https://templates.test/stale.json"),
                )
            }

            assertEquals(updated, services.courseSettings.get(1))
            assertEquals(TemplateCatalogState.READY, services.courseSettings.templateStatus(1)?.state)
            services.close()
        }

    @Test
    fun `template invalidation failure rolls back the course replacement`() =
        runBlocking {
            val configuration =
                testCourseConfiguration().copy(courseConfigUrl = "https://templates.test/original.json")
            val database = testDatabase("failed-template-replace-${java.util.UUID.randomUUID()}")
            val courses = CourseConfigurationRepository(database)
            val original = courses.create(configuration)
            val templateRepository = TemplateCatalogRepository(database)
            val templates =
                testCourseTemplateService(
                    templateRepository,
                    emptyTemplateProvider(),
                    testDatabaseDispatcher(database),
                    testRefreshDispatcher,
                )
            assertEquals(TemplateCatalogState.READY, templates.refresh(original).state)
            val replacements =
                ExposedCourseReplacementStore(database, courses) { courseId ->
                    TemplateCatalogsTable.deleteWhere { TemplateCatalogsTable.courseId eq courseId }
                    error("injected invalidation failure")
                }

            assertFailsWith<IllegalStateException> {
                replacements.replace(
                    1,
                    original.revision,
                    original.configuration.copy(courseConfigUrl = "https://templates.test/replacement.json"),
                )
            }

            assertEquals(original, courses.get(1))
            assertEquals(TemplateCatalogState.READY, templates.status(original).state)
            templates.close()
        }

    @Test
    fun `deletion clears all course data before the id can be recreated`() =
        runBlocking {
            val provider =
                object : TemplateCatalogProvider {
                    override suspend fun manifest(
                        sourceUrl: String,
                        timeoutMillis: Long,
                    ) = TemplateManifest("1", emptyList(), emptyMap())

                    override suspend fun archive(
                        descriptor: TemplateModuleDescriptor,
                        timeoutMillis: Long,
                    ): ByteArray = error("empty manifest has no archives")
                }
            val configuration =
                testCourseConfiguration().copy(
                    courseConfigUrl = "https://templates.test/config.json",
                    graders = listOf(CourseGrader(11, listOf("en"))),
                    manualGradingExercises = listOf(100),
                )
            val database = testDatabase("delete-course-${java.util.UUID.randomUUID()}")
            val services =
                testServices(
                    configuration = configuration,
                    options = TestServiceOptions(database = database, templateProvider = provider),
                )
            val documents =
                fi.aalto.cs.hanami.feedback
                    .DocumentStore(database)
            val rubrics = RubricStore(database)
            val assessments = AssessmentStore(database)
            val assignments = GradingAssignmentStore(database)
            val document =
                (
                    documents.create(
                        1,
                        12,
                        10,
                        "{}",
                        expectedCourseRevision = 1,
                    ) as fi.aalto.cs.hanami.feedback.DocumentCreateStoreOutcome.Created
                ).record
            val rubric =
                Rubric("Review", Rubric.Type.POINTS, Rubric.Aggregation.SUM, listOf(Rubric.Category("Category0002", mapOf("en" to "Quality"), 10)))
            val rubricRevision =
                (
                    rubrics.put(
                        1,
                        100,
                        rubric,
                        10,
                        null,
                        1,
                    ) as RubricWriteOutcome.Saved
                ).revision
            assessments.put(
                courseId = 1,
                exerciseId = 100,
                studentId = 12,
                assessment =
                    Assessment(submissionId = 500, memberIds = listOf(12))
                        .versionedWith(VersionedRubric(rubric, rubricRevision)),
                status = AssessmentStatus.DRAFT,
                creatorUserId = 10,
                overwriteExisting = false,
                expectedRevision = null,
                expectedCourseRevision = 1,
            )
            assignments.bulkSet(
                1,
                100,
                listOf(12L to 11L),
                byUserId = 10,
                expectedCourseRevision = 1,
            )
            services.manualGrading!!.register(
                "test-manual-grading-registration-secret",
                ManualGradingCapabilityRegistration(
                    registrationKey = "delete-course-test",
                    courseId = 1,
                    courseRevision = 1,
                    exerciseId = 100,
                    submissionId = 500,
                    callbackUrl = "http://plus:8000/api/v2/submissions/500/grader",
                    capability = "secret",
                    archiveSha256 = "a".repeat(64),
                    filename = "submission.zip",
                    submitterIds = listOf(12),
                    origin = ManualGradingOrigin.SEEDED,
                    expiresAtMillis = System.currentTimeMillis() + 60_000,
                ),
            )
            assertEquals(
                TemplateCatalogState.READY,
                services.courseSettings.refreshTemplates(1).state,
            )
            val cacheRequest = teacherRequest(services.courseSettings.get(1))
            services.courseService.students(cacheRequest)
            assertTrue(services.courseService.hasCachedRoster(cacheRequest))

            assertFalse(services.courseSettings.delete(1, expectedRevision = 999))
            assertNotNull(documents.find(1, document.id))
            assertNotNull(rubrics.get(1, 100))
            assertNotNull(assessments.get(1, 100, 12))
            assertNotNull(assignments.get(1, 100, 12))
            assertTrue(
                services.manualGrading
                    .list("test-manual-grading-registration-secret", 1, null)
                    .items
                    .isNotEmpty(),
            )
            assertEquals(
                TemplateCatalogState.READY,
                services.courseSettings.templateStatus(1)?.state,
            )

            val entry = services.courseSettings.get(1)
            assertTrue(services.courseSettings.delete(1, entry.revision))
            val recreated = services.courseSettings.create(configuration)

            assertNull(documents.find(1, document.id))
            assertNull(rubrics.get(1, 100))
            assertNull(assessments.get(1, 100, 12))
            assertNull(assignments.get(1, 100, 12))
            assertEquals(
                emptyList(),
                services.manualGrading
                    .list("test-manual-grading-registration-secret", 1, null)
                    .items,
            )
            assertEquals(TemplateCatalogState.UNCONFIGURED, services.courseSettings.templateStatus(recreated.id)?.state)
            assertFalse(services.courseService.hasCachedRoster(cacheRequest))
        }

    @Test
    fun `A plus refresh prunes deleted tag references`() {
        val entry =
            CourseEntry(
                testCourseConfiguration().copy(
                    visibleTagSlugs = listOf("en", "group-a"),
                    graders = listOf(CourseGrader(11, listOf("en"), listOf("group-a"))),
                ),
                revision = 3,
            )
        val upstream =
            listOf(
                ExternalCourseTag("en", "English", "", "#fff", false),
            )

        val refreshed = entry.refreshedFromAplus(upstream, null)

        assertEquals(listOf("en"), refreshed.visibleTagSlugs)
        assertEquals(emptyList(), refreshed.graders.single().feedbackTags)
        assertNull(refreshed.ltiLoginUrl)
    }

    private fun emptyTemplateProvider() =
        object : TemplateCatalogProvider {
            override suspend fun manifest(
                sourceUrl: String,
                timeoutMillis: Long,
            ) = TemplateManifest("1", emptyList(), emptyMap())

            override suspend fun archive(
                descriptor: TemplateModuleDescriptor,
                timeoutMillis: Long,
            ): ByteArray = error("empty manifest has no archives")
        }
}
