package fi.aalto.cs.hanami.aplus
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AplusLtiDiscoveryTest {
    @Test
    fun `discovers matching same-origin course menu item`() =
        runBlocking {
            val aplus =
                client(
                    """
                    <nav>
                      <a href="/def/current/lti-login/4/">Another tool</a>
                      <a href="/def/current/lti-login/7/"><span>Hanami</span></a>
                    </nav>
                    """.trimIndent(),
                )

            assertEquals(
                "https://aplus.test/def/current/lti-login/7/",
                discoverLtiLoginUrl(aplus, "https://aplus.test/def/current/"),
            )
        }

    @Test
    fun `missing menu item is a configured absence`() =
        runBlocking {
            assertNull(
                discoverLtiLoginUrl(
                    client("<nav><a href=\"/help/\">Help</a></nav>"),
                    "https://aplus.test/def/current/",
                ),
            )
        }

    @Test
    fun `fetches through internal A plus origin and keeps public launch origin`() =
        runBlocking {
            val aplus =
                AplusClient(
                    "http://plus:8000/api/v2/",
                    MockEngine { request ->
                        assertEquals("plus", request.url.host)
                        respond(
                            content = "<a href=\"/def/current/lti-login/9/\">Hanami</a>",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
                        )
                    },
                    webUrl = "http://localhost:8000",
                )

            assertEquals(
                "http://localhost:8000/def/current/lti-login/9/",
                discoverLtiLoginUrl(aplus, "http://localhost:8000/def/current/"),
            )
        }

    @Test
    fun `course page must use an http origin`() {
        assertFailsWith<AplusException> {
            runBlocking {
                discoverLtiLoginUrl(client(""), "file:///tmp/course.html")
            }
        }
    }

    @Test
    fun `course page must use the configured A plus origin`() {
        assertFailsWith<AplusException> {
            runBlocking {
                discoverLtiLoginUrl(
                    client("<a href=\"/def/current/lti-login/7/\">Hanami</a>"),
                    "https://attacker.test/def/current/",
                )
            }
        }
    }

    @Test
    fun `course and launch URLs reject embedded credentials`() {
        runBlocking {
            assertFailsWith<AplusException> {
                discoverLtiLoginUrl(client(""), "https://user:secret@aplus.test/def/current/")
            }
            assertFailsWith<AplusException> {
                discoverLtiLoginUrl(
                    client("<a href=\"https://user:secret@aplus.test/def/current/lti-login/7/\">Hanami</a>"),
                    "https://aplus.test/def/current/",
                )
            }
        }
    }

    @Test
    fun `course menu response is bounded`() {
        assertFailsWith<AplusException> {
            runBlocking {
                discoverLtiLoginUrl(client("x".repeat(1_048_577)), "https://aplus.test/def/current/")
            }
        }
    }

    private fun client(html: String): AplusClient =
        AplusClient(
            "https://aplus.test/api/v2/",
            MockEngine {
                respond(
                    content = html,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
                )
            },
        )
}
