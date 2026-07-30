package fi.aalto.cs.hanami

import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LtiReplayProtectionRoutesTest {
    @Test
    fun `service client consumes a valid nonce once`() =
        testApplication {
            application { mainModule(testServices()) }
            val timestamp = System.currentTimeMillis() / 1_000

            val accepted = consumeNonce("route-nonce", timestamp)
            val replayed = consumeNonce("route-nonce", timestamp)

            assertEquals(HttpStatusCode.NoContent, accepted.status)
            assertEquals(HttpStatusCode.Conflict, replayed.status)
            assertTrue(replayed.bodyAsText().contains("\"code\":\"lti_nonce_replayed\""))
        }

    @Test
    fun `nonce endpoint requires the frontend service credential`() =
        testApplication {
            application { mainModule(testServices()) }
            val response =
                client.post("/internal/frontend/lti/nonces") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"nonce":"n","timestampSeconds":${System.currentTimeMillis() / 1_000}}""")
                }

            assertEquals(HttpStatusCode.Unauthorized, response.status)
        }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.consumeNonce(
        nonce: String,
        timestampSeconds: Long,
    ) = client.post("/internal/frontend/lti/nonces") {
        header(fi.aalto.cs.hanami.http.FRONTEND_SERVICE_HEADER, TEST_FRONTEND_SERVICE_SECRET)
        contentType(ContentType.Application.Json)
        setBody("""{"consumerKey":"hanami","nonce":"$nonce","timestampSeconds":$timestampSeconds}""")
    }
}
