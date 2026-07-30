package fi.aalto.cs.hanami.app

import fi.aalto.cs.hanami.auth.AuthorizationScopeId
import fi.aalto.cs.hanami.courses.CourseAvailabilityCache
import fi.aalto.cs.hanami.courses.CourseService
import fi.aalto.cs.hanami.submissions.SubmissionContentService

internal class LocalCacheInvalidator(
    private val courses: CourseService,
    private val availability: CourseAvailabilityCache,
    private val submissions: SubmissionContentService,
) {
    fun tokenRejected(token: String) {
        val scope = AuthorizationScopeId.fromToken(token)
        courses.invalidateAuthorizationScope(scope)
        availability.invalidateAuthorizationScope(scope)
        submissions.invalidateAuthorizationScope(scope)
    }

    fun courseChanged(courseId: Long) {
        courses.invalidate(courseId)
        availability.invalidate(courseId)
        submissions.invalidateCourse(courseId)
    }
}
