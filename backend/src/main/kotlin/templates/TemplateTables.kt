package fi.aalto.cs.hanami.templates

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

internal object TemplateCatalogsTable : Table("template_catalogs") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val sourceUrl = text("source_url")
    val generation = long("generation")
    val state = varchar("state", 24)
    val lastCheckedAt = long("last_checked_at").nullable()
    val lastSuccessfulCheckAt = long("last_successful_check_at").nullable()
    val errorCode = varchar("error_code", 64).nullable()
    val exerciseModulesJson = text("exercise_modules_json")
    override val primaryKey = PrimaryKey(courseId)
}

internal object TemplateModulesTable : Table("template_modules") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val moduleName = varchar("module_name", 255)
    val desiredUrl = text("desired_url")
    val desiredVersion = varchar("desired_version", 64)
    val desiredDescriptorHash = varchar("desired_descriptor_hash", 64)
    val activeDescriptorHash = varchar("active_descriptor_hash", 64).nullable()
    val state = varchar("state", 24)
    val retryAt = long("retry_at").nullable()
    val errorCode = varchar("error_code", 64).nullable()
    override val primaryKey = PrimaryKey(courseId, moduleName)
}

internal object TemplateFilesTable : Table("template_files") {
    val courseId = reference("course_id", CourseConfigsTable.courseId, onDelete = ReferenceOption.CASCADE)
    val moduleName = varchar("module_name", 255)
    val descriptorHash = varchar("descriptor_hash", 64)
    val normalizedPathHash = varchar("normalized_path_hash", 64)
    val normalizedPath = text("normalized_path")
    val basename = varchar("basename", 512)
    val content = text("content")
    val sha256 = varchar("sha256", 64)
    override val primaryKey = PrimaryKey(courseId, moduleName, descriptorHash, normalizedPathHash)

    init {
        index(false, courseId, moduleName, descriptorHash, basename)
    }
}
