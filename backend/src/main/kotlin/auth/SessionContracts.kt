package fi.aalto.cs.hanami.auth

import fi.aalto.cs.hanami.preferences.UserPreferences
import kotlinx.serialization.Serializable

@Serializable
data class MeResponse(
    val userId: Long,
    val username: String,
    val fullName: String?,
    val email: String?,
    val preferences: UserPreferences,
)
