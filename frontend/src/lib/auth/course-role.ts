import type { Course } from '$lib/course/model/course';

/**
 * Ordered like the backend's `Role`, so a requirement written here reads the same as the
 * `authorizeCourse(..., Role.X)` call it mirrors. Comparison is ordered rather than by equality:
 * an equality check silently locks a teacher out of an assistant's page.
 */
const ORDER = { STUDENT: 1, ASSISTANT: 2, TEACHER: 3 } as const;

export type CourseRole = keyof typeof ORDER;

export function meetsRole(role: CourseRole, minimum: CourseRole): boolean {
	return ORDER[role] >= ORDER[minimum];
}

/**
 * Minimum role per course route, mirroring the strictest `authorizeCourse(..., Role.X)` among the
 * endpoints that route's loader calls. The frontend gate is presentation only, since the backend
 * refuses independently; it exists so a refusal renders as a 403 page rather than a 500, and so
 * navigation never offers a link the viewer cannot open.
 *
 * A route missing from this table fails `architecture.test.ts`, which is what makes access
 * default-deny instead of accidental.
 */
export const COURSE_ROUTE_ROLES: Record<string, CourseRole> = {
	'/[courseCode=courseCode]': 'STUDENT',
	'/[courseCode=courseCode]/code-questions': 'STUDENT',
	'/[courseCode=courseCode]/code-questions/[requestId]': 'STUDENT',
	'/[courseCode=courseCode]/code-questions/new': 'STUDENT',
	'/[courseCode=courseCode]/feedbacks': 'STUDENT',
	'/[courseCode=courseCode]/feedbacks/[documentId]': 'STUDENT',
	'/[courseCode=courseCode]/feedbacks/assessments/[assessmentRef]': 'STUDENT',
	'/[courseCode=courseCode]/feedbacks/new': 'ASSISTANT',
	'/[courseCode=courseCode]/grading': 'ASSISTANT',
	'/[courseCode=courseCode]/grading/[exerciseId=id]': 'ASSISTANT',
	'/[courseCode=courseCode]/grading/[exerciseId=id]/submissions/[submissionId=id]/archive':
		'ASSISTANT',
	'/[courseCode=courseCode]/grading/rubrics': 'ASSISTANT',
	'/[courseCode=courseCode]/grading/rubrics/[exerciseId=id]': 'ASSISTANT',
	'/[courseCode=courseCode]/grading/submissions': 'ASSISTANT',
	'/[courseCode=courseCode]/settings': 'TEACHER'
};

export function minimumRoleFor(routeId: string | null): CourseRole | undefined {
	return routeId ? COURSE_ROUTE_ROLES[routeId] : undefined;
}

/** Whether the viewer may open a route, for filtering navigation to what they can actually reach. */
export function canOpenRoute(course: Pick<Course, 'role'> | null, routeId: string): boolean {
	const minimum = COURSE_ROUTE_ROLES[routeId];
	return course !== null && minimum !== undefined && meetsRole(course.role, minimum);
}

/** Who may act on the grading queue rather than only read it, mirroring the TEACHER minimum the
 *  backend enforces on assignment and send operations. */
export function canEditGradingQueue(course: Pick<Course, 'role'> | null | undefined): boolean {
	return course !== null && course !== undefined && meetsRole(course.role, 'TEACHER');
}
