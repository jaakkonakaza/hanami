import { afterEach, describe, expect, it, vi } from 'vitest';
import { getCourseBySlug } from '$lib/course/course.server';
import { testServerLoadEvent } from '$lib/server/test-fixtures';
import type { CourseRole } from '$lib/auth/course-role';
import { load } from './+layout.server';

vi.mock('$lib/course/course.server', () => ({ getCourseBySlug: vi.fn() }));
vi.mock('$lib/server/backend', () => ({
	requestContextFromEvent: vi.fn(() => ({})),
	InvalidSessionError: class InvalidSessionError extends Error {}
}));

const courseFor = vi.mocked(getCourseBySlug);
type RouteEvent = Parameters<typeof load>[0];

const loadAs = (role: CourseRole, routeId: string) => {
	courseFor.mockResolvedValue({
		course: {
			id: 1,
			slug: 'course',
			name: 'Course',
			role,
			languages: [],
			highlightLanguages: [],
			available: true
		},
		aplusUrl: 'https://aplus.example'
	} as Awaited<ReturnType<typeof getCourseBySlug>>);
	return load(
		testServerLoadEvent<RouteEvent>({
			url: new URL('http://localhost/course'),
			params: { courseCode: 'course' },
			routeId,
			parent: async () => ({})
		})
	);
};

afterEach(() => vi.clearAllMocks());

describe('course role gate', () => {
	it('admits a role at or above the route minimum', async () => {
		await expect(
			loadAs('ASSISTANT', '/[courseCode=courseCode]/grading/submissions')
		).resolves.toMatchObject({ course: { role: 'ASSISTANT' } });
		await expect(loadAs('TEACHER', '/[courseCode=courseCode]/settings')).resolves.toMatchObject({
			course: { role: 'TEACHER' }
		});
		await expect(loadAs('STUDENT', '/[courseCode=courseCode]/feedbacks')).resolves.toMatchObject({
			course: { role: 'STUDENT' }
		});
	});

	it('refuses a role below the minimum with 403, not a server error', async () => {
		await expect(loadAs('STUDENT', '/[courseCode=courseCode]/grading')).rejects.toMatchObject({
			status: 403
		});
		await expect(loadAs('ASSISTANT', '/[courseCode=courseCode]/settings')).rejects.toMatchObject({
			status: 403
		});
	});

	it('refuses a route that declares no minimum, so access is default-deny', async () => {
		await expect(loadAs('TEACHER', '/[courseCode=courseCode]/undeclared')).rejects.toMatchObject({
			status: 500
		});
	});
});
