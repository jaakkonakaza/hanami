package fi.aalto.cs.hanami

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class HealthRoutesTest {
    @Test
    fun `liveness does not depend on database readiness`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(databaseReadiness = { false }))) }

            val response = client.get("/health/live")

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("ok\n", response.bodyAsText())
            assertNotNull(response.headers[HttpHeaders.XRequestId])
        }

    @Test
    fun `readiness reflects the database probe`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(databaseReadiness = { false }))) }

            val response = client.get("/health/ready")

            assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
            assertEquals("not ready\n", response.bodyAsText())
        }

    @Test
    fun `readiness succeeds when the database probe succeeds`() =
        testApplication {
            application { mainModule(testServices(options = TestServiceOptions(databaseReadiness = { true }))) }

            assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)
        }

    @Test
    fun `readiness failures are reported as unavailable`() =
        testApplication {
            application {
                mainModule(testServices(options = TestServiceOptions(databaseReadiness = { error("database unavailable") })))
            }

            assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/health/ready").status)
        }

    @Test
    fun `readiness does not swallow coroutine cancellation`() {
        runBlocking {
            testServices(
                options = TestServiceOptions(databaseReadiness = { throw CancellationException("cancelled") }),
            ).use { services ->
                assertFailsWith<CancellationException> { services.isReady() }
            }
        }
    }

    @Test
    fun `metrics expose HTTP and JVM measurements`() =
        testApplication {
            application { mainModule(testServices()) }
            client.get("/health/live")

            val response = client.get("/metrics")
            val metrics = response.bodyAsText()

            assertEquals(HttpStatusCode.OK, response.status)
            assertContains(metrics, "ktor_http_server_requests")
            assertContains(metrics, "jvm_memory_used_bytes")
        }
}
