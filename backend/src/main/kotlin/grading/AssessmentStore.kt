package fi.aalto.cs.hanami.grading

import org.jetbrains.exposed.v1.jdbc.Database
import java.util.UUID

internal class AssessmentStore(
    db: Database,
    newRevision: () -> String = { UUID.randomUUID().toString() },
    nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val queries = AssessmentQueries(db, nowMillis)
    private val crud = AssessmentCrud(db, newRevision)
    private val sendClaims = AssessmentSendClaims(db, nowMillis)

    fun get(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
    ) = queries.get(courseId, exerciseId, studentId)

    fun put(request: AssessmentWriteRequest) =
        crud.put(
            request.copy(
                assessment = request.assessment.validatedForStorage(),
            ),
        )

    fun claimForSend(request: AssessmentSendClaimRequest) = sendClaims.claim(request)

    fun renewSendClaim(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
        expectedRevision: String,
        owner: String,
    ) = sendClaims.renew(courseId, exerciseId, studentId, expectedRevision, owner)

    fun releaseSendClaim(
        courseId: Long,
        exerciseId: Long,
        studentId: Long,
        expectedRevision: String,
        owner: String,
    ) = sendClaims.release(courseId, exerciseId, studentId, expectedRevision, owner)

    fun deleteInternal(
        courseId: Long,
        exerciseId: Long,
        studentId: Long? = null,
    ) = crud.deleteInternal(courseId, exerciseId, studentId)

    fun getMany(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ) = queries.getMany(courseId, exerciseId, studentIds)

    fun getManyBatched(
        courseId: Long,
        exerciseId: Long,
        studentIds: Collection<Long>,
    ) = queries.getManyBatched(courseId, exerciseId, studentIds)

    fun listReadyPage(
        courseId: Long,
        exerciseId: Long,
        afterStudentId: Long?,
    ) = queries.listReadyPage(courseId, exerciseId, afterStudentId)

    fun listSentForStudentSummaryPage(
        courseId: Long,
        userId: Long,
        after: StudentAssessmentRef?,
    ) = queries.listSentForStudentSummaryPage(courseId, userId, after)

    fun getSentForStudent(
        courseId: Long,
        userId: Long,
        ref: StudentAssessmentRef,
    ) = queries.getSentForStudent(courseId, userId, ref)
}
