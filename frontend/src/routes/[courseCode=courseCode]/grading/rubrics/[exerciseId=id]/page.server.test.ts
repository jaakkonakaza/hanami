import { describe, expect, it, vi } from 'vitest';
import { loadRubricEditorPage } from '$lib/grading/server/rubric-page.server';
import { testServerLoadEvent } from '$lib/server/test-fixtures';
import { load } from './+page.server';

type RouteEvent = Parameters<typeof load>[0];

vi.mock('$lib/grading/server/rubric-page.server', () => ({
	loadRubricEditorPage: vi.fn()
}));

vi.mock('$lib/server/backend', () => ({
	requestContextFromEvent: vi.fn(() => ({}))
}));

describe('rubric editor route', () => {
	it('uses the rubric title in the navbar and omits the assignment maximum', async () => {
		const course = {
			id: 1,
			slug: 'test-course',
			role: 'TEACHER' as const
		};
		vi.mocked(loadRubricEditorPage).mockResolvedValue({
			course: {
				...course,
				name: 'Test course',
				languages: ['en'],
				highlightLanguages: [],
				available: true
			},
			exerciseId: 22,
			rubric: {
				rubric: {
					title: 'Quality rubric',
					type: 'matrix',
					aggregation: 'sum',
					categories: []
				},
				revision: 3
			},
			exercise: {
				id: 22,
				name: { en: 'Sequence laboratory' },
				weekName: { en: 'Week 1' },
				maxPoints: 40,
				rubric: {
					exerciseId: 22,
					title: 'Quality rubric',
					maxTotal: 40,
					revision: 3,
					updatedAtMillis: 1,
					type: 'matrix',
					aggregation: 'sum'
				}
			},
			exercises: [
				{
					id: 22,
					name: { en: 'Sequence laboratory' },
					weekName: { en: 'Week 1' },
					maxPoints: 40,
					rubric: {
						exerciseId: 22,
						title: 'Quality rubric',
						maxTotal: 40,
						revision: 3,
						updatedAtMillis: 1,
						type: 'matrix',
						aggregation: 'sum'
					}
				}
			]
		});

		const result = await load(
			testServerLoadEvent<RouteEvent>({
				params: { courseCode: 'test-course', exerciseId: '22' },
				url: new URL('http://localhost/test-course/grading/rubrics/22'),
				parent: vi.fn(async () => ({ course }))
			})
		);

		expect(result.workspaceNavbar).toMatchObject({
			kind: 'rubric-editor',
			rubricTitle: 'Quality rubric'
		});
		expect(result.workspaceNavbar).not.toHaveProperty('total');
		expect(result.workspaceNavbar).not.toHaveProperty('exerciseName');
	});
});
