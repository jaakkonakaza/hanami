package fi.aalto.cs.hanami.manualgrading

import fi.aalto.cs.hanami.encoding.internalJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the wire shape the A+ assess adapter posts to the internal registration endpoint.
 *
 * The adapter is a separate build with its own DTO, so the shared fixture is the only contract
 * between the two sides.
 */
class ManualGradingRegistrationContractTest {
    @Test
    fun `capability registration matches the shared adapter contract`() {
        val registration =
            ManualGradingCapabilityRegistration(
                registrationKey = "live:1:100:501",
                courseId = 1,
                courseRevision = 7,
                exerciseId = 100,
                submissionId = 501,
                callbackUrl = "https://plus.example/api/v2/submissions/501/grader",
                capability = "capability-token",
                archiveSha256 = "622839f3658b88db3414954dc2c994ea34299f54cd05b7521c493b468e8cd32b",
                filename = "signal-lost.zip",
                submitterIds = listOf(12, 13),
                origin = ManualGradingOrigin.LIVE,
                expiresAtMillis = 1_793_001_600_000,
            )

        assertEquals(
            Json.decodeFromString<JsonElement>(contractFixture),
            Json.decodeFromString<JsonElement>(internalJson.encodeToString(registration)),
        )
    }

    @Test
    fun `the contract fixture decodes into a registration the policy accepts`() {
        val registration = internalJson.decodeFromString<ManualGradingCapabilityRegistration>(contractFixture)

        ManualGradingRegistrationPolicy.validate(registration, registration.expiresAtMillis - 1)
    }

    private val contractFixture: String
        get() = Path("../test-fixtures/contracts/manual-grading-registration.json").readText()
}
