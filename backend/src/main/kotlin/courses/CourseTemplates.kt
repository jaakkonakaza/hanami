package fi.aalto.cs.hanami.courses

import kotlinx.serialization.Serializable

@Serializable
enum class TemplateCatalogState { UNCONFIGURED, READY, STALE, ERROR }

@Serializable
data class TemplateCatalogStatus(
    val source: String?,
    val state: TemplateCatalogState,
    val discoveredModules: Int,
    val cachedModules: Int,
    val failedModules: Int,
    val lastSuccessfulCheckAt: Long?,
    val errorCode: String?,
    val effectiveExtensions: List<String>,
)

interface CourseTemplates {
    suspend fun refresh(course: CourseEntry): TemplateCatalogStatus

    suspend fun status(course: CourseEntry): TemplateCatalogStatus

    fun invalidateCourse(courseId: Long)
}
