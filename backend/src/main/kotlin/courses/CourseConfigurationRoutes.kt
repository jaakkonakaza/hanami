package fi.aalto.cs.hanami.courses

import fi.aalto.cs.hanami.auth.SessionService
import fi.aalto.cs.hanami.http.CourseAuthorizer
import io.ktor.server.routing.Route

internal fun Route.courseConfigurationRoutes(
    authorizer: CourseAuthorizer,
    sessions: SessionService,
    settings: CourseSettingsService,
    refreshJobs: CourseRefreshJobs,
) {
    courseConfigurationDiscoveryRoutes(sessions, settings)
    configuredCourseSettingsRoutes(authorizer, settings, refreshJobs)
}
