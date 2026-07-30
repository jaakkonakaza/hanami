import { afterEach, describe, expect, it, vi } from 'vitest';
import { startGradingSubmissionsPage } from '$lib/grading/server/grading-submissions-page.server';
import { testServerLoadEvent } from '$lib/server/test-fixtures';
import { load } from './+page.server';

const startPage = vi.mocked(startGradingSubmissionsPage);
type RouteEvent = Parameters<typeof load>[0];
type SubmissionPage = Awaited<ReturnType<typeof startGradingSubmissionsPage>['page']>;

vi.mock('$lib/grading/server/grading-submissions-page.server', () => ({
	startGradingSubmissionsPage: vi.fn()
}));

vi.mock('$lib/server/backend', () => ({
	detachedRequestContextFromEvent: vi.fn(() => ({}))
}));

afterEach(() => {
	vi.useRealTimers();
	vi.clearAllMocks();
});

describe('grading submissions route', () => {
	it('preserves an explicitly requested catalog exercise id', async () => {
		const course = {
			id: 1,
			slug: 'test-course',
			role: 'TEACHER'
		};
		const page = new Promise<SubmissionPage>(() => {});
		startPage.mockReturnValue({ page });
		const result = await load(
			testServerLoadEvent<RouteEvent>({
				url: new URL('http://localhost/test-course/grading/submissions?exercise=108'),
				parent: vi.fn(async () => ({ course }))
			})
		);

		expect(startPage).toHaveBeenCalledWith(expect.anything(), course, 108);
		expect(result.workspaceNavbar).toEqual({
			kind: 'grading-submissions',
			slug: 'test-course',
			exerciseId: 108,
			options: [],
			readyCount: null,
			autoAssignDisabled: true,
			sendDisabled: true,
			sendingAll: false,
			readOnly: false
		});
	});

	it('returns the empty exercise contract when no course is selected', async () => {
		const result = await load(
			testServerLoadEvent<RouteEvent>({
				url: new URL('http://localhost/grading/submissions'),
				parent: vi.fn(async () => ({ course: null }))
			})
		);

		expect(result).toMatchObject({
			exerciseOptions: [],
			exerciseId: null,
			rubricMaxPoints: null,
			queue: null
		});
		expect(startPage).not.toHaveBeenCalled();
	});

	it('streams a slow queue during client-side navigation', async () => {
		vi.useFakeTimers();
		const page = new Promise<SubmissionPage>(() => {});
		startPage.mockReturnValue({ page });
		const url = new URL('http://localhost/test-course/grading/submissions');
		const loading = load(
			testServerLoadEvent<RouteEvent>({
				url,
				isDataRequest: true,
				parent: vi.fn(async () => ({
					course: {
						id: 1,
						slug: 'test-course',
						role: 'TEACHER'
					}
				}))
			})
		);

		await vi.advanceTimersByTimeAsync(300);
		const result = await loading;

		expect(result.submissionsRegion).toEqual({
			result: null,
			promise: expect.any(Promise)
		});
	});
});
