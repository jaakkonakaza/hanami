package fi.aalto.cs.hanami.aplus.internal

import fi.aalto.cs.hanami.aplus.AplusClient
import io.ktor.resources.Resource
import kotlinx.serialization.Serializable

internal object AplusUsersApi {
    @Resource("/users")
    class Users(
        @Suppress("unused")
        val search: String? = null,
        val page: Long = 1,
    ) {
        suspend fun get(
            aplus: AplusClient,
            token: String,
            maxResults: Int,
        ): List<SearchResult> = aplus.getPagedResults(this, token, maxResults)

        @Serializable
        data class SearchResult(
            val id: Long,
            val email: String? = null,
        )

        @Serializable
        data class UserProfile(
            val id: Long,
            val username: String,
            val fullName: String? = null,
            val email: String? = null,
            val enrolledCourses: List<CourseIdRef> = emptyList(),
            val staffCourses: List<CourseIdRef> = emptyList(),
            val teacherCourses: List<CourseIdRef> = emptyList(),
            val assistantCourses: List<CourseIdRef> = emptyList(),
        )

        @Serializable
        data class CourseIdRef(
            val id: Long,
        )

        @Resource("{id}")
        class ById(
            @Suppress("unused")
            val parent: Users = Users(),
            val id: Long,
        ) {
            suspend fun get(
                aplus: AplusClient,
                token: String,
            ): UserProfile = aplus.getBody(this, token)
        }

        @Resource("me")
        class Me(
            @Suppress("unused")
            val parent: Users = Users(),
        ) {
            suspend fun get(
                aplus: AplusClient,
                token: String,
            ): UserBody = aplus.getBody(this, token, notifyUnauthorizedListeners = false)

            @Serializable
            data class UserBody(
                val id: Long,
                val username: String,
                val fullName: String?,
                val email: String? = null,
                val enrolledCourses: List<CourseIdRef> = emptyList(),
                val staffCourses: List<CourseIdRef> = emptyList(),
                val teacherCourses: List<CourseRef> = emptyList(),
                val assistantCourses: List<CourseIdRef> = emptyList(),
            )

            @Serializable
            data class CourseRef(
                val id: Long,
                val name: String? = null,
                val code: String? = null,
                val instanceName: String? = null,
                val htmlUrl: String? = null,
            )
        }
    }
}
