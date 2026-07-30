package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.courses.persistence.CourseConfigsTable
import fi.aalto.cs.hanami.courses.persistence.CourseGradersTable
import fi.aalto.cs.hanami.courses.persistence.CourseManualGradingExercisesTable
import fi.aalto.cs.hanami.outbound.OutboundResourcePolicy
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.LikePattern
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.net.URI
import java.sql.SQLException

internal class CourseConfigurationRepository(
    private val db: Database,
    private val outboundPolicy: OutboundResourcePolicy = OutboundResourcePolicy.STRICT,
    private val aplusOrigin: URI? = null,
) {
    fun get(courseId: Long): CourseEntry =
        transaction(db) { load(courseId) }
            ?: throw UnknownCourseException(courseId)

    fun find(courseId: Long): CourseEntry? = transaction(db) { load(courseId) }

    fun exists(courseId: Long): Boolean =
        transaction(db) {
            CourseConfigsTable
                .select(CourseConfigsTable.courseId)
                .where { CourseConfigsTable.courseId eq courseId }
                .limit(1)
                .any()
        }

    fun existingIds(courseIds: Collection<Long>): Set<Long> =
        transaction(db) {
            courseIds
                .distinct()
                .chunked(EXISTENCE_QUERY_BATCH_SIZE)
                .flatMapTo(mutableSetOf()) { batch ->
                    CourseConfigsTable
                        .select(CourseConfigsTable.courseId)
                        .where { CourseConfigsTable.courseId inList batch }
                        .map { it[CourseConfigsTable.courseId] }
                }
        }

    fun summary(courseId: Long): CourseSummaryProjection? =
        transaction(db) {
            CourseConfigsTable
                .select(summaryColumns)
                .where { CourseConfigsTable.courseId eq courseId }
                .limit(1)
                .firstOrNull()
                ?.let(::decodeSummary)
        }

    fun summaryBySlug(slug: String): CourseSummaryProjection? =
        transaction(db) {
            CourseConfigsTable
                .select(summaryColumns)
                .where { CourseConfigsTable.slug eq slug }
                .limit(1)
                .firstOrNull()
                ?.let(::decodeSummary)
        }

    fun publicSummaries(
        afterCourseId: Long?,
        limit: Int,
        search: String?,
    ): CourseSummaryPage =
        transaction(db) {
            val rows =
                CourseConfigsTable
                    .select(summaryColumns)
                    .where {
                        summaryPageCondition(
                            afterCourseId = afterCourseId,
                            search = search,
                            listedOnly = true,
                        )
                    }.orderBy(CourseConfigsTable.courseId to SortOrder.ASC)
                    .limit(limit + 1)
                    .map(::decodeSummary)
            rows.toSummaryPage(limit)
        }

    fun visibleSummaries(
        courseIds: Collection<Long>,
        alwaysVisibleCourseIds: Set<Long>,
        afterCourseId: Long?,
        limit: Int,
        search: String?,
    ): CourseSummaryPage =
        transaction(db) {
            val visible = mutableListOf<CourseSummaryProjection>()
            courseIds
                .asSequence()
                .distinct()
                .filter { afterCourseId == null || it > afterCourseId }
                .sorted()
                .chunked(EXISTENCE_QUERY_BATCH_SIZE)
                .forEach { batch ->
                    if (visible.size > limit) return@forEach
                    CourseConfigsTable
                        .select(summaryColumns)
                        .where {
                            (CourseConfigsTable.courseId inList batch) and
                                summaryPageCondition(
                                    afterCourseId = null,
                                    search = search,
                                    listedOnly = false,
                                )
                        }.orderBy(CourseConfigsTable.courseId to SortOrder.ASC)
                        .mapTo(visible) { row -> decodeSummary(row) }
                    visible.removeAll { !it.listed && it.id !in alwaysVisibleCourseIds }
                }
            visible.toSummaryPage(limit)
        }

    fun courseForManualGradingExercise(exerciseId: Long): ManualGradingCourseReference? =
        transaction(db) {
            CourseManualGradingExercisesTable
                .innerJoin(CourseConfigsTable)
                .select(
                    CourseManualGradingExercisesTable.courseId,
                    CourseConfigsTable.revision,
                ).where { CourseManualGradingExercisesTable.exerciseId eq exerciseId }
                .firstOrNull()
                ?.let {
                    ManualGradingCourseReference(
                        courseId = it[CourseManualGradingExercisesTable.courseId],
                        revision = it[CourseConfigsTable.revision],
                    )
                }
        }

    fun create(configuration: CourseConfiguration): CourseEntry {
        val normalized = validate(configuration)
        return try {
            transaction(db) {
                requireCourseIdentityAvailable(normalized)
                requireUnclaimedManualGradingExercises(normalized)
                val previousRevision = CourseRevisionInvariant.lock(normalized.id)
                val revision = CourseRevisionInvariant.advance(normalized.id, previousRevision)
                CourseConfigsTable.insert {
                    it[courseId] = normalized.id
                    it[slug] = normalized.slug
                    it[name] = normalized.name
                    it[languages] = json.encodeToString(normalized.languages)
                    it[highlightLanguages] = json.encodeToString(normalized.highlightLanguages)
                    it[ltiLoginUrl] = normalized.ltiLoginUrl
                    it[listed] = normalized.listed
                    it[searchText] = courseSummarySearchText(normalized)
                    it[schemaVersion] = normalized.schemaVersion
                    it[CourseConfigsTable.revision] = revision
                    it[CourseConfigsTable.configuration] = json.encodeToString(normalized)
                }
                CourseGradersTable.batchInsert(normalized.graders) { grader ->
                    this[CourseGradersTable.courseId] = normalized.id
                    this[CourseGradersTable.userId] = grader.userId
                }
                CourseManualGradingExercisesTable.batchInsert(normalized.manualGradingExercises) { exerciseId ->
                    this[CourseManualGradingExercisesTable.exerciseId] = exerciseId
                    this[CourseManualGradingExercisesTable.courseId] = normalized.id
                }
                CourseEntry(normalized, revision)
            }
        } catch (error: ExposedSQLException) {
            throw mapConstraintViolation(error, normalized)
        }
    }

    fun replace(
        courseId: Long,
        expectedRevision: Long,
        configuration: CourseConfiguration,
    ): CourseEntry {
        if (configuration.id != courseId) {
            throw CourseConfigurationValidationException("$.id", "course id cannot be changed")
        }
        val normalized = validate(configuration)
        return try {
            transaction(db) {
                val previousRevision = CourseRevisionInvariant.lock(courseId)
                val current = load(courseId) ?: throw UnknownCourseException(courseId)
                if (normalized.slug != current.slug) {
                    throw CourseConfigurationValidationException("$.slug", "course slug cannot be changed")
                }
                requireSlugAvailable(courseId, normalized.slug)
                requireUnclaimedManualGradingExercises(normalized)
                val nextRevision = CourseRevisionInvariant.advance(courseId, previousRevision)
                val changed =
                    CourseConfigsTable.update({
                        (CourseConfigsTable.courseId eq courseId) and
                            (CourseConfigsTable.revision eq expectedRevision)
                    }) {
                        it[slug] = normalized.slug
                        it[name] = normalized.name
                        it[languages] = json.encodeToString(normalized.languages)
                        it[highlightLanguages] = json.encodeToString(normalized.highlightLanguages)
                        it[ltiLoginUrl] = normalized.ltiLoginUrl
                        it[listed] = normalized.listed
                        it[searchText] = courseSummarySearchText(normalized)
                        it[schemaVersion] = normalized.schemaVersion
                        it[revision] = nextRevision
                        it[CourseConfigsTable.configuration] = json.encodeToString(normalized)
                    }
                if (changed != 1) throw RevisionConflictException()
                val currentGraders = current.graders.mapTo(mutableSetOf()) { it.userId }
                val nextGraders = normalized.graders.mapTo(mutableSetOf()) { it.userId }
                val removedGraders = currentGraders - nextGraders
                if (removedGraders.isNotEmpty()) {
                    CourseGradersTable.deleteWhere {
                        (CourseGradersTable.courseId eq courseId) and
                            (CourseGradersTable.userId inList removedGraders)
                    }
                }
                CourseGradersTable.batchInsert(nextGraders - currentGraders) { userId ->
                    this[CourseGradersTable.courseId] = courseId
                    this[CourseGradersTable.userId] = userId
                }
                val currentManualExercises = manualGradingExercises(courseId)
                val nextManualExercises = normalized.manualGradingExercises.toSet()
                val removedManualExercises = currentManualExercises - nextManualExercises
                if (removedManualExercises.isNotEmpty()) {
                    CourseManualGradingExercisesTable.deleteWhere {
                        (CourseManualGradingExercisesTable.courseId eq courseId) and
                            (CourseManualGradingExercisesTable.exerciseId inList removedManualExercises)
                    }
                }
                CourseManualGradingExercisesTable.batchInsert(nextManualExercises - currentManualExercises) { exerciseId ->
                    this[CourseManualGradingExercisesTable.exerciseId] = exerciseId
                    this[CourseManualGradingExercisesTable.courseId] = courseId
                }
                CourseEntry(normalized, nextRevision)
            }
        } catch (error: ExposedSQLException) {
            throw mapConstraintViolation(error, normalized)
        }
    }

    fun delete(
        courseId: Long,
        expectedRevision: Long,
    ): Boolean =
        transaction(db) {
            CourseRevisionInvariant.lock(courseId)
            CourseConfigsTable.deleteWhere {
                (CourseConfigsTable.courseId eq courseId) and
                    (CourseConfigsTable.revision eq expectedRevision)
            } == 1
        }

    private fun requireUnclaimedManualGradingExercises(configuration: CourseConfiguration) {
        val requested = configuration.manualGradingExercises.toSet()
        if (requested.isEmpty()) return
        val claimant =
            CourseManualGradingExercisesTable
                .selectAll()
                .where {
                    (CourseManualGradingExercisesTable.exerciseId inList requested) and
                        (CourseManualGradingExercisesTable.courseId neq configuration.id)
                }.firstOrNull()
                ?.get(CourseManualGradingExercisesTable.courseId)
                ?: return
        throw manualGradingExerciseConflict(claimant)
    }

    private fun requireCourseIdentityAvailable(configuration: CourseConfiguration) {
        val duplicate =
            CourseConfigsTable
                .selectAll()
                .where {
                    (CourseConfigsTable.courseId eq configuration.id) or
                        (CourseConfigsTable.slug eq configuration.slug)
                }.limit(1)
                .any()
        if (duplicate) throw DuplicateCourseException()
    }

    private fun requireSlugAvailable(
        courseId: Long,
        slug: String,
    ) {
        val duplicate =
            CourseConfigsTable
                .selectAll()
                .where { (CourseConfigsTable.courseId neq courseId) and (CourseConfigsTable.slug eq slug) }
                .limit(1)
                .any()
        if (duplicate) throw DuplicateCourseException()
    }

    private fun manualGradingExercises(courseId: Long): Set<Long> =
        CourseManualGradingExercisesTable
            .selectAll()
            .where { CourseManualGradingExercisesTable.courseId eq courseId }
            .mapTo(mutableSetOf()) { it[CourseManualGradingExercisesTable.exerciseId] }

    private fun mapConstraintViolation(
        error: ExposedSQLException,
        configuration: CourseConfiguration,
    ): Exception {
        if (!error.isUniqueViolation()) return error
        val requested = configuration.manualGradingExercises.toSet()
        if (requested.isEmpty()) return DuplicateCourseException()
        val claimant =
            transaction(db) {
                CourseManualGradingExercisesTable
                    .selectAll()
                    .where {
                        (CourseManualGradingExercisesTable.exerciseId inList requested) and
                            (CourseManualGradingExercisesTable.courseId neq configuration.id)
                    }.firstOrNull()
                    ?.get(CourseManualGradingExercisesTable.courseId)
            }
        return claimant?.let(::manualGradingExerciseConflict) ?: DuplicateCourseException()
    }

    private fun manualGradingExerciseConflict(courseId: Long) = ManualGradingExerciseConflictException(courseId)

    private fun load(courseId: Long): CourseEntry? =
        CourseConfigsTable
            .selectAll()
            .where { CourseConfigsTable.courseId eq courseId }
            .firstOrNull()
            ?.let(::decode)

    private fun decode(row: ResultRow): CourseEntry =
        decode(
            row[CourseConfigsTable.configuration],
            row[CourseConfigsTable.schemaVersion],
            row[CourseConfigsTable.revision],
        )

    private fun decode(
        raw: String,
        schemaVersion: Int,
        revision: Long,
    ): CourseEntry {
        val configuration = json.decodeFromString<CourseConfiguration>(raw)
        require(configuration.schemaVersion == schemaVersion) { "stored schemaVersion does not match document" }
        return CourseEntry(validate(configuration), revision)
    }

    private fun decodeSummary(row: ResultRow): CourseSummaryProjection =
        CourseSummaryProjection(
            id = row[CourseConfigsTable.courseId],
            revision = row[CourseConfigsTable.revision],
            slug = row[CourseConfigsTable.slug],
            name = row[CourseConfigsTable.name],
            languages = json.decodeFromString(row[CourseConfigsTable.languages]),
            highlightLanguages = json.decodeFromString(row[CourseConfigsTable.highlightLanguages]),
            ltiLoginUrl = row[CourseConfigsTable.ltiLoginUrl],
            listed = row[CourseConfigsTable.listed],
        )

    private fun summaryPageCondition(
        afterCourseId: Long?,
        search: String?,
        listedOnly: Boolean,
    ): Op<Boolean> {
        var condition: Op<Boolean> =
            if (afterCourseId == null) {
                Op.TRUE
            } else {
                CourseConfigsTable.courseId greater afterCourseId
            }
        if (listedOnly) condition = condition and (CourseConfigsTable.listed eq true)
        search?.takeIf(String::isNotBlank)?.let { query ->
            val pattern =
                LikePattern("%", '\\') +
                    LikePattern.ofLiteral(normalizeCourseSearch(query)) +
                    LikePattern("%", '\\')
            condition = condition and (CourseConfigsTable.searchText like pattern)
        }
        return condition
    }

    internal fun validate(configuration: CourseConfiguration): CourseConfiguration = CourseConfigurationValidator.validate(configuration, outboundPolicy, aplusOrigin)

    companion object {
        private const val EXISTENCE_QUERY_BATCH_SIZE = 500
        private val json = Json { encodeDefaults = true }
        private val summaryColumns =
            listOf(
                CourseConfigsTable.courseId,
                CourseConfigsTable.revision,
                CourseConfigsTable.slug,
                CourseConfigsTable.name,
                CourseConfigsTable.languages,
                CourseConfigsTable.highlightLanguages,
                CourseConfigsTable.ltiLoginUrl,
                CourseConfigsTable.listed,
            )
    }
}

internal data class CourseSummaryProjection(
    val id: Long,
    val revision: Long,
    val slug: String,
    val name: String,
    val languages: List<String>,
    val highlightLanguages: List<String>,
    val ltiLoginUrl: String?,
    val listed: Boolean,
)

internal data class CourseSummaryPage(
    val items: List<CourseSummaryProjection>,
    val nextCursor: Long?,
)

private fun List<CourseSummaryProjection>.toSummaryPage(limit: Int): CourseSummaryPage {
    val page = take(limit)
    return CourseSummaryPage(
        items = page,
        nextCursor = if (size > limit) page.lastOrNull()?.id else null,
    )
}

private fun courseSummarySearchText(configuration: CourseConfiguration): String = normalizeCourseSearch("${configuration.slug} ${configuration.name}")

internal data class ManualGradingCourseReference(
    val courseId: Long,
    val revision: Long,
)

private fun Throwable.isUniqueViolation(): Boolean =
    generateSequence(this) { it.cause }
        .filterIsInstance<SQLException>()
        .any { it.sqlState == "23505" }
