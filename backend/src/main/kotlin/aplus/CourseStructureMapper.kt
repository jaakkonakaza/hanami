package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.aplus.client.dto.ExerciseDto
import fi.aalto.cs.aplus.client.dto.ExerciseModuleDto
import fi.aalto.cs.aplus.client.dto.StudentDto
import fi.aalto.cs.aplus.client.dto.StudentField
import fi.aalto.cs.aplus.courseconfig.CourseConfig
import fi.aalto.cs.hanami.concurrency.mapConcurrent
import fi.aalto.cs.hanami.courseconfig.CourseConfigLoader
import fi.aalto.cs.hanami.courses.CourseAssignment
import fi.aalto.cs.hanami.courses.CourseEntry
import fi.aalto.cs.hanami.courses.CourseExerciseSource
import fi.aalto.cs.hanami.courses.CourseModule
import fi.aalto.cs.hanami.courses.CourseSnapshot
import fi.aalto.cs.hanami.courses.CourseStructure
import fi.aalto.cs.hanami.courses.CourseStructureLimits
import fi.aalto.cs.hanami.courses.CourseWeek
import fi.aalto.cs.hanami.courses.CourseWeekSource
import fi.aalto.cs.hanami.courses.DataFreshness
import fi.aalto.cs.hanami.courses.ExerciseFileField
import fi.aalto.cs.hanami.courses.StudentRosterLimits
import fi.aalto.cs.hanami.courses.StudentRosterValidationException
import fi.aalto.cs.hanami.courses.StudentView
import fi.aalto.cs.hanami.courses.projectRequestedStudents
import fi.aalto.cs.hanami.courses.projectStudentRoster
import fi.aalto.cs.hanami.grading.MAX_GRADING_POINTS
import fi.aalto.cs.hanami.outbound.OutboundResourceFetcher
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json

private suspend fun fetchExerciseForms(
    aplus: AplusClient,
    token: String,
    exercises: List<ProjectedCourseExercise>,
    languages: Set<String>,
    concurrency: Int,
): Map<Long, ProjectedExerciseForm> {
    val forms =
        mapConcurrent(exercises, concurrency) { exercise ->
            val body = aplus.read(token) { it.exercise(exercise.id) }
            exercise.id to projectExerciseForm(body, languages)
        }.toMap()
    requireExerciseFormTotalWithinLimit(forms)
    return forms
}

internal fun requireExerciseFormTotalWithinLimit(forms: Map<Long, ProjectedExerciseForm>) {
    val fileFieldCount = forms.values.sumOf { it.fileFields.size.toLong() }
    requireValidCourseStructure(
        fileFieldCount <= CourseStructureLimits.MAX_FILE_FIELDS,
        CourseStructureValidationError.TOO_MANY_FILE_FIELDS,
    )
}

internal enum class CourseStructureValidationError(
    val code: String,
) {
    TOO_MANY_WEEKS("TOO_MANY_WEEKS"),
    INVALID_COURSE_CONFIG("INVALID_COURSE_CONFIG"),
    INVALID_WEEK("INVALID_WEEK"),
    DUPLICATE_WEEK_ID("DUPLICATE_WEEK_ID"),
    TOO_MANY_EXERCISES("TOO_MANY_EXERCISES"),
    INVALID_EXERCISE("INVALID_EXERCISE"),
    DUPLICATE_EXERCISE_ID("DUPLICATE_EXERCISE_ID"),
    TOO_MANY_FORM_FIELDS("TOO_MANY_FORM_FIELDS"),
    TOO_MANY_FILE_FIELDS("TOO_MANY_FILE_FIELDS"),
    INVALID_FILE_FIELD("INVALID_FILE_FIELD"),
    DUPLICATE_FILE_FIELD_KEY("DUPLICATE_FILE_FIELD_KEY"),
    DUPLICATE_FILENAME("DUPLICATE_FILENAME"),
    SNAPSHOT_TOO_LARGE("SNAPSHOT_TOO_LARGE"),
}

internal class CourseStructureValidationException(
    val validationError: CourseStructureValidationError,
) : AplusException("A+ course structure is invalid: ${validationError.code}")

internal data class ProjectedCourseConfig(
    val name: String,
    val exerciseModules: Map<Long, Map<String, String>>,
)

internal data class ProjectedCourseExercise(
    val id: Long,
    val displayName: String,
    val maxPoints: Int,
)

internal data class ProjectedCourseModule(
    val id: Long,
    val displayName: String,
    val exercises: List<ProjectedCourseExercise>,
)

internal data class ProjectedFileField(
    val key: String,
    val defaultFilename: String,
    val localizedFilenames: Map<String, String>,
) {
    fun localized(lang: String): ExerciseFileField =
        ExerciseFileField(
            key = key,
            filename = localizedFilenames[lang] ?: defaultFilename,
        )
}

internal data class ProjectedExerciseForm(
    val fileFields: List<ProjectedFileField>,
)

internal data class CourseStructureBase(
    val config: ProjectedCourseConfig?,
    val modules: List<ProjectedCourseModule>,
    val exerciseForms: Map<Long, ProjectedExerciseForm>,
) {
    fun retainedWeightBytes(): Long {
        var bytes = 128L
        config?.let { projected ->
            bytes += 64L + projected.name.utf8Bytes()
            projected.exerciseModules.forEach { (_, mappings) ->
                bytes += 64L
                mappings.forEach { (language, module) ->
                    bytes += 48L + language.utf8Bytes() + module.utf8Bytes()
                }
            }
        }
        modules.forEach { module ->
            bytes += 64L + module.displayName.utf8Bytes()
            bytes += module.exercises.sumOf { 48L + it.displayName.utf8Bytes() }
        }
        exerciseForms.forEach { (_, form) ->
            bytes += 64L
            form.fileFields.forEach { field ->
                bytes += 64L + field.key.utf8Bytes() + field.defaultFilename.utf8Bytes()
                field.localizedFilenames.forEach { (language, filename) ->
                    bytes += 48L + language.utf8Bytes() + filename.utf8Bytes()
                }
            }
        }
        return bytes
    }
}

internal fun validatedCourseModules(modules: List<ExerciseModuleDto>): List<ProjectedCourseModule> {
    requireValidCourseStructure(
        modules.size <= CourseStructureLimits.MAX_WEEKS,
        CourseStructureValidationError.TOO_MANY_WEEKS,
    )
    val weekIds = HashSet<Long>(modules.size)
    val exerciseIds = HashSet<Long>()
    var exerciseCount = 0
    return modules.map { module ->
        requireValidCourseStructure(
            module.id.isJavaScriptSafePositiveInteger() &&
                module.displayName.isValidBoundedText(CourseStructureLimits.MAX_WEEK_NAME_CHARS),
            CourseStructureValidationError.INVALID_WEEK,
        )
        requireValidCourseStructure(
            weekIds.add(module.id),
            CourseStructureValidationError.DUPLICATE_WEEK_ID,
        )
        exerciseCount += module.exercises.size
        requireValidCourseStructure(
            exerciseCount <= CourseStructureLimits.MAX_EXERCISES,
            CourseStructureValidationError.TOO_MANY_EXERCISES,
        )
        val exercises =
            module.exercises.mapNotNull { exercise ->
                // A+ sends false, null, or [] for exercises with no submittable files.
                // An omitted value also decodes as false.
                if (!exercise.hasSubmittableFiles) return@mapNotNull null
                // Zero max_points is legal in listings. GradePublicationPreparer rejects it before publishing.
                requireValidCourseStructure(
                    exercise.id.isJavaScriptSafePositiveInteger() &&
                        exercise.displayName.isValidBoundedText(CourseStructureLimits.MAX_EXERCISE_NAME_CHARS) &&
                        exercise.maxPoints in 0..MAX_GRADING_POINTS,
                    CourseStructureValidationError.INVALID_EXERCISE,
                )
                requireValidCourseStructure(
                    exerciseIds.add(exercise.id),
                    CourseStructureValidationError.DUPLICATE_EXERCISE_ID,
                )
                ProjectedCourseExercise(
                    id = exercise.id,
                    displayName = exercise.displayName,
                    maxPoints = exercise.maxPoints,
                )
            }
        ProjectedCourseModule(
            id = module.id,
            displayName = module.displayName,
            exercises = exercises,
        )
    }
}

private fun buildWeeks(
    courseModules: List<ProjectedCourseModule>,
    courseConfig: ProjectedCourseConfig?,
    lang: String,
): List<CourseWeekSource> =
    courseModules.map { courseModule ->
        CourseWeekSource(
            name = courseModule.displayName,
            id = courseModule.id,
            exercises =
                courseModule.exercises
                    .map { exercise ->
                        CourseExerciseSource(
                            id = exercise.id,
                            name = exercise.displayName,
                            moduleName = courseConfig?.exerciseModules?.get(exercise.id)?.get(lang) ?: exercise.displayName,
                            maxPoints = exercise.maxPoints,
                        )
                    },
        )
    }

internal fun projectExerciseForm(
    body: ExerciseDto,
    languages: Set<String>,
): ProjectedExerciseForm {
    val info = body.exerciseInfo ?: return ProjectedExerciseForm(emptyList())
    val specs = info.formSpec
    requireValidCourseStructure(
        specs.size <= CourseStructureLimits.MAX_FORM_FIELDS_PER_EXERCISE,
        CourseStructureValidationError.TOO_MANY_FORM_FIELDS,
    )
    // form_i18n maps untranslated titles to language maps, with one entry per field.
    requireValidCourseStructure(
        info.formI18n.size <= CourseStructureLimits.MAX_FORM_FIELDS_PER_EXERCISE,
        CourseStructureValidationError.TOO_MANY_FORM_FIELDS,
    )
    specs.forEach { spec ->
        requireValidCourseStructure(
            spec.type.isValidBoundedText(CourseStructureLimits.MAX_FORM_FIELD_TYPE_CHARS),
            CourseStructureValidationError.INVALID_FILE_FIELD,
        )
    }
    val keys = HashSet<String>()
    // A+ accepts only the exact lowercase type "file". Treating "File" as a file would offer an invalid upload.
    val fields =
        info.fileFields().map { spec ->
            requireValidCourseStructure(
                spec.key.isValidBoundedText(CourseStructureLimits.MAX_FILE_FIELD_KEY_CHARS),
                CourseStructureValidationError.INVALID_FILE_FIELD,
            )
            requireValidCourseStructure(
                keys.add(spec.key),
                CourseStructureValidationError.DUPLICATE_FILE_FIELD_KEY,
            )
            // Translations are exact filenames. Only fallback titles can carry the mooc-grader i18n_ prefix.
            val translations = info.formI18n[spec.title].orEmpty()
            val localized =
                languages
                    .mapNotNull { language ->
                        translations[language]?.let { language to validatedFilename(it) }
                    }.toMap()
            ProjectedFileField(spec.key, validatedFilename(spec.filename), localized)
        }
    validateUniqueFilenames(fields, languages)
    return ProjectedExerciseForm(fields)
}

private fun validateUniqueFilenames(
    fields: List<ProjectedFileField>,
    languages: Set<String>,
) {
    requireValidCourseStructure(
        fields.map(ProjectedFileField::defaultFilename).distinct().size == fields.size,
        CourseStructureValidationError.DUPLICATE_FILENAME,
    )
    languages.forEach { language ->
        requireValidCourseStructure(
            fields
                .map { it.localizedFilenames[language] ?: it.defaultFilename }
                .distinct()
                .size == fields.size,
            CourseStructureValidationError.DUPLICATE_FILENAME,
        )
    }
}

private fun projectedCourseConfig(
    config: CourseConfig.Document?,
    modules: List<ProjectedCourseModule>,
    languages: Set<String>,
): ProjectedCourseConfig? =
    config?.let {
        requireValidCourseStructure(
            it.name.isValidBoundedText(CourseStructureLimits.MAX_COURSE_CONFIG_NAME_CHARS),
            CourseStructureValidationError.INVALID_COURSE_CONFIG,
        )
        val exerciseIds = modules.flatMapTo(mutableSetOf()) { module -> module.exercises.map(ProjectedCourseExercise::id) }
        ProjectedCourseConfig(
            name = it.name,
            exerciseModules =
                it.exerciseModules
                    .filterKeys(exerciseIds::contains)
                    .mapValues { (_, mappings) -> mappings.filterKeys(languages::contains) },
        )
    }

internal suspend fun fetchStudents(
    aplus: AplusClient,
    token: String,
    entry: CourseEntry,
): List<StudentView> =
    timedSnapshotOperation("Fetch students") {
        aplus
            .read(token) { it.students(entry.id, maxResults = StudentRosterLimits.MAX_STUDENTS) }
            .let { projectAplusStudents(it, aplus) }
    }

internal suspend fun fetchStudentsByIds(
    aplus: AplusClient,
    token: String,
    entry: CourseEntry,
    studentIds: Set<Long>,
): List<StudentView> {
    if (studentIds.isEmpty()) return emptyList()
    return timedSnapshotOperation("Fetch selected students") {
        aplus
            .read(token) {
                it.students(entry.id, StudentField.ID, studentIds.sorted().map(Long::toString), maxResults = studentIds.size)
            }.let { projectAplusStudents(it, aplus, studentIds) }
    }
}

private fun projectAplusStudents(
    raw: List<StudentDto>,
    aplus: AplusClient,
    requestedIds: Set<Long>? = null,
): List<StudentView> {
    val students = raw.map { it.toStudentView(aplus) }
    return try {
        if (requestedIds == null) {
            projectStudentRoster(students)
        } else {
            projectRequestedStudents(students, requestedIds)
        }
    } catch (error: StudentRosterValidationException) {
        throw AplusProjectionException("INVALID_STUDENT_ROSTER_${error.validationError.name}", error)
    }
}

/**
 * [StudentDto.email] can be blank for accounts created from course configurations or clones.
 * Roster identity uses the student ID.
 */
private fun StudentDto.toStudentView(aplus: AplusClient): StudentView {
    val participantPage = summaryHtml
    requireAplusProjection(
        participantPage == null ||
            (
                participantPage.length <= StudentRosterLimits.MAX_PARTICIPANT_URL_CHARS &&
                    participantPage.none(Char::isISOControl)
            ),
        "INVALID_STUDENT_PARTICIPANT_URL",
    )
    return StudentView(
        id = id,
        username = username,
        fullName = fullName,
        email = email,
        studentId = studentId,
        tagSlugs = tagSlugs,
        participantPageUrl = participantPage?.let(aplus::validateAplusUrl),
    )
}

internal suspend fun buildCourseStructureBase(
    aplus: AplusClient,
    token: String,
    entry: CourseEntry,
    outboundResources: OutboundResourceFetcher,
    concurrency: Int = 16,
): CourseStructureBase {
    val (config, courseModules) =
        coroutineScope {
            val config = async { entry.courseConfigUrl?.let { CourseConfigLoader.fetch(it, outboundResources) } }
            val courseModules =
                async { aplus.read(token) { it.exerciseModules(entry.id) } }
            config.await() to courseModules.await()
        }
    val modules = validatedCourseModules(courseModules)
    val languages = entry.languages.toSet()
    val projectedConfig = projectedCourseConfig(config, modules, languages)
    val forms =
        timedSnapshotOperation("Fetch exercise form specs") {
            fetchExerciseForms(
                aplus,
                token,
                modules.flatMap(ProjectedCourseModule::exercises),
                languages,
                concurrency,
            )
        }
    return CourseStructureBase(projectedConfig, modules, forms)
}

internal fun localizeCourseStructure(
    entry: CourseEntry,
    lang: String,
    base: CourseStructureBase,
): CourseStructure {
    val weeks = buildWeeks(base.modules, base.config, lang)
    val fileFields =
        base.exerciseForms.mapValues { (_, form) ->
            form.fileFields.map { it.localized(lang) }
        }
    val snapshot =
        CourseSnapshot(
            courseId = entry.id,
            lang = lang,
            courseConfigName = base.config?.name.orEmpty(),
            fetchedAtMillis = System.currentTimeMillis(),
            freshness = DataFreshness.FRESH,
            refreshing = false,
            weeks =
                weeks.map { week ->
                    CourseWeek(
                        id = week.id,
                        name = week.name,
                        modules =
                            week.exercises
                                .groupBy { it.moduleName }
                                .map { (moduleName, exercises) ->
                                    CourseModule(
                                        name = moduleName,
                                        assignments =
                                            exercises.map { exercise ->
                                                CourseAssignment(
                                                    id = exercise.id,
                                                    name = exercise.name,
                                                    maxPoints = exercise.maxPoints,
                                                    fileFields = fileFields[exercise.id].orEmpty(),
                                                )
                                            },
                                    )
                                }.sortedBy { it.name },
                    )
                },
        )
    requireCourseSnapshotFits(snapshot)
    return CourseStructure(
        snapshot = snapshot,
        sourceWeeks = weeks,
        fileFieldsByExercise = fileFields,
    )
}

internal fun requireCourseSnapshotFits(snapshot: CourseSnapshot) {
    val bytes = Json.encodeToString(CourseSnapshot.serializer(), snapshot).encodeToByteArray().size
    requireValidCourseStructure(
        bytes <= CourseStructureLimits.MAX_SERIALIZED_SNAPSHOT_BYTES,
        CourseStructureValidationError.SNAPSHOT_TOO_LARGE,
    )
}

private fun validatedFilename(filename: String): String {
    val segments = filename.split('/')
    requireValidCourseStructure(
        filename.isValidBoundedText(CourseStructureLimits.MAX_FILENAME_CHARS) &&
            !filename.startsWith('/') &&
            '\\' !in filename &&
            segments.none { it.isEmpty() || it == "." || it == ".." },
        CourseStructureValidationError.INVALID_FILE_FIELD,
    )
    return filename
}

private fun String.isValidBoundedText(maxChars: Int): Boolean = isNotBlank() && length <= maxChars && none(Char::isISOControl)

private fun String.utf8Bytes(): Long = encodeToByteArray().size.toLong()

private fun requireValidCourseStructure(
    condition: Boolean,
    error: CourseStructureValidationError,
) {
    if (!condition) throw CourseStructureValidationException(error)
}
