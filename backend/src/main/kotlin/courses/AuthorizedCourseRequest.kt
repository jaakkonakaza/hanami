package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.Identity
import fi.aalto.cs.hanami.auth.Role

data class AuthorizedCourseRequest(
    val entry: CourseEntry,
    val token: String,
    val identity: Identity,
    val role: Role,
)
