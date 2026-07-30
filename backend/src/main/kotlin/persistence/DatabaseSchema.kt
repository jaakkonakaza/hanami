package fi.aalto.cs.hanami.persistence

import fi.aalto.cs.hanami.auth.FrontendSessionsTable
import fi.aalto.cs.hanami.auth.LtiNoncesTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionAnnotationsTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionCourseUsageTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionFilesTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionRequestsTable
import fi.aalto.cs.hanami.codequestions.CodeQuestionUsageTable
import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.courses.persistence.CourseGradersTable
import fi.aalto.cs.hanami.courses.persistence.CourseManualGradingExercisesTable
import fi.aalto.cs.hanami.courses.persistence.CourseRevisionStatesTable
import fi.aalto.cs.hanami.feedback.persistence.DocumentsTable
import fi.aalto.cs.hanami.grading.AssessmentMembersTable
import fi.aalto.cs.hanami.grading.AssessmentsTable
import fi.aalto.cs.hanami.grading.AutoAssignmentPlanEligibilitiesTable
import fi.aalto.cs.hanami.grading.AutoAssignmentPlanRowsTable
import fi.aalto.cs.hanami.grading.AutoAssignmentPlansTable
import fi.aalto.cs.hanami.grading.GradingAssignmentsTable
import fi.aalto.cs.hanami.grading.persistence.RubricRevisionStatesTable
import fi.aalto.cs.hanami.grading.persistence.RubricsTable
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilitiesTable
import fi.aalto.cs.hanami.preferences.UserPreferencesTable
import fi.aalto.cs.hanami.templates.TemplateCatalogsTable
import fi.aalto.cs.hanami.templates.TemplateFilesTable
import fi.aalto.cs.hanami.templates.TemplateModulesTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

object DatabaseSchema {
    private const val POSTGRES_INITIALIZATION_LOCK_ID = 0x48616E616D69L

    fun initializePostgres(database: Database) {
        initialize(database, "SELECT pg_advisory_xact_lock($POSTGRES_INITIALIZATION_LOCK_ID)")
    }

    fun initializeH2(database: Database) {
        initialize(database)
    }

    private fun initialize(
        database: Database,
        lockStatement: String? = null,
    ) {
        transaction(database) {
            lockStatement?.let { exec(it) }
            SchemaUtils.create(
                CourseConfigsTable,
                CourseRevisionStatesTable,
                CourseGradersTable,
                CourseManualGradingExercisesTable,
                DocumentsTable,
                RubricRevisionStatesTable,
                RubricsTable,
                AssessmentsTable,
                AssessmentMembersTable,
                GradingAssignmentsTable,
                AutoAssignmentPlansTable,
                AutoAssignmentPlanRowsTable,
                AutoAssignmentPlanEligibilitiesTable,
                UserPreferencesTable,
                TemplateCatalogsTable,
                TemplateModulesTable,
                TemplateFilesTable,
                ManualGradingCapabilitiesTable,
                FrontendSessionsTable,
                LtiNoncesTable,
                CodeQuestionRequestsTable,
                CodeQuestionFilesTable,
                CodeQuestionAnnotationsTable,
                CodeQuestionUsageTable,
                CodeQuestionCourseUsageTable,
            )
        }
    }
}
