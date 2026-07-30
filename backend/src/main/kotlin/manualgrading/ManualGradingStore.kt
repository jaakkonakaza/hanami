package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import fi.aalto.cs.hanami.courses.persistence.CourseManualGradingExercisesTable
import fi.aalto.cs.hanami.ids.isUniqueViolation
import fi.aalto.cs.hanami.validation.InputValidationException
import fi.aalto.cs.hanami.validation.isJavaScriptSafePositiveInteger
import fi.aalto.cs.hanami.validation.validateInput
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.util.Base64

internal class ManualGradingCapabilityStore(
    private val db: Database,
    private val cipher: CapabilityCipher,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val completedRetentionMillis: Long = 90L * 86_400_000,
    private val capabilityLifetimeMillis: Long = 180L * 86_400_000,
) {
    private val records = ManualGradingCapabilityRecordCodec(cipher)
    private val delivery = ManualGradingDeliveryStore(db, records, nowMillis)

    init {
        require(completedRetentionMillis > 0) { "manual grading completed retention must be positive" }
        require(capabilityLifetimeMillis > 0) { "manual grading capability lifetime must be positive" }
    }

    /**
     * Registers a capability, replacing an ACTIVE one for the same submission.
     *
     * A+ re-submits a submission to the exercise service with a freshly minted capability, so a
     * repeated registration replaces the stored row in full. Once a delivery has started, the
     * pinned capability must survive: SENDING, CONFIRMING, and COMPLETED rows conflict, and
     * deletion remains the explicit way to re-open them.
     */
    fun register(registration: ManualGradingCapabilityRegistration): ManualGradingCapabilityView =
        try {
            registerOnce(registration)
        } catch (error: ExposedSQLException) {
            if (!error.isUniqueViolation()) throw error
            registerOnce(registration)
        }

    private fun registerOnce(registration: ManualGradingCapabilityRegistration): ManualGradingCapabilityView =
        transaction(db) {
            val registeredAtMillis = nowMillis()
            purgeExpiredRows(registeredAtMillis)
            ManualGradingRegistrationPolicy.validate(registration, registeredAtMillis)
            CourseRevisionInvariant.requireCurrent(registration.courseId, registration.courseRevision)
            val exerciseConfigured =
                CourseManualGradingExercisesTable
                    .select(CourseManualGradingExercisesTable.exerciseId)
                    .where {
                        (CourseManualGradingExercisesTable.courseId eq registration.courseId) and
                            (CourseManualGradingExercisesTable.exerciseId eq registration.exerciseId)
                    }.limit(1)
                    .any()
            if (!exerciseConfigured) throw ManualGradingExerciseNotFoundException(registration.exerciseId)
            val keyHolder = rowForKey(registration.registrationKey)?.registration
            if (keyHolder != null && keyHolder.submissionIdentity() != registration.submissionIdentity()) {
                throw ManualGradingCapabilityConflictException(
                    "registration key is already used by another manual grading capability",
                )
            }
            val existing = findRow(registration.courseId, registration.exerciseId, registration.submissionId)
            if (existing != null) {
                requireReplaceable(existing.state)
                if (existing.registration == registration) return@transaction existing.asView()
                val replacedKey = existing.registration.registrationKey
                ManualGradingCapabilitiesTable.deleteWhere { registrationKey eq replacedKey }
            }
            validateInput(registration.expiresAtMillis <= latestAcceptedExpiry(registeredAtMillis)) {
                "manual grading capability expiry exceeds the configured maximum lifetime"
            }
            insertRow(registration)
            checkNotNull(findRow(registration.courseId, registration.exerciseId, registration.submissionId)) {
                "inserted manual-grading capability is missing"
            }.asView()
        }

    private fun requireReplaceable(state: ManualGradingState) {
        val conflict =
            when (state) {
                ManualGradingState.ACTIVE -> null
                ManualGradingState.SENDING, ManualGradingState.CONFIRMING -> "manual grading capability for the submission is being delivered"
                ManualGradingState.COMPLETED -> "manual grading capability was already consumed"
            }
        if (conflict != null) throw ManualGradingCapabilityConflictException(conflict)
    }

    private fun insertRow(registration: ManualGradingCapabilityRegistration) {
        ManualGradingCapabilitiesTable.insert {
            it[registrationKey] = registration.registrationKey
            it[courseId] = registration.courseId
            it[courseRevision] = registration.courseRevision
            it[exerciseId] = registration.exerciseId
            it[submissionId] = registration.submissionId
            it[callbackUrl] = registration.callbackUrl
            it[encryptedCapability] = cipher.encrypt(registration.capability, ManualGradingRegistrationPolicy.aad(registration))
            it[archiveSha256] = registration.archiveSha256
            it[filename] = registration.filename
            it[submitterIds] = Json.encodeToString(ListSerializer(Long.serializer()), registration.submitterIds)
            it[origin] = registration.origin
            it[state] = ManualGradingState.ACTIVE
            it[points] = null
            it[maxPoints] = null
            it[payloadDigest] = null
            it[deliveryLeaseOwner] = null
            it[deliveryLeaseExpiresAtMillis] = null
            it[expiresAtMillis] = registration.expiresAtMillis
            it[completedAtMillis] = null
        }
    }

    fun find(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): ManualGradingCapability? =
        transaction(db) {
            findRow(courseId, exerciseId, submissionId)
        }

    fun findForDelivery(
        courseId: Long,
        expectedCourseRevision: Long,
        exerciseId: Long,
        submissionId: Long,
    ): ManualGradingCapability? =
        transaction(db) {
            CourseRevisionInvariant.requireCurrent(courseId, expectedCourseRevision)
            findRow(courseId, exerciseId, submissionId)?.also {
                it.requireGeneration(courseId, expectedCourseRevision)
            }
        }

    private fun findRow(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): ManualGradingCapability? =
        ManualGradingCapabilitiesTable
            .selectAll()
            .where {
                (ManualGradingCapabilitiesTable.courseId eq courseId) and
                    (ManualGradingCapabilitiesTable.exerciseId eq exerciseId) and
                    (ManualGradingCapabilitiesTable.submissionId eq submissionId)
            }.singleOrNull()
            ?.let(records::decode)

    private fun rowForKey(registrationKey: String): ManualGradingCapability? =
        ManualGradingCapabilitiesTable
            .selectAll()
            .where { ManualGradingCapabilitiesTable.registrationKey eq registrationKey }
            .singleOrNull()
            ?.let(records::decode)

    /**
     * Lists capabilities without mutating them.
     *
     * Rows that a purge would delete are filtered out but retained in the database until the next
     * registration runs the purge.
     */
    fun listPage(
        courseId: Long,
        exerciseId: Long? = null,
        cursor: ManualGradingCursor? = null,
        limit: Int = MAX_MANUAL_GRADING_PAGE_SIZE,
    ): ManualGradingCapabilityPage =
        transaction(db) {
            var condition: Op<Boolean> =
                if (exerciseId == null) {
                    ManualGradingCapabilitiesTable.courseId eq courseId
                } else {
                    (ManualGradingCapabilitiesTable.courseId eq courseId) and
                        (ManualGradingCapabilitiesTable.exerciseId eq exerciseId)
                }
            condition = condition and not(purgeableRows(nowMillis()))
            cursor?.let {
                condition =
                    condition and
                    (
                        (ManualGradingCapabilitiesTable.submissionId greater it.submissionId) or
                            (
                                (ManualGradingCapabilitiesTable.submissionId eq it.submissionId) and
                                    (ManualGradingCapabilitiesTable.registrationKey greater it.registrationKey)
                            )
                    )
            }
            val rows =
                ManualGradingCapabilitiesTable
                    .select(
                        ManualGradingCapabilitiesTable.registrationKey,
                        ManualGradingCapabilitiesTable.courseId,
                        ManualGradingCapabilitiesTable.courseRevision,
                        ManualGradingCapabilitiesTable.exerciseId,
                        ManualGradingCapabilitiesTable.submissionId,
                        ManualGradingCapabilitiesTable.archiveSha256,
                        ManualGradingCapabilitiesTable.filename,
                        ManualGradingCapabilitiesTable.submitterIds,
                        ManualGradingCapabilitiesTable.origin,
                        ManualGradingCapabilitiesTable.state,
                        ManualGradingCapabilitiesTable.expiresAtMillis,
                    ).where { condition }
                    .orderBy(
                        ManualGradingCapabilitiesTable.submissionId to SortOrder.ASC,
                        ManualGradingCapabilitiesTable.registrationKey to SortOrder.ASC,
                    ).limit(limit + 1)
                    .map(records::decodeView)
            val page = rows.take(limit)
            ManualGradingCapabilityPage(
                items = page,
                nextCursor =
                    if (rows.size > limit) {
                        page.lastOrNull()?.let { ManualGradingCursor(it.submissionId, it.registrationKey).encode() }
                    } else {
                        null
                    },
            )
        }

    fun delete(
        courseId: Long,
        exerciseId: Long,
    ): ManualGradingDeletionOutcome =
        deleteMatching(
            courseId,
            (ManualGradingCapabilitiesTable.courseId eq courseId) and
                (ManualGradingCapabilitiesTable.exerciseId eq exerciseId),
        )

    fun delete(
        courseId: Long,
        exerciseId: Long,
        submissionId: Long,
    ): ManualGradingDeletionOutcome =
        deleteMatching(
            courseId,
            (ManualGradingCapabilitiesTable.courseId eq courseId) and
                (ManualGradingCapabilitiesTable.exerciseId eq exerciseId) and
                (ManualGradingCapabilitiesTable.submissionId eq submissionId),
        )

    /**
     * Deletes the target set atomically.
     *
     * The course-generation lock is also taken by delivery claims, so the publication-state check
     * and direct bulk delete cannot race an ACTIVE capability into SENDING. A callback that may
     * already have received a grade makes the whole operation conflict.
     */
    private fun deleteMatching(
        courseId: Long,
        target: Op<Boolean>,
    ): ManualGradingDeletionOutcome =
        transaction(db) {
            CourseRevisionInvariant.lock(courseId)
            val publicationInProgress =
                ManualGradingCapabilitiesTable
                    .select(
                        ManualGradingCapabilitiesTable.state,
                    ).where {
                        target and
                            (
                                ManualGradingCapabilitiesTable.state inList
                                    listOf(ManualGradingState.SENDING, ManualGradingState.CONFIRMING)
                            )
                    }.limit(1)
                    .any()
            if (publicationInProgress) {
                return@transaction ManualGradingDeletionOutcome.PublicationInProgress
            }
            val deleted = ManualGradingCapabilitiesTable.deleteWhere { target }
            ManualGradingDeletionOutcome.Deleted(deleted)
        }

    fun purgeExpired(nowMillis: Long = this.nowMillis()): Int =
        transaction(db) {
            purgeExpiredRows(nowMillis)
        }

    private fun purgeExpiredRows(nowMillis: Long): Int = ManualGradingCapabilitiesTable.deleteWhere { purgeableRows(nowMillis) }

    private fun purgeableRows(nowMillis: Long): Op<Boolean> {
        val retentionCutoffMillis = nowMillis - completedRetentionMillis
        val expiredWhileActive =
            (ManualGradingCapabilitiesTable.state eq ManualGradingState.ACTIVE) and
                (ManualGradingCapabilitiesTable.expiresAtMillis lessEq nowMillis)
        val retainedLongEnough =
            (ManualGradingCapabilitiesTable.state eq ManualGradingState.COMPLETED) and
                (ManualGradingCapabilitiesTable.completedAtMillis lessEq retentionCutoffMillis)
        return expiredWhileActive or retainedLongEnough
    }

    internal fun claimDelivery(request: ManualGradingDeliveryRequest): ManualGradingDeliveryClaim? = delivery.claim(request)

    internal fun renewDeliveryLease(
        registrationKey: String,
        owner: String,
        leaseMillis: Long,
    ): Boolean = delivery.renewLease(registrationKey, owner, leaseMillis)

    internal fun release(
        registrationKey: String,
        owner: String,
    ): Boolean = delivery.resetAttempt(registrationKey, owner)

    internal fun releaseDeliveryLease(
        registrationKey: String,
        owner: String,
    ): Boolean = delivery.releaseLease(registrationKey, owner)

    internal fun startConfirming(
        registrationKey: String,
        owner: String,
    ): Boolean = delivery.startConfirming(registrationKey, owner)

    internal fun currentTimeMillis(): Long = nowMillis()

    private fun latestAcceptedExpiry(registeredAtMillis: Long): Long =
        if (registeredAtMillis > Long.MAX_VALUE - capabilityLifetimeMillis) {
            Long.MAX_VALUE
        } else {
            registeredAtMillis + capabilityLifetimeMillis
        }
}

private fun ManualGradingCapabilityRegistration.submissionIdentity() = Triple(courseId, exerciseId, submissionId)

internal data class ManualGradingCursor(
    val submissionId: Long,
    val registrationKey: String,
) {
    fun encode(): String =
        Base64
            .getUrlEncoder()
            .withoutPadding()
            .encodeToString("$submissionId\u0000$registrationKey".toByteArray(Charsets.UTF_8))

    companion object {
        fun parse(raw: String): ManualGradingCursor {
            if (raw.length > MAX_MANUAL_GRADING_CURSOR_CHARS) {
                throw InputValidationException("cursor is invalid")
            }
            val decoded =
                runCatching {
                    Base64.getUrlDecoder().decode(raw).toString(Charsets.UTF_8)
                }.getOrElse { throw InputValidationException("cursor is invalid", it) }
            val separator = decoded.indexOf('\u0000')
            if (separator <= 0) throw InputValidationException("cursor is invalid")
            val submissionId = decoded.take(separator).toLongOrNull()
            val registrationKey = decoded.substring(separator + 1)
            if (
                submissionId == null ||
                !submissionId.isJavaScriptSafePositiveInteger() ||
                !registrationKey.matches(Regex("^[A-Za-z0-9._:-]{8,128}$"))
            ) {
                throw InputValidationException("cursor is invalid")
            }
            return ManualGradingCursor(submissionId, registrationKey)
        }
    }
}

internal const val DEFAULT_MANUAL_GRADING_PAGE_SIZE = 100
internal const val MAX_MANUAL_GRADING_PAGE_SIZE = 200
internal const val MAX_MANUAL_GRADING_CURSOR_CHARS = 256
