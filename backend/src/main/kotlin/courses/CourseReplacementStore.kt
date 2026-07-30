package fi.aalto.cs.hanami.courses

internal data class CourseReplacementResult(
    val course: CourseEntry,
    val templateCatalogInvalidated: Boolean,
)

internal interface CourseReplacementStore {
    fun replace(
        courseId: Long,
        expectedRevision: Long,
        configuration: CourseConfiguration,
    ): CourseReplacementResult

    fun delete(
        courseId: Long,
        expectedRevision: Long,
    ): Boolean
}
