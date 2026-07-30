package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.grading.persistence.RubricRevisionStatesTable
import fi.aalto.cs.hanami.grading.persistence.RubricsTable
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert

/**
 * Database invariant shared by rubric writes, assessment saves, and publication claims.
 *
 * Every operation first locks one durable per-exercise state row. A publication claim verifies its
 * rubric while holding that lock and then leaves `assessments.sending` set until publication is
 * recorded or released. Rubric mutations refuse to run while such a claim exists. The invariant
 * therefore remains in the database while external delivery runs, without keeping a transaction
 * open across the network or serializing unrelated exercises in the same course.
 */
internal object RubricPublicationInvariant {
    fun lockExercise(
        courseId: Long,
        exerciseId: Long,
    ): Long {
        RubricRevisionStatesTable.upsert(
            onUpdateExclude = listOf(RubricRevisionStatesTable.lastRevision),
        ) {
            it[RubricRevisionStatesTable.courseId] = courseId
            it[RubricRevisionStatesTable.exerciseId] = exerciseId
            it[RubricRevisionStatesTable.lastRevision] = 0
        }
        return RubricRevisionStatesTable
            .select(RubricRevisionStatesTable.lastRevision)
            .where {
                (RubricRevisionStatesTable.courseId eq courseId) and
                    (RubricRevisionStatesTable.exerciseId eq exerciseId)
            }.forUpdate()
            .single()
            .get(RubricRevisionStatesTable.lastRevision)
    }

    fun advanceRubricRevision(
        courseId: Long,
        exerciseId: Long,
        previousRevision: Long,
    ): Long {
        check(previousRevision < JAVASCRIPT_MAX_SAFE_INTEGER) { "rubric revision exhausted" }
        val nextRevision = previousRevision + 1
        check(
            RubricRevisionStatesTable.update({
                (RubricRevisionStatesTable.courseId eq courseId) and
                    (RubricRevisionStatesTable.exerciseId eq exerciseId) and
                    (RubricRevisionStatesTable.lastRevision eq previousRevision)
            }) {
                it[RubricRevisionStatesTable.lastRevision] = nextRevision
            } == 1,
        ) {
            "rubric revision state changed without its exercise lock"
        }
        return nextRevision
    }

    fun currentRubric(
        courseId: Long,
        exerciseId: Long,
    ): VersionedRubric? =
        RubricsTable
            .selectAll()
            .where {
                (RubricsTable.courseId eq courseId) and
                    (RubricsTable.exerciseId eq exerciseId)
            }.firstOrNull()
            ?.let {
                VersionedRubric(
                    rubric = Rubric.parse(it[RubricsTable.content]),
                    revision = it[RubricsTable.revision],
                )
            }

    fun publicationInProgress(
        courseId: Long,
        exerciseId: Long,
    ): Boolean =
        AssessmentsTable
            .select(AssessmentsTable.studentId)
            .where {
                (AssessmentsTable.courseId eq courseId) and
                    (AssessmentsTable.exerciseId eq exerciseId) and
                    (AssessmentsTable.sending eq true)
            }.limit(1)
            .any()
}
