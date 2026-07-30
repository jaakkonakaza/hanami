import { afterEach, describe, expect, it, vi } from 'vitest';
import type { Course } from '$lib/course/model/course';
import { loadRubricListPage } from '$lib/grading/server/rubric-page.server';
import { testServerLoadEvent } from '$lib/server/test-fixtures';
import { load } from './+page.server';

const loadRubrics = vi.mocked(loadRubricListPage);
type RouteEvent = Parameters<typeof load>[0];

vi.mock('$lib/grading/server/rubric-page.server', () => ({
	loadRubricListPage: vi.fn()
}));

vi.mock('$lib/server/backend', () => ({
	requestContextFromEvent: vi.fn(() => ({}))
}));

afterEach(() => {
	vi.clearAllMocks();
});

describe('rubric list route', () => {
	it('returns the authoritative exercise catalog in the initial region', async () => {
		const course = {
			available: true,
			highlightLanguages: [],
			id: 1,
			languages: ['en'],
			name: 'Test Course',
			role: 'TEACHER',
			slug: 'test-course'
		} satisfies Course;
		const exercises = [
			{
				id: 100,
				name: { en: 'Exercise' },
				weekName: { en: 'Week' },
				maxPoints: 10
			}
		];
		loadRubrics.mockResolvedValue({
			course,
			rubrics: [],
			exercises
		});
		const url = new URL('http://localhost/test-course/grading/rubrics');
		const result = await load(
			testServerLoadEvent<RouteEvent>({
				url,
				isDataRequest: true,
				parent: vi.fn(async () => ({ course }))
			})
		);

		expect(result.exercises).toEqual(exercises);
	});
});
