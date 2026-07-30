package fi.aalto.cs.hanami.persistence

import fi.aalto.cs.hanami.courses.CourseConfiguration
import fi.aalto.cs.hanami.courses.CourseConfigurationRepository
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CoursePublicationInProgressException
import fi.aalto.cs.hanami.courses.CourseReplacementResult
import fi.aalto.cs.hanami.courses.CourseReplacementStore
import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.grading.AssessmentsTable
import fi.aalto.cs.hanami.templates.TemplateCatalogsTable
import fi.aalto.cs.hanami.templates.TemplateFilesTable
import fi.aalto.cs.hanami.templates.TemplateModulesTable
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

internal class ExposedCourseReplacementStore(
    private val db: Database,
    private val courses: CourseConfigurationRepository,
    private val deletePersistedTemplateCatalog: (Long) -> Unit = ::deleteTemplateCatalogRows,
) : CourseReplacementStore {
    override fun replace(
        courseId: Long,
        expectedRevision: Long,
        configuration: CourseConfiguration,
    ): CourseReplacementResult =
        transaction(db) {
            lockCourseWithoutPublication(courseId)
            val current = courses.get(courseId)
            val invalidateTemplateCatalog =
                current.courseConfigUrl != configuration.courseConfigUrl ||
                    CourseConfigurationValidator.templateExtractionPolicy(current.configuration) !=
                    CourseConfigurationValidator.templateExtractionPolicy(configuration)
            val replaced = courses.replace(courseId, expectedRevision, configuration)
            if (invalidateTemplateCatalog) deletePersistedTemplateCatalog(courseId)
            CourseReplacementResult(replaced, invalidateTemplateCatalog)
        }

    override fun delete(
        courseId: Long,
        expectedRevision: Long,
    ): Boolean =
        transaction(db) {
            lockCourseWithoutPublication(courseId)
            courses.delete(courseId, expectedRevision)
        }

    private fun lockCourseWithoutPublication(courseId: Long) {
        CourseRevisionInvariant.lock(courseId)
        val publicationInProgress =
            AssessmentsTable
                .select(AssessmentsTable.studentId)
                .where {
                    (AssessmentsTable.courseId eq courseId) and
                        (AssessmentsTable.sending eq true)
                }.limit(1)
                .any()
        if (publicationInProgress) throw CoursePublicationInProgressException()
    }
}

private fun deleteTemplateCatalogRows(courseId: Long) {
    TemplateFilesTable.deleteWhere { TemplateFilesTable.courseId eq courseId }
    TemplateModulesTable.deleteWhere { TemplateModulesTable.courseId eq courseId }
    TemplateCatalogsTable.deleteWhere { TemplateCatalogsTable.courseId eq courseId }
}
