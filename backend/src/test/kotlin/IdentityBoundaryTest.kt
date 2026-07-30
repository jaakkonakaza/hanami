package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.IdentityLimits
import fi.aalto.cs.hanami.auth.IdentitySource
import fi.aalto.cs.hanami.auth.IdentityValidationError
import fi.aalto.cs.hanami.auth.IdentityValidationException
import fi.aalto.cs.hanami.auth.TokenCacheCapacity
import fi.aalto.cs.hanami.auth.TokenService
import fi.aalto.cs.hanami.auth.TokenServiceSettings
import fi.aalto.cs.hanami.auth.UserProfile
import fi.aalto.cs.hanami.auth.retainedWeightBytes
import fi.aalto.cs.hanami.auth.validated
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IdentityBoundaryTest {
    @Test
    fun `identity strings accept exact boundaries and reject one more character`() {
        validIdentity(
            username = "u".repeat(IdentityLimits.MAX_USERNAME_CHARS),
            fullName = "n".repeat(IdentityLimits.MAX_FULL_NAME_CHARS),
            email = "e".repeat(IdentityLimits.MAX_EMAIL_CHARS),
        ).validated()

        listOf(
            validIdentity(username = "u".repeat(IdentityLimits.MAX_USERNAME_CHARS + 1)),
            validIdentity(fullName = "n".repeat(IdentityLimits.MAX_FULL_NAME_CHARS + 1)),
            validIdentity(email = "e".repeat(IdentityLimits.MAX_EMAIL_CHARS + 1)),
            validIdentity(username = "user\u0000"),
        ).forEach { identity ->
            assertIdentityError(IdentityValidationError.INVALID_USER) { identity.validated() }
        }
    }

    @Test
    fun `identity course memberships accept exact boundaries and reject unsafe or excessive ids`() {
        val exact = (1L..IdentityLimits.MAX_COURSES_PER_ROLE.toLong()).toSet()
        validIdentity(assistantCourses = exact).validated()

        assertIdentityError(IdentityValidationError.TOO_MANY_COURSES) {
            validIdentity(assistantCourses = exact + (exact.last() + 1)).validated()
        }
        assertIdentityError(IdentityValidationError.INVALID_COURSE_ID) {
            validIdentity(assistantCourses = setOf(0L)).validated()
        }
        assertIdentityError(IdentityValidationError.INVALID_COURSE_ID) {
            validIdentity(assistantCourses = setOf(9_007_199_254_740_992L)).validated()
        }
    }

    @Test
    fun `identity cache serves but does not retain an overweight projection`() =
        runBlocking {
            val requests = AtomicInteger()
            val source =
                object : IdentitySource {
                    override suspend fun currentIdentity(token: String): Identity {
                        requests.incrementAndGet()
                        return validIdentity()
                    }

                    override suspend fun profile(
                        userId: Long,
                        token: String,
                    ): UserProfile = error("not used")

                    override suspend fun profileByExactEmail(
                        email: String,
                        token: String,
                    ): UserProfile = error("not used")
                }
            val tokens =
                TokenService(
                    source,
                    settings =
                        TokenServiceSettings(
                            capacity = TokenCacheCapacity(maxBytes = 1),
                        ),
                )

            tokens.identify("token")
            tokens.identify("token")

            assertEquals(2, requests.get())
            tokens.close()
        }

    @Test
    fun `identity retained weight counts UTF-8 bytes`() {
        assertTrue(
            validIdentity(username = "ää").retainedWeightBytes() >
                validIdentity(username = "aa").retainedWeightBytes(),
        )
    }

    private fun validIdentity(
        username: String = "user",
        fullName: String? = "User",
        email: String? = "user@example.invalid",
        assistantCourses: Set<Long> = emptySet(),
    ) = Identity(
        userId = 1,
        username = username,
        fullName = fullName,
        email = email,
        teacherCourses = emptySet(),
        assistantCourses = assistantCourses,
        staffCourses = emptySet(),
        enrolledCourses = emptySet(),
    )

    private inline fun assertIdentityError(
        expected: IdentityValidationError,
        block: () -> Unit,
    ) {
        val error = assertFailsWith<IdentityValidationException>(block = block)
        assertEquals(expected, error.validationError)
    }
}
