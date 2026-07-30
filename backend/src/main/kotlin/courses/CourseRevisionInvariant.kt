package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.courses.persistence.CourseRevisionStatesTable
import fi.aalto.cs.hanami.validation.JAVASCRIPT_MAX_SAFE_INTEGER
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert

/** Allocates per-course revisions that remain unique after deleting and recreating a course. */
internal object CourseRevisionInvariant {
    fun lock(courseId: Long): Long {
        CourseRevisionStatesTable.upsert(
            onUpdateExclude = listOf(CourseRevisionStatesTable.lastRevision),
        ) {
            it[CourseRevisionStatesTable.courseId] = courseId
            it[CourseRevisionStatesTable.lastRevision] = 0
        }
        return CourseRevisionStatesTable
            .select(CourseRevisionStatesTable.lastRevision)
            .where { CourseRevisionStatesTable.courseId eq courseId }
            .forUpdate()
            .single()
            .get(CourseRevisionStatesTable.lastRevision)
    }

    fun advance(
        courseId: Long,
        previousRevision: Long,
    ): Long {
        check(previousRevision < JAVASCRIPT_MAX_SAFE_INTEGER) { "course revision exhausted" }
        val nextRevision = previousRevision + 1
        check(
            CourseRevisionStatesTable.update({
                (CourseRevisionStatesTable.courseId eq courseId) and
                    (CourseRevisionStatesTable.lastRevision eq previousRevision)
            }) {
                it[CourseRevisionStatesTable.lastRevision] = nextRevision
            } == 1,
        ) {
            "course revision state changed without its lock"
        }
        return nextRevision
    }

    /**
     * Locks the durable course generation and verifies that [expectedRevision] is still current.
     *
     * Course-sensitive mutations must call this inside their transaction before taking any
     * exercise-level lock. Course replacement and deletion take the same lock, so a successful
     * check fences the mutation against configuration replacement until it commits.
     */
    fun lockAndValidate(
        courseId: Long,
        expectedRevision: Long,
    ): Boolean {
        lock(courseId)
        val currentRevision =
            CourseConfigsTable
                .select(CourseConfigsTable.revision)
                .where { CourseConfigsTable.courseId eq courseId }
                .firstOrNull()
                ?.get(CourseConfigsTable.revision)
        return currentRevision == expectedRevision
    }

    fun requireCurrent(
        courseId: Long,
        expectedRevision: Long,
    ) {
        if (!lockAndValidate(courseId, expectedRevision)) throw StaleCourseException()
    }
}

class StaleCourseException : IllegalStateException("course configuration changed since authorization")
