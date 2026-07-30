package fi.aalto.cs.hanami.aplus

import fi.aalto.cs.hanami.aplus.internal.AplusCoursesApi
import fi.aalto.cs.hanami.aplus.internal.AplusUsersApi
import fi.aalto.cs.hanami.auth.IdentityLimits
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AplusIdentityMetadataBoundaryTest {
    @Test
    fun `identity projection accepts exact role and string boundaries`() {
        client().use { client ->
            val body =
                identityBody(
                    username = "u".repeat(IdentityLimits.MAX_USERNAME_CHARS),
                    assistantCourses =
                        List(IdentityLimits.MAX_COURSES_PER_ROLE) {
                            AplusUsersApi.Users.CourseIdRef(it + 1L)
                        },
                )

            val identity = projectIdentity(body, client)

            assertEquals(IdentityLimits.MAX_COURSES_PER_ROLE, identity.assistantCourses.size)
            assertEquals(IdentityLimits.MAX_USERNAME_CHARS, identity.username.length)
        }
    }

    @Test
    fun `identity projection rejects oversized fields duplicate roles and excessive courses`() {
        client().use { client ->
            val invalid =
                listOf(
                    identityBody(username = "u".repeat(IdentityLimits.MAX_USERNAME_CHARS + 1)),
                    identityBody(
                        assistantCourses =
                            listOf(
                                AplusUsersApi.Users.CourseIdRef(1),
                                AplusUsersApi.Users.CourseIdRef(1),
                            ),
                    ),
                    identityBody(
                        assistantCourses =
                            List(IdentityLimits.MAX_COURSES_PER_ROLE + 1) {
                                AplusUsersApi.Users.CourseIdRef(it + 1L)
                            },
                    ),
                )
            invalid.forEach { body ->
                assertFailsWith<AplusProjectionException> { projectIdentity(body, client) }
            }
        }
    }

    @Test
    fun `course metadata accepts exact string boundaries and rejects overflow or mismatched ids`() {
        client().use { client ->
            val exact =
                courseBody(
                    name = "n".repeat(IdentityLimits.MAX_COURSE_NAME_CHARS),
                    code = "c".repeat(IdentityLimits.MAX_COURSE_CODE_CHARS),
                    instanceName = "i".repeat(IdentityLimits.MAX_COURSE_INSTANCE_NAME_CHARS),
                    htmlUrl = boundedUrl(IdentityLimits.MAX_URL_CHARS),
                    endingTime = "t".repeat(64),
                )

            assertEquals(exact.htmlUrl, projectExternalCourse(1, exact, client).htmlUrl)
            listOf(
                courseBody(name = "n".repeat(IdentityLimits.MAX_COURSE_NAME_CHARS + 1)),
                courseBody(id = 2),
                courseBody(htmlUrl = boundedUrl(IdentityLimits.MAX_URL_CHARS + 1)),
            ).forEach { body ->
                assertFailsWith<AplusProjectionException> {
                    projectExternalCourse(1, body, client)
                }
            }
        }
    }

    @Test
    fun `course tags accept exact aggregate and field boundaries then reject overflow and duplicates`() {
        val exact =
            List(CourseConfigurationValidator.MAX_TAGS) { index ->
                AplusCoursesApi.Course.UserTags.UserTag(
                    slug = "tag-$index",
                    name = "n".repeat(CourseConfigurationValidator.MAX_TAG_NAME_CHARS),
                    description = "d".repeat(CourseConfigurationValidator.MAX_TAG_DESCRIPTION_CHARS),
                    color = "c".repeat(CourseConfigurationValidator.MAX_TAG_COLOR_CHARS),
                    fontWhite = false,
                )
            }

        assertEquals(exact.size, projectExternalCourseTags(exact).size)
        assertFailsWith<AplusProjectionException> {
            projectExternalCourseTags(
                exact +
                    AplusCoursesApi.Course.UserTags.UserTag(
                        "overflow",
                        "Overflow",
                        "",
                        "",
                        false,
                    ),
            )
        }
        assertFailsWith<AplusProjectionException> {
            projectExternalCourseTags(listOf(exact.first(), exact.first()))
        }
    }

    @Test
    fun `metadata values larger than their cache budget are served but not retained`() =
        runBlocking {
            val requests = ConcurrentHashMap<String, Int>()
            val client =
                AplusClient(
                    "https://aplus.test/api/v2/",
                    MockEngine { request ->
                        val path = request.url.encodedPath
                        requests.merge(path, 1, Int::plus)
                        when (path) {
                            "/api/v2/courses/1" -> {
                                respondJson(courseBodyJson())
                            }

                            "/api/v2/courses/1/usertags" -> {
                                respondJson(
                                    """{"count":1,"next":null,"previous":null,"results":[{"slug":"en","name":"English","description":"","color":"","font_white":false}]}""",
                                )
                            }

                            "/def/current/" -> {
                                respond(
                                    content = """<a href="/def/current/lti-login/1/">Hanami</a>""",
                                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
                                )
                            }

                            else -> {
                                error("Unexpected request: ${request.url}")
                            }
                        }
                    },
                )
            val gateway =
                AplusGateway(
                    client,
                    settings = AplusGatewaySettings(metadataMaxBytesPerKind = 1),
                )

            repeat(2) {
                gateway.course(1, "token")
                gateway.tags(1, "token")
                gateway.discoverLtiLoginUrl("https://aplus.test/def/current/")
            }

            assertEquals(2, requests["/api/v2/courses/1"])
            assertEquals(2, requests["/api/v2/courses/1/usertags"])
            assertEquals(2, requests["/def/current/"])
            gateway.close()
            client.close()
        }

    private fun identityBody(
        username: String = "teacher",
        assistantCourses: List<AplusUsersApi.Users.CourseIdRef> = emptyList(),
    ) = AplusUsersApi.Users.Me.UserBody(
        id = 1,
        username = username,
        fullName = "Teacher",
        email = "teacher@example.invalid",
        assistantCourses = assistantCourses,
    )

    private fun courseBody(
        id: Long? = 1,
        name: String? = "Course",
        code: String? = "CS",
        instanceName: String? = "2026",
        htmlUrl: String = "https://aplus.test/def/current/",
        endingTime: String = "2027-01-01T00:00:00Z",
    ) = AplusCoursesApi.Course.CourseBody(
        id = id,
        name = name,
        code = code,
        instanceName = instanceName,
        htmlUrl = htmlUrl,
        endingTime = endingTime,
        image = null,
    )

    private fun boundedUrl(length: Int): String {
        val prefix = "https://aplus.test/"
        return prefix + "x".repeat(length - prefix.length)
    }

    private fun client(): AplusClient =
        AplusClient(
            "https://aplus.test/api/v2/",
            MockEngine { error("network is not used") },
        )

    private fun courseBodyJson() =
        """
        {
          "id": 1,
          "name": "Course",
          "code": "CS",
          "instance_name": "2026",
          "html_url": "https://aplus.test/def/current/",
          "ending_time": "2027-01-01T00:00:00Z",
          "image": null
        }
        """.trimIndent()

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(body: String) =
        respond(
            content = body,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
}
