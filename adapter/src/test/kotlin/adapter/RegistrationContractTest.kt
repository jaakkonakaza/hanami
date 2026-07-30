package fi.aalto.cs.hanami.adapter

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RegistrationContractTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun `the registration payload matches the shared contract`() {
        val payload =
            ManualGradingRegistrationPayload(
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
                origin = ManualGradingRegistrationPayload.LIVE_ORIGIN,
                expiresAtMillis = 1_793_001_600_000,
            )

        assertEquals(
            Json.decodeFromString<JsonElement>(contractFixture()),
            Json.decodeFromString<JsonElement>(json.encodeToString(payload)),
        )
    }

    @Test
    fun `the rendered payload hides the capability`() {
        val payload = Json.decodeFromString<ManualGradingRegistrationPayload>(contractFixture())

        assertFalse(payload.toString().contains(payload.capability))
    }

    private fun contractFixture(): String = Path("../test-fixtures/contracts/manual-grading-registration.json").readText()
}
