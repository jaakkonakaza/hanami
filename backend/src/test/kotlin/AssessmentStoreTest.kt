package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.grading.*
import fi.aalto.cs.hanami.persistence.ExposedAssessmentPublicationRecorder
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AssessmentStoreTest : DatabaseTestSupport() {
    @Test
    fun `send claim rejects a draft even when its content is complete`() {
        val db = databaseWithCourse("assessment-draft-claim-${java.util.UUID.randomUUID()}")
        val store = AssessmentStore(db)
        val rubric = persistTestRubric(db, exerciseId = 2)
        val revision =
            store
                .put(
                    courseId = 1,
                    exerciseId = 2,
                    studentId = 3,
                    assessment =
                        Assessment(
                            feedbackLanguage = "en",
                            selections =
                                mapOf(
                                    "Category0001" to
                                        Assessment.CategorySelection(reviewed = true),
                                ),
                        ).versionedWith(rubric),
                    status = AssessmentStatus.DRAFT,
                    creatorUserId = 4,
                    overwriteExisting = false,
                    expectedRevision = null,
                    expectedCourseRevision = 1,
                ).savedRevision()

        assertEquals(
            AssessmentSendClaimOutcome.REJECTED,
            store.claimForSend(
                1,
                2,
                3,
                revision,
                "draft-owner",
                allowExpiredTakeover = false,
                manualSubmissionId = null,
                expectedCourseRevision = 1,
            ),
        )
        assertFalse(requireNotNull(store.get(1, 2, 3)).sending)
    }

    @Test
    fun `deleted and recreated assessment cannot reuse a stale revision`() {
        val db = databaseWithCourse("assessment-recreate-aba-${java.util.UUID.randomUUID()}")
        val revisions =
            ArrayDeque(
                listOf(
                    "00000000-0000-0000-0000-000000000001",
                    "00000000-0000-0000-0000-000000000002",
                    "00000000-0000-0000-0000-000000000003",
                ),
            )
        val store = AssessmentStore(db, newRevision = { revisions.removeFirst() })
        val rubric = persistTestRubric(db, exerciseId = 2)
        val first =
            store
                .put(
                    1,
                    2,
                    3,
                    Assessment(feedbackLanguage = "en").versionedWith(rubric),
                    AssessmentStatus.READY,
                    4,
                    false,
                    null,
                    expectedCourseRevision = 1,
                ).savedRevision()
        assertEquals(1, store.deleteInternal(1, 2, 3))
        val recreated =
            store
                .put(
                    1,
                    2,
                    3,
                    Assessment(feedbackLanguage = "en").versionedWith(rubric),
                    AssessmentStatus.READY,
                    4,
                    false,
                    null,
                    expectedCourseRevision = 1,
                ).savedRevision()

        assertNotEquals(first, recreated)
        assertEquals(
            AssessmentPutOutcome.Conflict,
            store.put(
                1,
                2,
                3,
                Assessment(generalFeedback = "stale").versionedWith(rubric),
                AssessmentStatus.READY,
                4,
                false,
                first,
                expectedCourseRevision = 1,
            ),
        )
        assertEquals(
            AssessmentSendClaimOutcome.REJECTED,
            store.claimForSend(
                1,
                2,
                3,
                first,
                "stale-owner",
                allowExpiredTakeover = false,
                manualSubmissionId = null,
                expectedCourseRevision = 1,
            ),
        )
        assertEquals(recreated, store.get(1, 2, 3)?.revision)
    }

    @Test
    fun `deleted and recreated rubric cannot reuse a stale revision`() {
        val db = databaseWithCourse("rubric-recreate-aba-${java.util.UUID.randomUUID()}")
        val rubrics = RubricStore(db)
        val assessments = AssessmentStore(db, nowMillis = { 100L })
        val rubric = Rubric("Rubric", Rubric.Type.POINTS, Rubric.Aggregation.SUM, listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)))
        val originalRevision =
            (rubrics.put(1, 2, rubric, 4, null, 1) as RubricWriteOutcome.Saved).revision

        assertEquals(RubricDeleteOutcome.Deleted, rubrics.delete(1, 2, originalRevision, 1))
        val recreatedRevision =
            (rubrics.put(1, 2, rubric, 4, null, 1) as RubricWriteOutcome.Saved).revision

        assertNotEquals(originalRevision, recreatedRevision)
        val courses = CourseConfigurationRepository(db)
        val course = courses.get(1)
        assertTrue(courses.delete(1, course.revision))
        val recreatedCourse = courses.create(testCourseConfiguration())
        val afterCourseRecreation =
            (
                rubrics.put(
                    1,
                    2,
                    rubric,
                    4,
                    null,
                    recreatedCourse.revision,
                ) as RubricWriteOutcome.Saved
            ).revision
        assertNotEquals(recreatedRevision, afterCourseRecreation)
        assertEquals(
            AssessmentPutOutcome.StaleRubric,
            assessments.put(
                1,
                2,
                3,
                Assessment(feedbackLanguage = "en")
                    .versionedWith(VersionedRubric(rubric, originalRevision)),
                AssessmentStatus.DRAFT,
                4,
                false,
                null,
                expectedRubricRevision = originalRevision,
                expectedCourseRevision = recreatedCourse.revision,
            ),
        )
    }

    @Test
    fun `assessment save rejects a rubric revision that changed before the transaction`() {
        val db = databaseWithCourse("assessment-rubric-race-${java.util.UUID.randomUUID()}")
        var nowMillis = 100L
        val rubrics = RubricStore(db)
        val store = AssessmentStore(db, nowMillis = { nowMillis })
        val rubric = Rubric("First", Rubric.Type.POINTS, Rubric.Aggregation.SUM, listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)))
        val firstRevision =
            (
                rubrics.put(
                    1,
                    2,
                    rubric,
                    updatedByUserId = 4,
                    expectedRevision = null,
                    expectedCourseRevision = 1,
                ) as RubricWriteOutcome.Saved
            ).revision
        nowMillis += 1
        assertTrue(
            rubrics.put(1, 2, rubric.copy(title = "Second"), 4, firstRevision, 1) is RubricWriteOutcome.Saved,
        )

        assertEquals(
            AssessmentPutOutcome.StaleRubric,
            store.put(
                courseId = 1,
                exerciseId = 2,
                studentId = 3,
                assessment =
                    Assessment(
                        feedbackLanguage = "en",
                    ).versionedWith(VersionedRubric(rubric, firstRevision)),
                status = AssessmentStatus.DRAFT,
                creatorUserId = 4,
                overwriteExisting = false,
                expectedRevision = null,
                expectedCourseRevision = 1,
                expectedRubricRevision = firstRevision,
            ),
        )
        assertEquals(null, store.get(1, 2, 3))
    }

    @Test
    fun `publication claim blocks rubric mutation until its owner releases it`() =
        runBlocking {
            val db = databaseWithCourse("assessment-rubric-publication-${java.util.UUID.randomUUID()}")
            var nowMillis = 100L
            val rubrics = RubricStore(db)
            val store = AssessmentStore(db, nowMillis = { nowMillis })
            val rubric = Rubric("First", Rubric.Type.POINTS, Rubric.Aggregation.SUM, listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)))
            val revision =
                (rubrics.put(1, 2, rubric, 4, null, 1) as RubricWriteOutcome.Saved).revision
            val assessmentRevision =
                store
                    .put(
                        1,
                        2,
                        3,
                        Assessment(feedbackLanguage = "en").versionedWith(VersionedRubric(rubric, revision)),
                        AssessmentStatus.READY,
                        4,
                        false,
                        null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, assessmentRevision, "owner-a", false, null, expectedCourseRevision = 1),
            )

            nowMillis += 1
            assertEquals(
                RubricWriteOutcome.PublicationInProgress,
                rubrics.put(1, 2, rubric.copy(title = "Second"), 4, revision, 1),
            )
            assertEquals(
                RubricDeleteOutcome.PublicationInProgress,
                rubrics.delete(1, 2, revision, 1),
            )

            assertTrue(store.releaseSendClaim(1, 2, 3, assessmentRevision, "owner-a"))
            assertTrue(rubrics.put(1, 2, rubric.copy(title = "Second"), 4, revision, 1) is RubricWriteOutcome.Saved)
        }

    @Test
    fun `publication claim atomically rejects a structurally changed rubric`() =
        runBlocking {
            val db = databaseWithCourse("assessment-rubric-claim-${java.util.UUID.randomUUID()}")
            var nowMillis = 100L
            val rubrics = RubricStore(db)
            val store = AssessmentStore(db, nowMillis = { nowMillis })
            val rubric = Rubric("First", Rubric.Type.POINTS, Rubric.Aggregation.SUM, listOf(Rubric.Category("Category0001", mapOf("en" to "Result"), 10)))
            val revision =
                (rubrics.put(1, 2, rubric, 4, null, 1) as RubricWriteOutcome.Saved).revision
            val assessmentRevision =
                store
                    .put(
                        1,
                        2,
                        3,
                        Assessment(feedbackLanguage = "en").versionedWith(VersionedRubric(rubric, revision)),
                        AssessmentStatus.READY,
                        4,
                        false,
                        null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            nowMillis += 1
            val changed =
                rubric.copy(
                    categories =
                        rubric.categories +
                            Rubric.Category("Category0002", mapOf("en" to "Extra"), 1),
                )
            assertTrue(rubrics.put(1, 2, changed, 4, revision, 1) is RubricWriteOutcome.Saved)

            assertEquals(
                AssessmentSendClaimOutcome.RUBRIC_CHANGED,
                store.claimForSend(1, 2, 3, assessmentRevision, "owner-a", false, null, expectedCourseRevision = 1),
            )
            assertFalse(requireNotNull(store.get(1, 2, 3)).sending)
        }

    @Test
    fun `expired claim takeover fences the previous owner`() =
        runBlocking {
            val db = databaseWithCourse("assessment-owner-fence-${java.util.UUID.randomUUID()}")
            var nowMillis = 100L
            val store = AssessmentStore(db, nowMillis = { nowMillis })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val revision =
                store
                    .put(
                        1,
                        2,
                        3,
                        Assessment(feedbackLanguage = "en").versionedWith(rubric),
                        AssessmentStatus.READY,
                        4,
                        false,
                        null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, revision, "owner-a", false, null, expectedCourseRevision = 1),
            )

            nowMillis += SEND_CLAIM_LEASE_MILLIS + 1
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, revision, "owner-b", true, null, expectedCourseRevision = 1),
            )
            assertFalse(store.renewSendClaim(1, 2, 3, revision, "owner-a"))
            assertTrue(store.renewSendClaim(1, 2, 3, revision, "owner-b"))
            assertFalse(store.releaseSendClaim(1, 2, 3, revision, "owner-a"))
            assertTrue(store.releaseSendClaim(1, 2, 3, revision, "owner-b"))
        }

    @Test
    fun `ready assessment query has a stable bounded cursor page`() {
        val db = databaseWithCourse("assessment-ready-page-${java.util.UUID.randomUUID()}")
        val store = AssessmentStore(db, nowMillis = { 100L })
        val rubric = persistTestRubric(db, exerciseId = 2)
        for (studentId in 1L..READY_ASSESSMENT_PAGE_SIZE + 1L) {
            store
                .put(
                    1,
                    2,
                    studentId,
                    Assessment(feedbackLanguage = "en").versionedWith(rubric),
                    AssessmentStatus.READY,
                    4,
                    false,
                    null,
                    expectedCourseRevision = 1,
                ).savedRevision()
        }

        val first = store.listReadyPage(1, 2, null)
        assertEquals(READY_ASSESSMENT_PAGE_SIZE, first.items.size)
        assertEquals(READY_ASSESSMENT_PAGE_SIZE.toLong(), first.nextCursor)
        assertEquals(1L, first.items.first().studentId)
        assertEquals(READY_ASSESSMENT_PAGE_SIZE.toLong(), first.items.last().studentId)

        val second = store.listReadyPage(1, 2, first.nextCursor)
        assertEquals(listOf(READY_ASSESSMENT_PAGE_SIZE + 1L), second.items.map(ReadyAssessmentRef::studentId))
        assertEquals(null, second.nextCursor)
    }

    @Test
    fun `ready listing includes claims whose send lease expired`() {
        val db = databaseWithCourse("assessment-ready-expired-claim-${java.util.UUID.randomUUID()}")
        var nowMillis = 100L
        val store = AssessmentStore(db, nowMillis = { nowMillis })
        val queries = AssessmentQueries(db, nowMillis = { nowMillis })
        val rubric = persistTestRubric(db, exerciseId = 2)
        val revision =
            store
                .put(
                    1,
                    2,
                    3,
                    Assessment(feedbackLanguage = "en").versionedWith(rubric),
                    AssessmentStatus.READY,
                    4,
                    false,
                    null,
                    expectedCourseRevision = 1,
                ).savedRevision()
        assertEquals(
            AssessmentSendClaimOutcome.CLAIMED,
            store.claimForSend(1, 2, 3, revision, "owner-a", false, null, expectedCourseRevision = 1),
        )

        nowMillis += SEND_CLAIM_LEASE_MILLIS
        assertTrue(
            queries.listReadyPage(1, 2, null).items.isEmpty(),
            "a lease at exactly its boundary is still held",
        )

        nowMillis += 1
        assertEquals(listOf(ReadyAssessmentRef(3, revision)), queries.listReadyPage(1, 2, null).items)
        assertEquals(
            AssessmentSendClaimOutcome.CLAIMED,
            store.claimForSend(1, 2, 3, revision, "owner-b", true, null, expectedCourseRevision = 1),
            "the listed row is recoverable through an expired-claim takeover",
        )
    }

    @Test
    fun `grading queue lookup reduces stored rows to queue facts`() {
        val db = databaseWithCourse("assessment-queue-facts-${java.util.UUID.randomUUID()}")
        val store = AssessmentStore(db, nowMillis = { 100L })
        val rubric = persistTestRubric(db, exerciseId = 2)
        store
            .put(
                1,
                2,
                3,
                Assessment(
                    feedbackLanguage = "en",
                    selections = mapOf("Category0001" to Assessment.CategorySelection(pointsOverride = 7)),
                ).versionedWith(rubric),
                AssessmentStatus.DRAFT,
                4,
                false,
                null,
                expectedCourseRevision = 1,
            ).savedRevision()

        assertEquals(
            mapOf(3L to GradingQueueAssessment(AssessmentStatus.DRAFT, points = 7, graderUserId = 4)),
            store.getManyBatched(1, 2, listOf(3, 999)),
        )
    }

    @Test
    fun `student assessment query pages lightweight summaries by publication order`() =
        runBlocking {
            val db = databaseWithCourse("student-assessment-page-${java.util.UUID.randomUUID()}")
            val store = AssessmentStore(db, nowMillis = { 100L })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val recorder =
                ExposedAssessmentPublicationRecorder(
                    db,
                    testDatabaseDispatcher(db),
                    nowMillis = { 100L },
                )
            for (studentId in 3L..23L) {
                val revision =
                    store
                        .put(
                            1,
                            2,
                            studentId,
                            Assessment(
                                memberIds = listOf(99),
                                feedbackLanguage = "en",
                                selections =
                                    mapOf(
                                        "Category0001" to
                                            Assessment.CategorySelection(pointsOverride = 0),
                                    ),
                            ).versionedWith(rubric),
                            AssessmentStatus.READY,
                            4,
                            false,
                            null,
                            expectedCourseRevision = 1,
                        ).savedRevision()
                assertEquals(
                    AssessmentSendClaimOutcome.CLAIMED,
                    store.claimForSend(
                        1,
                        2,
                        studentId,
                        revision,
                        "owner-$studentId",
                        false,
                        null,
                        expectedCourseRevision = 1,
                    ),
                )
                assertTrue(
                    recorder.record(
                        AssessmentPublicationRecord(
                            courseId = 1,
                            exerciseId = 2,
                            studentId = studentId,
                            expectedRevision = revision,
                            claimOwner = "owner-$studentId",
                            sentByUserId = 4,
                            manualSubmissionId = null,
                        ),
                    ),
                )
            }

            val first = store.listSentForStudentSummaryPage(1, 99, null)
            assertEquals((23L downTo 4L).map { "100:2:$it" }, first.items.map { it.assessmentRef })
            assertEquals("100:2:4", first.nextCursor)
            val second =
                store.listSentForStudentSummaryPage(
                    1,
                    99,
                    StudentAssessmentRef.parse(first.nextCursor),
                )
            assertEquals(listOf("100:2:3"), second.items.map { it.assessmentRef })
            assertEquals(null, second.nextCursor)
        }

    @Test
    fun `sending advances the assessment revision when the clock does not`() =
        runBlocking {
            val db = databaseWithCourse("assessment-store-${java.util.UUID.randomUUID()}")
            val store = AssessmentStore(db, nowMillis = { 100L })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val revision =
                store
                    .put(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        assessment = Assessment().versionedWith(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 4,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ).savedRevision()

            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, revision, "send-1", false, null, expectedCourseRevision = 1),
            )
            assertTrue(
                ExposedAssessmentPublicationRecorder(
                    db,
                    testDatabaseDispatcher(db),
                    nowMillis = { 100L },
                ).record(
                    AssessmentPublicationRecord(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        expectedRevision = revision,
                        claimOwner = "send-1",
                        sentByUserId = 4,
                        manualSubmissionId = null,
                    ),
                ),
            )
            assertNotEquals(revision, store.get(1, 2, 3)?.revision)
            assertEquals(100L, store.get(1, 2, 3)?.sentAtMillis)
        }

    @Test
    fun `send claim excludes duplicate sends and assessment writes until released`() =
        runBlocking {
            val db = databaseWithCourse("assessment-send-claim-${java.util.UUID.randomUUID()}")
            val store = AssessmentStore(db, nowMillis = { 100L })
            val queries = AssessmentQueries(db, nowMillis = { 100L })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val revision =
                store
                    .put(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        assessment = Assessment().versionedWith(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 4,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ).savedRevision()

            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, revision, "send-1", false, null, expectedCourseRevision = 1),
            )
            assertEquals(
                AssessmentSendClaimOutcome.REJECTED,
                store.claimForSend(1, 2, 3, revision, "send-2", false, null, expectedCourseRevision = 1),
            )
            assertTrue(queries.listReadyPage(1, 2, null).items.isEmpty())
            assertEquals(
                AssessmentPutOutcome.Conflict,
                store.put(
                    1,
                    2,
                    3,
                    Assessment(generalFeedback = "stale").versionedWith(rubric),
                    AssessmentStatus.READY,
                    4,
                    false,
                    revision,
                    expectedCourseRevision = 1,
                ),
            )

            assertTrue(store.releaseSendClaim(1, 2, 3, revision, "send-1"))
            assertFalse(store.releaseSendClaim(1, 2, 3, revision, "send-1"))
            assertEquals(
                3L,
                queries
                    .listReadyPage(1, 2, null)
                    .items
                    .single()
                    .studentId,
            )
            assertNotEquals(
                revision,
                store
                    .put(
                        1,
                        2,
                        3,
                        Assessment(generalFeedback = "saved").versionedWith(rubric),
                        AssessmentStatus.READY,
                        4,
                        false,
                        revision,
                        expectedCourseRevision = 1,
                    ).savedRevision(),
            )
        }

    @Test
    fun `publication recording rejects an owner whose expired claim was taken over`() =
        runBlocking {
            val db = databaseWithCourse("assessment-publication-owner-fence-${java.util.UUID.randomUUID()}")
            var nowMillis = 100L
            val store = AssessmentStore(db, nowMillis = { nowMillis })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val revision =
                store
                    .put(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        assessment = Assessment().versionedWith(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 4,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(
                    courseId = 1,
                    exerciseId = 2,
                    studentId = 3,
                    expectedRevision = revision,
                    owner = "owner-a",
                    allowExpiredTakeover = false,
                    manualSubmissionId = null,
                    expectedCourseRevision = 1,
                ),
            )

            nowMillis += SEND_CLAIM_LEASE_MILLIS + 1
            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(
                    courseId = 1,
                    exerciseId = 2,
                    studentId = 3,
                    expectedRevision = revision,
                    owner = "owner-b",
                    allowExpiredTakeover = true,
                    manualSubmissionId = null,
                    expectedCourseRevision = 1,
                ),
            )
            val recorder =
                ExposedAssessmentPublicationRecorder(
                    db,
                    testDatabaseDispatcher(db),
                    nowMillis = { nowMillis },
                )

            fun publication(owner: String) =
                AssessmentPublicationRecord(
                    courseId = 1,
                    exerciseId = 2,
                    studentId = 3,
                    expectedRevision = revision,
                    claimOwner = owner,
                    sentByUserId = 4,
                    manualSubmissionId = null,
                )

            assertFalse(recorder.record(publication("owner-a")))
            val claimedByB = requireNotNull(store.get(1, 2, 3))
            assertEquals(AssessmentStatus.READY, claimedByB.status)
            assertTrue(claimedByB.sending)
            assertEquals("owner-b", claimedByB.claimOwner)

            assertTrue(recorder.record(publication("owner-b")))
            assertEquals(AssessmentStatus.SENT, requireNotNull(store.get(1, 2, 3)).status)
        }

    @Test
    fun `internal delete skips assessments with an active send claim`() =
        runBlocking {
            val db = databaseWithCourse("assessment-internal-delete-${java.util.UUID.randomUUID()}")
            val store = AssessmentStore(db, nowMillis = { 100L })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val revision =
                store
                    .put(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        assessment = Assessment().versionedWith(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 4,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ).savedRevision()
            store
                .put(
                    courseId = 1,
                    exerciseId = 2,
                    studentId = 5,
                    assessment = Assessment().versionedWith(rubric),
                    status = AssessmentStatus.READY,
                    creatorUserId = 4,
                    overwriteExisting = false,
                    expectedRevision = null,
                    expectedCourseRevision = 1,
                ).savedRevision()

            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, revision, "send-1", false, null, expectedCourseRevision = 1),
            )
            assertEquals(0, store.deleteInternal(1, 2, 3))
            assertEquals(1, store.deleteInternal(1, 2), "an exercise-wide delete removes only unclaimed rows")
            assertTrue(store.get(1, 2, 3)!!.sending)

            assertTrue(store.releaseSendClaim(1, 2, 3, revision, "send-1"))
            assertEquals(1, store.deleteInternal(1, 2, 3))
            assertEquals(null, store.get(1, 2, 3))
        }

    @Test
    fun `sent group assessments are indexed for every member`() =
        runBlocking {
            val db = databaseWithCourse("assessment-members-${java.util.UUID.randomUUID()}")
            val store = AssessmentStore(db, nowMillis = { 100L })
            val rubric = persistTestRubric(db, exerciseId = 2)
            val revision =
                store
                    .put(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        assessment =
                            Assessment(
                                memberIds = listOf(3, 4),
                                feedbackLanguage = "en",
                                selections =
                                    mapOf(
                                        "Category0001" to
                                            Assessment.CategorySelection(pointsOverride = 0),
                                    ),
                            ).versionedWith(rubric),
                        status = AssessmentStatus.READY,
                        creatorUserId = 5,
                        overwriteExisting = false,
                        expectedRevision = null,
                        expectedCourseRevision = 1,
                    ).savedRevision()

            assertEquals(
                AssessmentSendClaimOutcome.CLAIMED,
                store.claimForSend(1, 2, 3, revision, "send-1", false, null, expectedCourseRevision = 1),
            )
            assertTrue(
                ExposedAssessmentPublicationRecorder(
                    db,
                    testDatabaseDispatcher(db),
                    nowMillis = { 100L },
                ).record(
                    AssessmentPublicationRecord(
                        courseId = 1,
                        exerciseId = 2,
                        studentId = 3,
                        expectedRevision = revision,
                        claimOwner = "send-1",
                        sentByUserId = 5,
                        manualSubmissionId = null,
                    ),
                ),
            )
            assertEquals(
                3L,
                store
                    .listSentForStudentSummaryPage(1, 3, null)
                    .items
                    .single()
                    .assessmentRef
                    .substringAfterLast(':')
                    .toLong(),
            )
            assertEquals(
                3L,
                store
                    .listSentForStudentSummaryPage(1, 4, null)
                    .items
                    .single()
                    .assessmentRef
                    .substringAfterLast(':')
                    .toLong(),
            )
            assertTrue(store.listSentForStudentSummaryPage(1, 6, null).items.isEmpty())
        }
}
