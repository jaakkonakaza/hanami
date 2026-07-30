package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.grading.persistence.RubricsTable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

data class VersionedRubric(
    val rubric: Rubric,
    val revision: Long,
)

sealed interface RubricWriteOutcome {
    data class Saved(
        val revision: Long,
    ) : RubricWriteOutcome

    data object PreconditionFailed : RubricWriteOutcome

    data object StaleCourse : RubricWriteOutcome

    data object PublicationInProgress : RubricWriteOutcome
}

sealed interface RubricDeleteOutcome {
    data object Deleted : RubricDeleteOutcome

    data object PreconditionFailed : RubricDeleteOutcome

    data object StaleCourse : RubricDeleteOutcome

    data object PublicationInProgress : RubricDeleteOutcome
}

internal class RubricStore(
    private val db: Database,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun get(
        courseId: Long,
        exerciseId: Long,
    ): VersionedRubric? =
        transaction(db) {
            RubricsTable
                .selectAll()
                .where { (RubricsTable.courseId eq courseId) and (RubricsTable.exerciseId eq exerciseId) }
                .firstOrNull()
                ?.let {
                    VersionedRubric(
                        rubric = Rubric.parse(it[RubricsTable.content]),
                        revision = it[RubricsTable.revision],
                    )
                }
        }

    fun put(
        courseId: Long,
        exerciseId: Long,
        rubric: Rubric,
        updatedByUserId: Long,
        expectedRevision: Long?,
        expectedCourseRevision: Long,
    ): RubricWriteOutcome {
        return transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                return@transaction RubricWriteOutcome.StaleCourse
            }
            val lastAllocatedRevision = RubricPublicationInvariant.lockExercise(courseId, exerciseId)
            val currentRevision =
                RubricsTable
                    .selectAll()
                    .where {
                        (RubricsTable.courseId eq courseId) and
                            (RubricsTable.exerciseId eq exerciseId)
                    }.forUpdate()
                    .firstOrNull()
                    ?.get(RubricsTable.revision)
            if (currentRevision != expectedRevision) return@transaction RubricWriteOutcome.PreconditionFailed
            if (RubricPublicationInvariant.publicationInProgress(courseId, exerciseId)) {
                return@transaction RubricWriteOutcome.PublicationInProgress
            }
            val revision =
                RubricPublicationInvariant.advanceRubricRevision(
                    courseId,
                    exerciseId,
                    lastAllocatedRevision,
                )
            val updatedAtMillis = nowMillis()
            val changed =
                if (expectedRevision == null) {
                    RubricsTable
                        .insert {
                            it[RubricsTable.courseId] = courseId
                            it[RubricsTable.exerciseId] = exerciseId
                            it[RubricsTable.content] = Rubric.encode(rubric)
                            it[RubricsTable.updatedByUserId] = updatedByUserId
                            it[RubricsTable.revision] = revision
                            it[RubricsTable.updatedAtMillis] = updatedAtMillis
                        }.insertedCount
                } else {
                    RubricsTable.update({
                        (RubricsTable.courseId eq courseId) and
                            (RubricsTable.exerciseId eq exerciseId) and
                            (RubricsTable.revision eq expectedRevision)
                    }) {
                        it[RubricsTable.content] = Rubric.encode(rubric)
                        it[RubricsTable.updatedByUserId] = updatedByUserId
                        it[RubricsTable.revision] = revision
                        it[RubricsTable.updatedAtMillis] = updatedAtMillis
                    }
                }
            if (changed == 1) {
                RubricWriteOutcome.Saved(revision)
            } else {
                RubricWriteOutcome.PreconditionFailed
            }
        }
    }

    fun delete(
        courseId: Long,
        exerciseId: Long,
        expectedRevision: Long,
        expectedCourseRevision: Long,
    ): RubricDeleteOutcome =
        transaction(db) {
            if (!CourseRevisionInvariant.lockAndValidate(courseId, expectedCourseRevision)) {
                return@transaction RubricDeleteOutcome.StaleCourse
            }
            RubricPublicationInvariant.lockExercise(courseId, exerciseId)
            val currentRevision =
                RubricsTable
                    .select(RubricsTable.revision)
                    .where {
                        (RubricsTable.courseId eq courseId) and
                            (RubricsTable.exerciseId eq exerciseId)
                    }.firstOrNull()
                    ?.get(RubricsTable.revision)
            if (currentRevision != expectedRevision) return@transaction RubricDeleteOutcome.PreconditionFailed
            if (RubricPublicationInvariant.publicationInProgress(courseId, exerciseId)) {
                return@transaction RubricDeleteOutcome.PublicationInProgress
            }
            val deleted =
                RubricsTable.deleteWhere {
                    (RubricsTable.courseId eq courseId) and
                        (RubricsTable.exerciseId eq exerciseId) and
                        (RubricsTable.revision eq expectedRevision)
                } > 0
            if (deleted) RubricDeleteOutcome.Deleted else RubricDeleteOutcome.PreconditionFailed
        }

    fun infoByExerciseIds(
        courseId: Long,
        exerciseIds: Set<Long>,
    ): Map<Long, RubricInfo> {
        if (exerciseIds.isEmpty()) return emptyMap()
        return transaction(db) {
            buildMap {
                exerciseIds.chunked(RUBRIC_INFO_QUERY_BATCH_SIZE).forEach { batch ->
                    RubricsTable
                        .selectAll()
                        .where {
                            (RubricsTable.courseId eq courseId) and
                                (RubricsTable.exerciseId inList batch)
                        }.map(ResultRow::rubricInfo)
                        .forEach { rubric -> put(rubric.exerciseId, rubric) }
                }
            }
        }
    }

    private companion object {
        const val RUBRIC_INFO_QUERY_BATCH_SIZE = 1_000
    }
}

private fun ResultRow.rubricInfo(): RubricInfo {
    val rubric = Rubric.parse(this[RubricsTable.content])
    return RubricInfo(
        exerciseId = this[RubricsTable.exerciseId],
        title = rubric.title,
        maxTotal = rubric.maxTotal,
        revision = this[RubricsTable.revision],
        updatedAtMillis = this[RubricsTable.updatedAtMillis],
        type = rubric.type,
        aggregation = rubric.aggregation,
    )
}
