package fi.aalto.cs.hanami.grading

import fi.aalto.cs.hanami.http.CourseAuthorizer
import io.ktor.server.routing.Route

internal fun Route.gradingExerciseRoutes(
    authorizer: CourseAuthorizer,
    grading: GradingService,
) {
    gradingQueueRoutes(authorizer, grading)
    gradingAssignmentRoutes(authorizer, grading)
    assessmentRoutes(authorizer, grading)
}
