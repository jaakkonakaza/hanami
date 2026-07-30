package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.http.configureErrorHandling
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityConflictException
import fi.aalto.cs.hanami.manualgrading.ManualGradingCapabilityExpiredException
import fi.aalto.cs.hanami.manualgrading.ManualGradingDeliveryException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ManualGradingErrorHandlingTest {
    @Test
    fun `manual grading failures have distinct HTTP responses`() =
        testApplication {
            application {
                install(ContentNegotiation) { json() }
                configureRequestIds()
                configureErrorHandling()
                routing {
                    get("/conflict") { throw ManualGradingCapabilityConflictException("already consumed") }
                    get("/expired") { throw ManualGradingCapabilityExpiredException("expired") }
                    get("/delivery") { throw ManualGradingDeliveryException("A+ unavailable") }
                }
            }

            val conflict = client.get("/conflict")
            assertEquals(HttpStatusCode.Conflict, conflict.status)
            assertTrue("manual_grading_conflict" in conflict.bodyAsText())

            val expired = client.get("/expired")
            assertEquals(HttpStatusCode.Gone, expired.status)
            assertTrue("manual_grading_expired" in expired.bodyAsText())

            val delivery = client.get("/delivery")
            assertEquals(HttpStatusCode.BadGateway, delivery.status)
            assertTrue("manual_grading_failed" in delivery.bodyAsText())
        }
}
