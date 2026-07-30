package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.courses.CourseRevisionInvariant
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update

internal data class ManualGradingDeliveryClaim(
    val capability: ManualGradingCapability,
    val initializedAttempt: Boolean,
    val owner: String,
)

internal data class ManualGradingDeliveryRequest(
    val registrationKey: String,
    val courseId: Long,
    val expectedCourseRevision: Long,
    val points: Int,
    val maxPoints: Int,
    val payloadDigest: String,
    val owner: String,
    val leaseMillis: Long,
)

internal class ManualGradingDeliveryStore(
    private val db: Database,
    private val records: ManualGradingCapabilityRecordCodec,
    private val nowMillis: () -> Long,
) {
    fun claim(request: ManualGradingDeliveryRequest): ManualGradingDeliveryClaim? {
        require(request.owner.length <= 36) { "manual grade delivery lease owner is too long" }
        require(request.leaseMillis > 0) { "manual grade delivery lease must be positive" }
        val now = nowMillis()
        val leaseExpiresAtMillis = Math.addExact(now, request.leaseMillis)
        return transaction(db) {
            CourseRevisionInvariant.requireCurrent(request.courseId, request.expectedCourseRevision)
            val current = rowForKey(request.registrationKey) ?: return@transaction null
            current.requireGeneration(request.courseId, request.expectedCourseRevision)
            val initializedAttempt =
                current.state == ManualGradingState.ACTIVE &&
                    current.registration.expiresAtMillis > now
            val resumableAttempt =
                current.state == ManualGradingState.SENDING &&
                    current.points == request.points &&
                    current.maxPoints == request.maxPoints &&
                    current.payloadDigest == request.payloadDigest
            if (!initializedAttempt && !resumableAttempt) return@transaction null

            val leaseAvailable =
                ManualGradingCapabilitiesTable.deliveryLeaseOwner.isNull() or
                    ManualGradingCapabilitiesTable.deliveryLeaseExpiresAtMillis.isNull() or
                    (ManualGradingCapabilitiesTable.deliveryLeaseExpiresAtMillis lessEq now)
            val expectedState =
                if (initializedAttempt) {
                    (ManualGradingCapabilitiesTable.state eq ManualGradingState.ACTIVE) and
                        (ManualGradingCapabilitiesTable.expiresAtMillis greater now)
                } else {
                    (ManualGradingCapabilitiesTable.state eq ManualGradingState.SENDING) and
                        (ManualGradingCapabilitiesTable.points eq request.points) and
                        (ManualGradingCapabilitiesTable.maxPoints eq request.maxPoints) and
                        (ManualGradingCapabilitiesTable.payloadDigest eq request.payloadDigest) and
                        leaseAvailable
                }
            val claimed =
                ManualGradingCapabilitiesTable.update({
                    (ManualGradingCapabilitiesTable.registrationKey eq request.registrationKey) and expectedState
                }) {
                    it[state] = ManualGradingState.SENDING
                    it[ManualGradingCapabilitiesTable.points] = request.points
                    it[ManualGradingCapabilitiesTable.maxPoints] = request.maxPoints
                    it[ManualGradingCapabilitiesTable.payloadDigest] = request.payloadDigest
                    it[deliveryLeaseOwner] = request.owner
                    it[deliveryLeaseExpiresAtMillis] = leaseExpiresAtMillis
                } == 1
            if (!claimed) return@transaction null
            ManualGradingDeliveryClaim(
                capability = requireNotNull(rowForKey(request.registrationKey)),
                initializedAttempt = initializedAttempt,
                owner = request.owner,
            )
        }
    }

    fun renewLease(
        registrationKey: String,
        owner: String,
        leaseMillis: Long,
    ): Boolean {
        require(leaseMillis > 0) { "manual grade delivery lease must be positive" }
        val leaseExpiresAtMillis = Math.addExact(nowMillis(), leaseMillis)
        return transaction(db) {
            ManualGradingCapabilitiesTable.update({
                (ManualGradingCapabilitiesTable.registrationKey eq registrationKey) and
                    (ManualGradingCapabilitiesTable.state eq ManualGradingState.SENDING) and
                    (ManualGradingCapabilitiesTable.deliveryLeaseOwner eq owner)
            }) {
                it[deliveryLeaseExpiresAtMillis] = leaseExpiresAtMillis
            } == 1
        }
    }

    fun resetAttempt(
        registrationKey: String,
        owner: String,
    ): Boolean =
        transaction(db) {
            ManualGradingCapabilitiesTable.update({
                (ManualGradingCapabilitiesTable.registrationKey eq registrationKey) and
                    (ManualGradingCapabilitiesTable.state eq ManualGradingState.SENDING) and
                    (ManualGradingCapabilitiesTable.deliveryLeaseOwner eq owner)
            }) {
                it[state] = ManualGradingState.ACTIVE
                it[points] = null
                it[maxPoints] = null
                it[payloadDigest] = null
                it[deliveryLeaseOwner] = null
                it[deliveryLeaseExpiresAtMillis] = null
            } == 1
        }

    fun releaseLease(
        registrationKey: String,
        owner: String,
    ): Boolean =
        transaction(db) {
            ManualGradingCapabilitiesTable.update({
                (ManualGradingCapabilitiesTable.registrationKey eq registrationKey) and
                    (ManualGradingCapabilitiesTable.state eq ManualGradingState.SENDING) and
                    (ManualGradingCapabilitiesTable.deliveryLeaseOwner eq owner)
            }) {
                it[deliveryLeaseOwner] = null
                it[deliveryLeaseExpiresAtMillis] = null
            } == 1
        }

    fun startConfirming(
        registrationKey: String,
        owner: String,
    ): Boolean =
        transaction(db) {
            ManualGradingCapabilitiesTable.update({
                (ManualGradingCapabilitiesTable.registrationKey eq registrationKey) and
                    (ManualGradingCapabilitiesTable.state eq ManualGradingState.SENDING) and
                    (ManualGradingCapabilitiesTable.deliveryLeaseOwner eq owner)
            }) {
                it[state] = ManualGradingState.CONFIRMING
                it[deliveryLeaseOwner] = null
                it[deliveryLeaseExpiresAtMillis] = null
            } == 1
        }

    private fun rowForKey(registrationKey: String): ManualGradingCapability? =
        ManualGradingCapabilitiesTable
            .selectAll()
            .where { ManualGradingCapabilitiesTable.registrationKey eq registrationKey }
            .singleOrNull()
            ?.let(records::decode)
}
