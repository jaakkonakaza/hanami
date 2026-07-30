import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Course } from '$lib/course/model/course';
import { testFetchContext } from '$lib/server/test-fixtures';
import { getRubric, listRubricExerciseCatalog } from './rubric-api.server';
import { loadRubricEditorPage, loadRubricListPage } from './rubric-page.server';

vi.mock('./rubric-api.server', () => ({
	getRubric: vi.fn(),
	listRubricExerciseCatalog: vi.fn()
}));

const course: Course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: [],
	role: 'TEACHER',
	available: true
};
const ctx = testFetchContext(async () => new Response(), 'session');
const rubricSummary = {
	exerciseId: 108,
	title: 'Later rubric',
	maxTotal: 10,
	revision: 2,
	updatedAtMillis: 1_752_600_000_001,
	type: 'points' as const,
	aggregation: 'sum' as const
};
const catalog = [
	{
		id: 8,
		name: { en: 'First exercise' },
		weekName: { en: 'Week' },
		maxPoints: 10,
		rubric: null
	},
	{
		id: 108,
		name: { en: 'Later exercise' },
		weekName: { en: 'Week' },
		maxPoints: 10,
		rubric: rubricSummary
	}
];

describe('rubric page loaders', () => {
	beforeEach(() => {
		vi.clearAllMocks();
	});

	it('uses exact catalog membership in the editor', async () => {
		vi.mocked(getRubric).mockResolvedValue({
			rubric: { title: 'Later rubric', type: 'points', aggregation: 'sum', categories: [] },
			revision: 2
		});
		vi.mocked(listRubricExerciseCatalog).mockResolvedValue(catalog);

		const result = await loadRubricEditorPage(ctx, course, 108);

		expect(result.exercise).toEqual(catalog[1]);
		expect(result.exercises).toEqual(catalog);
	});

	it('uses the catalog as the complete authoritative rubric list', async () => {
		vi.mocked(listRubricExerciseCatalog).mockResolvedValue(catalog);

		const result = await loadRubricListPage(ctx, course);

		expect(listRubricExerciseCatalog).toHaveBeenCalledWith(ctx, course.id, 'en');
		expect(result.exercises).toEqual(catalog.map(({ rubric: _rubric, ...exercise }) => exercise));
		expect(result.rubrics).toEqual([rubricSummary]);
	});
});
