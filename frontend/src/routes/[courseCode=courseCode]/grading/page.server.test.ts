import { afterEach, describe, expect, it, vi } from 'vitest';
import { loadGradingOverview } from '$lib/grading/server/grading-overview.server';
import { testServerLoadEvent } from '$lib/server/test-fixtures';
import { load } from './+page.server';

const loadOverview = vi.mocked(loadGradingOverview);
type RouteEvent = Parameters<typeof load>[0];

vi.mock('$lib/grading/server/grading-overview.server', () => ({
	loadGradingOverview: vi.fn()
}));

vi.mock('$lib/server/backend', () => ({
	requestContextFromEvent: vi.fn(() => ({}))
}));

afterEach(() => {
	vi.useRealTimers();
	vi.clearAllMocks();
});

describe('grading overview route', () => {
	it('streams a slow overview during client-side navigation', async () => {
		vi.useFakeTimers();
		let resolveOverview = (_value: unknown) => {};
		const overview = new Promise((resolve) => {
			resolveOverview = resolve;
		});
		loadOverview.mockReturnValue(overview as ReturnType<typeof loadGradingOverview>);
		const url = new URL('http://localhost/test-course/grading');
		const loading = load(
			testServerLoadEvent<RouteEvent>({
				url,
				isDataRequest: true,
				parent: vi.fn(async () => ({
					course: {
						id: 1,
						role: 'TEACHER'
					}
				}))
			})
		);

		await vi.advanceTimersByTimeAsync(300);
		const result = await loading;

		expect(result.overviewRegion).toEqual({
			result: null,
			promise: expect.any(Promise)
		});

		resolveOverview({
			rubrics: [],
			assigned: [],
			overview: { exercises: [], workloads: [] },
			staff: []
		});
	});
});
