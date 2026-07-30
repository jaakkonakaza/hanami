package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.codequestions.CodeQuestionCourseUsageTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionMetrics
import fi.aalto.cs.hanami.codequestions.CodeQuestionRequestsTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionSettings
import fi.aalto.cs.hanami.codequestions.CodeQuestionStore
import fi.aalto.cs.hanami.codequestions.CodeQuestionUsage
import fi.aalto.cs.hanami.codequestions.CodeQuestionUsageTable
import fi.aalto.cs.hanami.codequestions.CreateCodeQuestionCommand
import fi.aalto.cs.hanami.codequestions.UploadedCodeQuestionFile
import fi.aalto.cs.hanami.codequestions.codeQuestionSummarySelect
import fi.aalto.cs.hanami.courses.CourseConfiguration
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.CourseGrader
import fi.aalto.cs.hanami.courses.CourseTemplateSettings
import fi.aalto.cs.hanami.courses.ManualGradingExerciseConflictException
import fi.aalto.cs.hanami.courses.RevisionConflictException
import fi.aalto.cs.hanami.grading.Assessment
import fi.aalto.cs.hanami.grading.AssessmentPublicationRecord
import fi.aalto.cs.hanami.grading.AssessmentPutOutcome
import fi.aalto.cs.hanami.grading.AssessmentSendClaimOutcome
import fi.aalto.cs.hanami.grading.AssessmentSendClaimRequest
import fi.aalto.cs.hanami.grading.AssessmentStatus
import fi.aalto.cs.hanami.grading.AssessmentStore
import fi.aalto.cs.hanami.grading.AssessmentWriteRequest
import fi.aalto.cs.hanami.grading.AssignmentWriteOutcome
import fi.aalto.cs.hanami.grading.AutoAssignmentPlanRow
import fi.aalto.cs.hanami.grading.GradingAssignment
import fi.aalto.cs.hanami.grading.GradingAssignmentStore
import fi.aalto.cs.hanami.grading.Rubric
import fi.aalto.cs.hanami.grading.RubricStore
import fi.aalto.cs.hanami.grading.RubricWriteOutcome
import fi.aalto.cs.hanami.grading.VersionedRubric
import fi.aalto.cs.hanami.manualgrading.CapabilityCipher
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityRegistration
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityStore
import fi.aalto.cs.hanami.manualgrading.ManualGradingDeliveryClaim
import fi.aalto.cs.hanami.manualgrading.ManualGradingDeliveryRequest
import fi.aalto.cs.hanami.manualgrading.ManualGradingOrigin
import fi.aalto.cs.hanami.manualgrading.ManualGradingState
import fi.aalto.cs.hanami.persistence.DatabaseSettings
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import fi.aalto.cs.hanami.persistence.ExposedCourseReplacementStore
import fi.aalto.cs.hanami.persistence.Persistence
import fi.aalto.cs.hanami.preferences.UserPreferencesPatch
import fi.aalto.cs.hanami.preferences.UserPreferencesStore
import fi.aalto.cs.hanami.templates.TemplateCatalogsTable
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun AssessmentStore.put(
    courseId: Long,
    exerciseId: Long,
    studentId: Long,
    assessment: Assessment,
    status: AssessmentStatus,
    creatorUserId: Long,
    overwriteExisting: Boolean,
    expectedRevision: String?,
    expectedRubricRevision: Long = requireNotNull(assessment.rubricRevision),
    expectedCourseRevision: Long,
): AssessmentPutOutcome =
    put(
        AssessmentWriteRequest(
            courseId = courseId,
            exerciseId = exerciseId,
            studentId = studentId,
            assessment = assessment,
            status = status,
            creatorUserId = creatorUserId,
            overwriteExisting = overwriteExisting,
            expectedRevision = expectedRevision,
            expectedRubricRevision = expectedRubricRevision,
            expectedCourseRevision = expectedCourseRevision,
        ),
    )

private fun AssessmentStore.claimForSend(
    courseId: Long,
    exerciseId: Long,
    studentId: Long,
    expectedRevision: String,
    owner: String,
    allowExpiredTakeover: Boolean,
    manualSubmissionId: Long?,
    expectedCourseRevision: Long,
): AssessmentSendClaimOutcome =
    claimForSend(
        AssessmentSendClaimRequest(
            courseId = courseId,
            exerciseId = exerciseId,
            studentId = studentId,
            expectedRevision = expectedRevision,
            owner = owner,
            allowExpiredTakeover = allowExpiredTakeover,
            manualSubmissionId = manualSubmissionId,
            expectedCourseRevision = expectedCourseRevision,
        ),
    )

private fun ManualGradingCapabilityStore.claimDelivery(
    registrationKey: String,
    courseId: Long,
    expectedCourseRevision: Long,
    points: Int,
    maxPoints: Int,
    payloadDigest: String,
    owner: String,
    leaseMillis: Long,
): ManualGradingDeliveryClaim? =
    claimDelivery(
        ManualGradingDeliveryRequest(
            registrationKey = registrationKey,
            courseId = courseId,
            expectedCourseRevision = expectedCourseRevision,
            points = points,
            maxPoints = maxPoints,
            payloadDigest = payloadDigest,
            owner = owner,
            leaseMillis = leaseMillis,
        ),
    )

class PostgresAtomicPersistenceIntegrationTest {
    @Test
    fun `code-question cleanup locks mixed-course quota rows in deterministic order`() {
        val courseIds = listOf(positiveId(), positiveId()).sorted()
        val now = 1_800_000_000_000L
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                val courses = CourseConfigurationRepository(firstHandle.database)
                val courseRevisions =
                    courseIds
                        .mapIndexed { index, courseId ->
                            courseId to
                                courses
                                    .create(course(courseId, uniqueSlug("ordered-cleanup-$index")))
                                    .revision
                        }.toMap()
                val store = CodeQuestionStore(firstHandle.database, Dispatchers.IO, nowMillis = { now })
                val requests =
                    listOf(courseIds[0], courseIds[1], courseIds[1], courseIds[0]).mapIndexed { index, courseId ->
                        val studentId = positiveId()
                        runBlocking {
                            store.create(
                                courseId,
                                Identity(
                                    userId = studentId,
                                    username = "cleanup-$index",
                                    fullName = null,
                                    email = null,
                                    teacherCourses = emptySet(),
                                    assistantCourses = emptySet(),
                                    staffCourses = emptySet(),
                                    enrolledCourses = setOf(courseId),
                                ),
                                CreateCodeQuestionCommand(
                                    title = "Cleanup $index",
                                    retentionDays = 1,
                                    files = listOf(uploadedFile("$index.py")),
                                ),
                                expectedCourseRevision = courseRevisions.getValue(courseId),
                            )
                        } to courseId
                    }
                val batches =
                    listOf(
                        listOf(requests[0], requests[1]),
                        listOf(requests[2], requests[3]),
                    )
                val readyToRelease = CountDownLatch(2)
                val handles = listOf(firstHandle, secondHandle)

                concurrently(2) { index ->
                    transaction(handles[index].database) {
                        val ids = batches[index].map { it.first.id }
                        val byId =
                            codeQuestionSummarySelect()
                                .where { CodeQuestionRequestsTable.id inList ids }
                                .associateBy { it[CodeQuestionRequestsTable.id] }
                        CodeQuestionRequestsTable.deleteWhere { id inList ids }
                        readyToRelease.countDown()
                        check(readyToRelease.await(10, TimeUnit.SECONDS)) {
                            "cleanup transactions did not reach quota release"
                        }
                        CodeQuestionUsage(CodeQuestionSettings(), CodeQuestionMetrics()).release(
                            ids.map(byId::getValue),
                            now,
                        )
                    }
                }

                transaction(firstHandle.database) {
                    assertTrue(
                        CodeQuestionCourseUsageTable
                            .selectAll()
                            .where { CodeQuestionCourseUsageTable.courseId inList courseIds }
                            .all {
                                it[CodeQuestionCourseUsageTable.activeRequests] == 0 &&
                                    it[CodeQuestionCourseUsageTable.activeFileBytes] == 0L
                            },
                    )
                }
            }
        }
    }

    @Test
    fun `course code-question quota is atomic across students and PostgreSQL connections`() {
        val courseId = positiveId()
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                val courseRevision =
                    CourseConfigurationRepository(firstHandle.database)
                        .create(course(courseId, uniqueSlug("code-question-course-quota")))
                        .revision
                val quota = CodeQuestionSettings(maxActiveFileBytesPerCourse = 500 * 1024L)
                val stores =
                    listOf(
                        CodeQuestionStore(firstHandle.database, Dispatchers.IO, settings = quota),
                        CodeQuestionStore(secondHandle.database, Dispatchers.IO, settings = quota),
                    )
                val results =
                    concurrently(2) { index ->
                        runCatching {
                            stores[index].create(
                                courseId,
                                Identity(
                                    userId = positiveId(),
                                    username = "student-$index",
                                    fullName = null,
                                    email = null,
                                    teacherCourses = emptySet(),
                                    assistantCourses = emptySet(),
                                    staffCourses = emptySet(),
                                    enrolledCourses = setOf(courseId),
                                ),
                                CreateCodeQuestionCommand(
                                    title = "Concurrent request $index",
                                    retentionDays = 7,
                                    files = listOf(uploadedFile("$index.py")),
                                ),
                                expectedCourseRevision = courseRevision,
                            )
                        }
                    }

                assertEquals(1, results.count(Result<*>::isSuccess))
                assertEquals(
                    1,
                    results.count { it.exceptionOrNull() is InputValidationException },
                )
                transaction(firstHandle.database) {
                    val usage =
                        CodeQuestionCourseUsageTable
                            .selectAll()
                            .where { CodeQuestionCourseUsageTable.courseId eq courseId }
                            .single()
                    assertEquals(500 * 1024L, usage[CodeQuestionCourseUsageTable.activeFileBytes])
                    assertEquals(1, usage[CodeQuestionCourseUsageTable.activeRequests])
                }
            }
        }
    }

    @Test
    fun `code-question cleanup releases many owners in one PostgreSQL batch`() {
        val courseId = positiveId()
        var now = 1_800_000_000_000L
        Persistence.connect(settings()).use { handle ->
            val courseRevision =
                CourseConfigurationRepository(handle.database)
                    .create(course(courseId, uniqueSlug("code-question-cleanup")))
                    .revision
            val store =
                CodeQuestionStore(
                    handle.database,
                    Dispatchers.IO,
                    nowMillis = { now },
                )
            repeat(50) { index ->
                val studentId = positiveId()
                runBlocking {
                    store.create(
                        courseId,
                        Identity(
                            userId = studentId,
                            username = "student-$index",
                            fullName = null,
                            email = null,
                            teacherCourses = emptySet(),
                            assistantCourses = emptySet(),
                            staffCourses = emptySet(),
                            enrolledCourses = setOf(courseId),
                        ),
                        CreateCodeQuestionCommand(
                            title = "Request $index",
                            retentionDays = 1,
                            files = listOf(uploadedFile("$index.py")),
                        ),
                        expectedCourseRevision = courseRevision,
                    )
                }
            }

            now += 86_400_000
            assertTrue(runBlocking { store.deleteExpired(1_000, Long.MAX_VALUE) }.deleted >= 50)
            transaction(handle.database) {
                val courseUsage =
                    CodeQuestionCourseUsageTable
                        .selectAll()
                        .where { CodeQuestionCourseUsageTable.courseId eq courseId }
                        .single()
                assertEquals(0, courseUsage[CodeQuestionCourseUsageTable.activeRequests])
                assertEquals(0L, courseUsage[CodeQuestionCourseUsageTable.activeFileBytes])
                assertEquals(
                    true,
                    CodeQuestionUsageTable
                        .selectAll()
                        .where { CodeQuestionUsageTable.courseId eq courseId }
                        .all {
                            it[CodeQuestionUsageTable.activeRequests] == 0 &&
                                it[CodeQuestionUsageTable.activeFileBytes] == 0L
                        },
                )
            }
        }
    }

    @Test
    fun `code-question quota is atomic across PostgreSQL connections`() {
        val courseId = positiveId()
        val studentId = positiveId()
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                val courseRevision =
                    CourseConfigurationRepository(firstHandle.database)
                        .create(course(courseId, uniqueSlug("code-question-quota")))
                        .revision
                val stores =
                    listOf(
                        CodeQuestionStore(firstHandle.database, Dispatchers.IO),
                        CodeQuestionStore(secondHandle.database, Dispatchers.IO),
                    )
                val identity =
                    Identity(
                        userId = studentId,
                        username = "student",
                        fullName = "Student",
                        email = "student@example.invalid",
                        teacherCourses = emptySet(),
                        assistantCourses = emptySet(),
                        staffCourses = emptySet(),
                        enrolledCourses = setOf(courseId),
                    )
                val results =
                    concurrently(2) { index ->
                        runCatching {
                            stores[index].create(
                                courseId,
                                identity,
                                CreateCodeQuestionCommand(
                                    title = "Concurrent request $index",
                                    retentionDays = 7,
                                    files =
                                        listOf(
                                            uploadedFile("main.py"),
                                            uploadedFile("helpers.py"),
                                            uploadedFile("more.py"),
                                        ),
                                ),
                                expectedCourseRevision = courseRevision,
                            )
                        }
                    }

                assertEquals(1, results.count(Result<*>::isSuccess))
                assertEquals(
                    1,
                    results.count { it.exceptionOrNull() is InputValidationException },
                )
                val stored = runBlocking { stores.first().listMine(courseId, studentId) }.single()
                assertEquals(3L * 500 * 1024, stored.contentBytes)
            }
        }
    }

    @Test
    fun `removing a configured grader atomically removes their assignments`() {
        val courseId = positiveId()
        val graderId = positiveId()
        Persistence.connect(settings()).use { handle ->
            val courses = CourseConfigurationRepository(handle.database)
            val configured = courses.create(course(courseId, uniqueSlug("grader")).copy(graders = listOf(CourseGrader(graderId, listOf("en")))))
            val assignments = GradingAssignmentStore(handle.database)
            assignments.bulkSet(
                courseId,
                positiveId(),
                listOf(positiveId() to graderId),
                byUserId = positiveId(),
                expectedCourseRevision = configured.revision,
            )

            courses.replace(
                courseId,
                configured.revision,
                configured.configuration.copy(graders = emptyList()),
            )

            assertTrue(assignments.effectiveAssignments(courseId, null, 1).items.isEmpty())
        }
    }

    @Test
    fun `staged automatic assignment detects a cross-connection revision conflict atomically`() {
        val courseId = positiveId()
        val exerciseId = positiveId()
        val studentIds = listOf(positiveId(), positiveId()).sorted()
        val graderIds = listOf(positiveId(), positiveId())
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                CourseConfigurationRepository(firstHandle.database).create(
                    course(courseId, uniqueSlug("auto-plan")).copy(
                        graders = graderIds.map { CourseGrader(it, listOf("en")) },
                    ),
                )
                val first = GradingAssignmentStore(firstHandle.database)
                val second = GradingAssignmentStore(secondHandle.database)
                first.bulkSet(
                    courseId,
                    exerciseId,
                    studentIds.map { it to graderIds[0] },
                    byUserId = graderIds[0],
                    expectedCourseRevision = 1,
                )
                val observed = first.listObservedPage(courseId, exerciseId, null).items.associateBy { it.studentId }
                val runId = UUID.randomUUID().toString()
                first.beginAutoAssignmentPlan(runId, courseId, exerciseId)
                first.stageAutoAssignmentPlanRows(
                    runId,
                    courseId,
                    exerciseId,
                    listOf(
                        AutoAssignmentPlanRow(
                            studentIds[0],
                            observed.getValue(studentIds[0]).revision,
                            eligibleAssigneeUserIds = graderIds,
                            assigneeUserId = null,
                        ),
                        AutoAssignmentPlanRow(
                            studentIds[1],
                            observed.getValue(studentIds[1]).revision,
                            eligibleAssigneeUserIds = null,
                            assigneeUserId = graderIds[1],
                        ),
                    ),
                )
                val candidate =
                    first
                        .listAutoAssignmentCandidatesPage(runId, courseId, exerciseId, after = null)
                        .items
                        .single()
                assertEquals(studentIds[0], candidate.studentId)
                assertEquals(graderIds.sorted(), candidate.eligibleAssigneeUserIds)
                assertFailsWith<IllegalStateException> {
                    first.resolveAutoAssignmentCandidates(
                        runId,
                        courseId,
                        exerciseId,
                        listOf(candidate.studentId to (1L..3L).first { it !in graderIds }),
                    )
                }
                first.resolveAutoAssignmentCandidates(
                    runId,
                    courseId,
                    exerciseId,
                    listOf(candidate.studentId to graderIds[1]),
                )

                second.bulkSet(
                    courseId,
                    exerciseId,
                    listOf(studentIds[1] to graderIds[1]),
                    byUserId = graderIds[1],
                    expectedCourseRevision = 1,
                )

                assertEquals(
                    AssignmentWriteOutcome.Conflict(listOf(studentIds[1])),
                    first.applyAutoAssignmentPlan(
                        runId,
                        courseId,
                        exerciseId,
                        byUserId = graderIds[0],
                        expectedCourseRevision = 1,
                    ),
                )
                assertEquals(GradingAssignment(studentIds[0], graderIds[0]), first.get(courseId, exerciseId, studentIds[0]))
                assertEquals(GradingAssignment(studentIds[1], graderIds[1]), first.get(courseId, exerciseId, studentIds[1]))
            }
        }
    }

    @Test
    fun `course repositories share current state across PostgreSQL connections`() {
        val courseId = positiveId()
        val slug = uniqueSlug("course-instances")
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                val first = CourseConfigurationRepository(firstHandle.database)
                val second = CourseConfigurationRepository(secondHandle.database)

                val created = first.create(course(courseId, slug))
                assertEquals(created, second.get(courseId))

                val firstUpdate =
                    first.replace(
                        courseId,
                        created.revision,
                        created.configuration.copy(
                            name = "Updated by first instance",
                            graders = listOf(CourseGrader(positiveId(), listOf("en"))),
                        ),
                    )
                val secondUpdate =
                    second.replace(
                        courseId,
                        firstUpdate.revision,
                        firstUpdate.configuration.copy(name = "Updated by second instance", graders = emptyList()),
                    )

                assertEquals("Updated by second instance", first.get(courseId).name)
                assertTrue(first.get(courseId).graders.isEmpty())
                assertTrue(first.delete(courseId, secondUpdate.revision))
                assertNull(second.find(courseId))
            }
        }
    }

    @Test
    fun `course replacement and template invalidation are atomic on PostgreSQL`() {
        val courseId = positiveId()
        Persistence.connect(settings()).use { handle ->
            val courses = CourseConfigurationRepository(handle.database)
            val original =
                courses.create(
                    course(courseId, uniqueSlug("template-replacement"))
                        .copy(courseConfigUrl = "https://templates.example/original.json"),
                )
            transaction(handle.database) {
                TemplateCatalogsTable.insert {
                    it[TemplateCatalogsTable.courseId] = courseId
                    it[TemplateCatalogsTable.sourceUrl] = requireNotNull(original.courseConfigUrl)
                    it[TemplateCatalogsTable.generation] = 1
                    it[TemplateCatalogsTable.state] = "READY"
                    it[TemplateCatalogsTable.lastCheckedAt] = 1
                    it[TemplateCatalogsTable.lastSuccessfulCheckAt] = 1
                    it[TemplateCatalogsTable.errorCode] = null
                    it[TemplateCatalogsTable.exerciseModulesJson] = "{}"
                }
            }
            val replacements = ExposedCourseReplacementStore(handle.database, courses)
            val current =
                replacements
                    .replace(
                        courseId,
                        original.revision,
                        original.configuration.copy(name = "Current settings"),
                    ).course

            assertFailsWith<RevisionConflictException> {
                replacements.replace(
                    courseId,
                    original.revision,
                    original.configuration.copy(courseConfigUrl = "https://templates.example/stale.json"),
                )
            }
            assertEquals(current, courses.get(courseId))
            assertEquals(1, templateCatalogCount(handle.database, courseId))

            val failingReplacement =
                ExposedCourseReplacementStore(handle.database, courses) { id ->
                    TemplateCatalogsTable.deleteWhere { TemplateCatalogsTable.courseId eq id }
                    error("injected invalidation failure")
                }
            assertFailsWith<IllegalStateException> {
                failingReplacement.replace(
                    courseId,
                    current.revision,
                    current.configuration.copy(courseConfigUrl = "https://templates.example/replacement.json"),
                )
            }
            assertEquals(current, courses.get(courseId))
            assertEquals(1, templateCatalogCount(handle.database, courseId))
        }
    }

    @Test
    fun `manual grading exercise ownership is atomic across course repository instances`() {
        val exerciseId = positiveId()
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                val repositories =
                    listOf(
                        CourseConfigurationRepository(firstHandle.database),
                        CourseConfigurationRepository(secondHandle.database),
                    )
                val configurations =
                    List(2) { index ->
                        course(positiveId(), uniqueSlug("manual-owner-$index"))
                            .copy(manualGradingExercises = listOf(exerciseId))
                    }

                val results =
                    concurrently(2) { index ->
                        runCatching { repositories[index].create(configurations[index]) }
                    }

                assertEquals(1, results.count { it.isSuccess })
                assertEquals(1, results.count { it.exceptionOrNull() is ManualGradingExerciseConflictException })
            }
        }
    }

    @Test
    fun `assessment revisions and send claims are atomic across concurrent transactions`() {
        val courseId = positiveId()
        val exerciseId = positiveId()
        val studentId = positiveId()
        Persistence.connect(settings()).use { handle ->
            CourseConfigurationRepository(handle.database).create(course(courseId, uniqueSlug("assessment")))
            val store = AssessmentStore(handle.database, nowMillis = { 100L })
            val rubric = persistRubric(handle.database, courseId, exerciseId)
            val initialRevision =
                (
                    store.put(
                        courseId = courseId,
                        exerciseId = exerciseId,
                        studentId = studentId,
                        assessment = Assessment(feedbackLanguage = "en", generalFeedback = "initial").withRubric(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 400,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ) as AssessmentPutOutcome.Saved
                ).revision

            val revisions =
                concurrently(2) { attempt ->
                    store.put(
                        courseId = courseId,
                        exerciseId = exerciseId,
                        studentId = studentId,
                        assessment = Assessment(feedbackLanguage = "en", generalFeedback = "attempt-$attempt").withRubric(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 400,
                        overwriteExisting = false,
                        expectedRevision = initialRevision,
                        expectedCourseRevision = 1,
                    )
                }

            assertEquals(1, revisions.count { it is AssessmentPutOutcome.Saved })
            assertEquals(1, revisions.count { it == AssessmentPutOutcome.Conflict })
            val currentRevision = assertNotNull(store.get(courseId, exerciseId, studentId)).revision

            val claims =
                concurrently(8) { index ->
                    val owner = "postgres-owner-$index"
                    owner to
                        store.claimForSend(
                            courseId,
                            exerciseId,
                            studentId,
                            currentRevision,
                            owner,
                            allowExpiredTakeover = false,
                            manualSubmissionId = null,
                            expectedCourseRevision = 1,
                        )
                }

            val winner = claims.single { it.second == AssessmentSendClaimOutcome.CLAIMED }.first
            assertEquals(1, claims.count { it.second == AssessmentSendClaimOutcome.CLAIMED })
            assertEquals(
                AssessmentSendClaimOutcome.REJECTED,
                store.claimForSend(
                    courseId,
                    exerciseId,
                    studentId,
                    currentRevision,
                    "late-owner",
                    allowExpiredTakeover = false,
                    manualSubmissionId = null,
                    expectedCourseRevision = 1,
                ),
            )
            assertTrue(store.releaseSendClaim(courseId, exerciseId, studentId, currentRevision, winner))
        }
    }

    @Test
    fun `manual capability registration and state claims are atomic across service instances`() {
        val courseId = positiveId()
        val exerciseId = positiveId()
        val submissionId = positiveId()
        val registrationKey = "postgres-${UUID.randomUUID()}"
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                CourseConfigurationRepository(firstHandle.database).create(
                    course(courseId, uniqueSlug("manual")).copy(manualGradingExercises = listOf(exerciseId)),
                )
                val stores =
                    listOf(
                        ManualGradingCapabilityStore(
                            firstHandle.database,
                            CapabilityCipher.fromSecret("postgres-integration-encryption-key"),
                        ),
                        ManualGradingCapabilityStore(
                            secondHandle.database,
                            CapabilityCipher.fromSecret("postgres-integration-encryption-key"),
                        ),
                    )
                val registration =
                    ManualGradingCapabilityRegistration(
                        registrationKey = registrationKey,
                        courseId = courseId,
                        courseRevision = 1,
                        exerciseId = exerciseId,
                        submissionId = submissionId,
                        callbackUrl = "https://grader.example/api/v2/submissions/$submissionId/grader/",
                        capability = "callback-capability",
                        archiveSha256 = "a".repeat(64),
                        filename = "submission.zip",
                        submitterIds = listOf(300),
                        origin = ManualGradingOrigin.LIVE,
                        expiresAtMillis = System.currentTimeMillis() + 60_000,
                    )

                val registered = concurrently(2) { index -> stores[index].register(registration) }

                assertEquals(listOf(registrationKey, registrationKey), registered.map { it.registrationKey })
                assertEquals(
                    1,
                    stores
                        .first()
                        .listPage(courseId, exerciseId)
                        .items.size,
                )

                val claims =
                    concurrently(2) { index ->
                        stores[index].claimDelivery(
                            registrationKey = registrationKey,
                            courseId = courseId,
                            expectedCourseRevision = registration.courseRevision,
                            points = 8,
                            maxPoints = 10,
                            payloadDigest = "b".repeat(64),
                            owner = "replica-$index",
                            leaseMillis = 60_000,
                        )
                    }

                assertEquals(1, claims.count { it != null })
                assertEquals(ManualGradingState.SENDING, stores.first().find(courseId, exerciseId, submissionId)?.state)
                val winner = requireNotNull(claims.single { it != null })
                assertTrue(stores.first().releaseDeliveryLease(registrationKey, winner.owner))
                val recovered =
                    requireNotNull(
                        stores.last().claimDelivery(
                            registrationKey = registrationKey,
                            courseId = courseId,
                            expectedCourseRevision = registration.courseRevision,
                            points = 8,
                            maxPoints = 10,
                            payloadDigest = "b".repeat(64),
                            owner = "recovery-replica",
                            leaseMillis = 60_000,
                        ),
                    )
                assertFalse(recovered.initializedAttempt)
            }
        }
    }

    @Test
    fun `manual publication recording rolls back invalid capabilities and accepts completed capabilities`() {
        val courseId = positiveId()
        val exerciseId = positiveId()
        Persistence.connect(settings()).use { handle ->
            CourseConfigurationRepository(handle.database).create(
                course(courseId, uniqueSlug("publication")).copy(manualGradingExercises = listOf(exerciseId)),
            )
            val assessments = AssessmentStore(handle.database)
            val rubric = persistRubric(handle.database, courseId, exerciseId)
            val capabilities =
                ManualGradingCapabilityStore(
                    handle.database,
                    CapabilityCipher.fromSecret("postgres-publication-encryption-key"),
                )
            val recorder = ExposedAssessmentPublicationRecorder(handle.database, handle.dispatcher)

            val studentId = positiveId()
            val submissionId = positiveId()
            val publication = readyPublication(assessments, rubric, courseId, exerciseId, studentId, submissionId)
            val registration = manualRegistration(courseId, exerciseId, submissionId, studentId)
            capabilities.register(registration)

            assertFalse(runBlocking { recorder.record(publication) })
            val rolledBack = assertNotNull(assessments.get(courseId, exerciseId, studentId))
            assertEquals(AssessmentStatus.READY, rolledBack.status)
            assertTrue(rolledBack.sending)
            assertNull(rolledBack.sentAtMillis)
            assertEquals(ManualGradingState.ACTIVE, capabilities.find(courseId, exerciseId, submissionId)?.state)

            val claim =
                assertNotNull(
                    capabilities.claimDelivery(
                        registration.registrationKey,
                        courseId,
                        registration.courseRevision,
                        8,
                        10,
                        "c".repeat(64),
                        "postgres-publication-owner",
                        60_000,
                    ),
                )
            assertTrue(capabilities.startConfirming(registration.registrationKey, claim.owner))
            assertTrue(runBlocking { recorder.record(publication) })
            assertEquals(AssessmentStatus.SENT, assessments.get(courseId, exerciseId, studentId)?.status)
            assertEquals(ManualGradingState.COMPLETED, capabilities.find(courseId, exerciseId, submissionId)?.state)

            val completedStudentId = positiveId()
            val completedSubmissionId = positiveId()
            val completedPublication =
                readyPublication(assessments, rubric, courseId, exerciseId, completedStudentId, completedSubmissionId)
            val completedRegistration =
                manualRegistration(courseId, exerciseId, completedSubmissionId, completedStudentId)
            capabilities.register(completedRegistration)
            val completedClaim =
                assertNotNull(
                    capabilities.claimDelivery(
                        completedRegistration.registrationKey,
                        courseId,
                        completedRegistration.courseRevision,
                        8,
                        10,
                        "d".repeat(64),
                        "postgres-idempotent-owner",
                        60_000,
                    ),
                )
            assertTrue(capabilities.startConfirming(completedRegistration.registrationKey, completedClaim.owner))

            assertTrue(runBlocking { recorder.record(completedPublication) })
            assertFalse(
                runBlocking { recorder.record(completedPublication) },
                "a repeated recording does not rewrite an already sent assessment",
            )
            assertEquals(AssessmentStatus.SENT, assessments.get(courseId, exerciseId, completedStudentId)?.status)
        }
    }

    @Test
    fun `concurrent preference patches preserve disjoint filter scopes across store instances`() {
        val userId = positiveId()
        Persistence.connect(settings()).use { firstHandle ->
            Persistence.connect(settings()).use { secondHandle ->
                val stores =
                    listOf(
                        UserPreferencesStore(firstHandle.database),
                        UserPreferencesStore(secondHandle.database),
                    )

                concurrently(2) { index ->
                    stores[index].patch(
                        userId,
                        UserPreferencesPatch(
                            filters =
                                buildJsonObject {
                                    put(
                                        "filter:scope-$index",
                                        buildJsonObject { put("enabled", true) },
                                    )
                                },
                        ),
                    )
                }

                assertEquals(
                    setOf("filter:scope-0", "filter:scope-1"),
                    stores
                        .first()
                        .get(userId)
                        .filters.keys,
                )
            }
        }
    }

    private fun settings() =
        DatabaseSettings(
            jdbcUrl = jdbcUrl(),
            user = username(),
            password = password(),
            poolSize = System.getenv("POSTGRES_POOL_SIZE")?.toIntOrNull() ?: 8,
            allowInMemory = false,
        )

    private fun templateCatalogCount(
        database: org.jetbrains.exposed.v1.jdbc.Database,
        courseId: Long,
    ): Long =
        transaction(database) {
            TemplateCatalogsTable
                .selectAll()
                .where { TemplateCatalogsTable.courseId eq courseId }
                .count()
        }

    private fun readyPublication(
        assessments: AssessmentStore,
        rubric: VersionedRubric,
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
        submissionId: Long,
    ): AssessmentPublicationRecord {
        val revision =
            (
                assessments.put(
                    AssessmentWriteRequest(
                        courseId = courseId,
                        exerciseId = exerciseId,
                        studentId = studentId,
                        assessment =
                            Assessment(
                                submissionId = submissionId,
                                memberIds = listOf(studentId),
                                feedbackLanguage = "en",
                            ).withRubric(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = studentId,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ),
                ) as AssessmentPutOutcome.Saved
            ).revision
        assertEquals(
            AssessmentSendClaimOutcome.CLAIMED,
            assessments.claimForSend(
                courseId,
                exerciseId,
                studentId,
                revision,
                "publication-owner-$studentId",
                allowExpiredTakeover = false,
                manualSubmissionId = submissionId,
                expectedCourseRevision = 1,
            ),
        )
        return AssessmentPublicationRecord(
            courseId = courseId,
            exerciseId = exerciseId,
            studentId = studentId,
            expectedRevision = revision,
            claimOwner = "publication-owner-$studentId",
            sentByUserId = studentId,
            manualSubmissionId = submissionId,
        )
    }

    private fun persistRubric(
        database: org.jetbrains.exposed.v1.jdbc.Database,
        courseId: Long,
        exerciseId: Long,
    ): VersionedRubric {
        val rubric =
            Rubric(
                title = "PostgreSQL integration rubric",
                type = Rubric.Type.POINTS,
                aggregation = Rubric.Aggregation.SUM,
                categories = listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)),
            )
        val revision =
            (
                RubricStore(database).put(
                    courseId,
                    exerciseId,
                    rubric,
                    updatedByUserId = 400,
                    expectedRevision = null,
                    expectedCourseRevision = 1,
                ) as RubricWriteOutcome.Saved
            ).revision
        return VersionedRubric(rubric, revision)
    }

    private fun Assessment.withRubric(versioned: VersionedRubric): Assessment =
        copy(
            rubricRevision = versioned.revision,
            rubricStructureHash = versioned.rubric.structureFingerprint(),
            rubricSnapshot = versioned.rubric,
        )

    private fun course(
        id: Long,
        slug: String,
    ) = CourseConfiguration(
        id = id,
        slug = slug,
        name = "PostgreSQL integration course",
        languages = listOf("en"),
        highlightLanguages = emptyList(),
        templates = CourseTemplateSettings.automatic(),
    )

    private fun manualRegistration(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
        studentId: Long,
    ) = ManualGradingCapabilityRegistration(
        registrationKey = "postgres-publication-$submissionId",
        courseId = courseId,
        courseRevision = 1,
        exerciseId = exerciseId,
        submissionId = submissionId,
        callbackUrl = "https://grader.example/api/v2/submissions/$submissionId/grader/",
        capability = "callback-capability-$submissionId",
        archiveSha256 = "a".repeat(64),
        filename = "submission.zip",
        submitterIds = listOf(studentId),
        origin = ManualGradingOrigin.LIVE,
        expiresAtMillis = System.currentTimeMillis() + 60_000,
    )

    private fun uploadedFile(path: String) =
        UploadedCodeQuestionFile(
            path = path,
            content = "x",
            byteSize = 500 * 1024,
            lineLengths = listOf(1),
        )

    private fun jdbcUrl(): String = requiredEnvironment("POSTGRES_URL")

    private fun username(): String = requiredEnvironment("POSTGRES_USER")

    private fun password(): String = requiredEnvironment("POSTGRES_PASSWORD")

    private fun requiredEnvironment(name: String): String = requireNotNull(System.getenv(name)?.takeIf(String::isNotBlank)) { "$name must be set" }

    private fun positiveId(): Long =
        ((UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE) % JAVASCRIPT_MAX_SAFE_INTEGER)
            .coerceAtLeast(1)

    private fun uniqueSlug(purpose: String): String = "postgres-$purpose-${UUID.randomUUID().toString().take(8)}"

    private fun <T> concurrently(
        count: Int,
        block: suspend (Int) -> T,
    ): List<T> {
        val ready = CountDownLatch(count)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(count)
        return try {
            val futures =
                List(count) { index ->
                    executor.submit<T> {
                        ready.countDown()
                        check(start.await(10, TimeUnit.SECONDS)) { "concurrent operation did not start" }
                        runBlocking { block(index) }
                    }
                }
            check(ready.await(10, TimeUnit.SECONDS)) { "workers did not become ready" }
            start.countDown()
            futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
    }
}
