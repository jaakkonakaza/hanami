package fi.aalto.cs.hanami

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.IdentitySource
import fi.aalto.cs.hanami.auth.UserProfile
import fi.aalto.cs.hanami.courses.CourseConfigurationValidator
import fi.aalto.cs.hanami.courses.CourseGraderSettings
import fi.aalto.cs.hanami.validation.InputValidationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CourseGraderSettingsTest {
    @Test
    fun `profile batch accepts the exact cardinality boundary`() =
        runBlocking {
            val source = CountingProfileSource()
            val ids = (1L..CourseConfigurationValidator.MAX_GRADERS.toLong()).toList()

            val profiles = CourseGraderSettings(source).configuredProfiles(1, ids, "token")

            assertEquals(ids, profiles.map { it.userId })
            assertEquals(ids, source.requestedIds)
        }

    @Test
    fun `profile batch rejects repeated ids before fanout`() =
        runBlocking {
            val source = CountingProfileSource()

            assertFailsWith<InputValidationException> {
                CourseGraderSettings(source).configuredProfiles(1, listOf(1L, 1L, 2L), "token")
            }
            assertEquals(emptyList(), source.requestedIds)
        }

    @Test
    fun `profile batch rejects excessive and unsafe ids before fanout`() =
        runBlocking {
            val invalid =
                listOf(
                    (1L..CourseConfigurationValidator.MAX_GRADERS.toLong() + 1).toList(),
                    listOf(0L),
                    listOf(9_007_199_254_740_992L),
                )
            invalid.forEach { ids ->
                val source = CountingProfileSource()

                assertFailsWith<InputValidationException> {
                    CourseGraderSettings(source).configuredProfiles(1, ids, "token")
                }
                assertEquals(emptyList(), source.requestedIds)
            }
        }

    private class CountingProfileSource : IdentitySource {
        val requestedIds = mutableListOf<Long>()

        override suspend fun currentIdentity(token: String): Identity = error("not used")

        override suspend fun profile(
            userId: Long,
            token: String,
        ): UserProfile {
            requestedIds += userId
            return UserProfile(
                id = userId,
                username = "grader-$userId",
                fullName = null,
                email = null,
                enrolledCourseIds = emptySet(),
                staffCourseIds = setOf(1),
                teacherCourseIds = emptySet(),
                assistantCourseIds = emptySet(),
            )
        }

        override suspend fun profileByExactEmail(
            email: String,
            token: String,
        ): UserProfile = error("not used")
    }
}
