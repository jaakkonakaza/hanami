import { describe, expect, it } from 'vitest';
import {
	exerciseOverview,
	graderWorkloads,
	type ExerciseSummary,
	type GraderExerciseWorkload
} from './overview';

const loopsRubric = {
	exerciseId: 10,
	title: 'Loops',
	maxTotal: 5,
	revision: 1,
	updatedAtMillis: 1_752_600_000_000,
	type: 'points' as const,
	aggregation: 'sum' as const
};
const filesRubric = {
	exerciseId: 20,
	title: 'Files',
	maxTotal: 10,
	revision: 1,
	updatedAtMillis: 1_752_600_000_000,
	type: 'scale' as const,
	aggregation: 'average' as const
};
const catalog = [
	{
		exerciseId: 10,
		title: 'Loop assignment',
		maxPoints: 5,
		rubric: loopsRubric
	},
	{
		exerciseId: 20,
		title: 'File assignment',
		maxPoints: 10,
		rubric: filesRubric
	},
	{
		exerciseId: 30,
		title: 'New rubric assignment',
		maxPoints: 12,
		rubric: null
	}
];

const exercises: ExerciseSummary[] = [
	{
		exerciseId: 10,
		assigned: 3,
		graders: 2,
		notStarted: 1,
		draft: 1,
		ready: 1,
		sent: 0
	}
];

const workloads: GraderExerciseWorkload[] = [
	{
		userId: 101,
		exerciseId: 10,
		count: 2,
		notStarted: 1,
		draft: 1,
		ready: 0,
		sent: 0
	},
	{
		userId: 102,
		exerciseId: 10,
		count: 1,
		notStarted: 0,
		draft: 0,
		ready: 1,
		sent: 0
	},
	{
		userId: 102,
		exerciseId: 20,
		count: 1,
		notStarted: 0,
		draft: 0,
		ready: 0,
		sent: 1
	}
];

describe('exerciseOverview', () => {
	it('joins compact progress summaries to rubric metadata', () => {
		expect(exerciseOverview(catalog, exercises)).toEqual([
			{
				exerciseId: 10,
				title: 'Loops',
				maxTotal: 5,
				assigned: 3,
				graders: 2,
				notStarted: 1,
				draft: 1,
				ready: 1,
				sent: 0
			},
			{
				exerciseId: 20,
				title: 'Files',
				maxTotal: 10,
				assigned: 0,
				graders: 0,
				notStarted: 0,
				draft: 0,
				ready: 0,
				sent: 0
			}
		]);
	});

	it('omits a rubric-free assignment that has no grading progress', () => {
		expect(exerciseOverview(catalog, exercises).map(({ exerciseId }) => exerciseId)).toEqual([
			10, 20
		]);
	});

	it('keeps exact progress for a catalog exercise after its rubric was deleted', () => {
		const historicalSummary: ExerciseSummary = {
			exerciseId: 30,
			assigned: 4,
			graders: 2,
			notStarted: 0,
			draft: 0,
			ready: 0,
			sent: 4
		};

		expect(exerciseOverview(catalog, [historicalSummary])).toContainEqual({
			...historicalSummary,
			title: 'New rubric assignment',
			maxTotal: 12
		});
	});
});

describe('graderWorkloads', () => {
	it('joins per-exercise progress and keeps idle assistants', () => {
		expect(
			graderWorkloads(
				[
					{ userId: 101, role: 'ASSISTANT', fullName: 'Andy', username: 'andy' },
					{ userId: 102, role: 'ASSISTANT', fullName: null, username: 'bella' },
					{ userId: 103, role: 'ASSISTANT', fullName: 'Idle', username: 'idle' },
					{ userId: 104, role: 'TEACHER', fullName: 'Terry', username: 'teacher' }
				],
				workloads,
				catalog
			)
		).toEqual([
			{
				userId: 101,
				name: 'Andy',
				total: 2,
				notStarted: 1,
				draft: 1,
				ready: 0,
				sent: 0,
				exercises: [{ exerciseId: 10, title: 'Loops', count: 2, sent: 0 }]
			},
			{
				userId: 102,
				name: 'bella',
				total: 2,
				notStarted: 0,
				draft: 0,
				ready: 1,
				sent: 1,
				exercises: [
					{ exerciseId: 10, title: 'Loops', count: 1, sent: 0 },
					{ exerciseId: 20, title: 'Files', count: 1, sent: 1 }
				]
			},
			{
				userId: 103,
				name: 'Idle',
				total: 0,
				notStarted: 0,
				draft: 0,
				ready: 0,
				sent: 0,
				exercises: []
			}
		]);
	});

	it('includes teachers and unknown claimants only when they have work', () => {
		const summaries = [
			{ ...workloads[0], userId: 104 },
			{ ...workloads[1], userId: 105 },
			{ ...workloads[2], userId: 105 }
		];
		const result = graderWorkloads(
			[{ userId: 104, role: 'TEACHER', fullName: 'Terry', username: 'teacher' }],
			summaries,
			catalog,
			{ userId: 104, name: 'Terry Teacher' }
		);

		expect(result.map((workload) => [workload.userId, workload.name])).toEqual([
			[105, '#105'],
			[104, 'Terry']
		]);
	});
});
