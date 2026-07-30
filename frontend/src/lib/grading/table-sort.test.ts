import { describe, expect, test } from 'vitest';
import { sortExerciseRows, sortSubmissionRows } from './table-sort';

describe('grading table sorting', () => {
	const exercises = [
		{
			exerciseId: 1,
			title: 'Beta',
			maxTotal: 10,
			assigned: 2,
			notStarted: 1,
			draft: 0,
			ready: 1,
			sent: 0,
			graders: 1
		},
		{
			exerciseId: 2,
			title: 'Alpha',
			maxTotal: 10,
			assigned: 5,
			notStarted: 0,
			draft: 1,
			ready: 2,
			sent: 2,
			graders: 2
		}
	];

	test('sorts exercise text ascending and numeric columns descending', () => {
		expect(sortExerciseRows(exercises, 'exercise', 'asc').map((row) => row.title)).toEqual([
			'Alpha',
			'Beta'
		]);
		expect(sortExerciseRows(exercises, 'assigned', 'desc').map((row) => row.assigned)).toEqual([
			5, 2
		]);
	});

	const submissions = [
		{
			name: 'Beta',
			assignee: 'Zoe',
			submissionTime: '2026-07-16T10:00:00Z',
			assessmentPoints: 3,
			assessmentStatus: 'DRAFT' as const
		},
		{
			name: 'Alpha',
			assignee: 'Amy',
			submissionTime: '2026-07-17T10:00:00Z',
			assessmentPoints: 8,
			assessmentStatus: 'SENT' as const
		},
		{
			name: 'No submission',
			assignee: '',
			submissionTime: null,
			assessmentPoints: null,
			assessmentStatus: null
		}
	];
	const studentName = (row: (typeof submissions)[number]) => row.name;
	const assigneeName = (row: (typeof submissions)[number]) => row.assignee;

	test('sorts submission columns and keeps missing values last', () => {
		expect(
			sortSubmissionRows(submissions, 'students', 'asc', studentName, assigneeName).map(
				(row) => row.name
			)
		).toEqual(['Alpha', 'Beta', 'No submission']);
		expect(
			sortSubmissionRows(submissions, 'submission', 'desc', studentName, assigneeName).map(
				(row) => row.name
			)
		).toEqual(['Alpha', 'Beta', 'No submission']);
		expect(
			sortSubmissionRows(submissions, 'points', 'desc', studentName, assigneeName).map(
				(row) => row.assessmentPoints
			)
		).toEqual([8, 3, null]);
		expect(
			sortSubmissionRows(submissions, 'assignee', 'asc', studentName, assigneeName).map(
				(row) => row.assignee
			)
		).toEqual(['Amy', 'Zoe', '']);
		expect(
			sortSubmissionRows(submissions, 'assignee', 'desc', studentName, assigneeName).map(
				(row) => row.assignee
			)
		).toEqual(['Zoe', 'Amy', '']);
		expect(
			sortSubmissionRows(submissions, 'status', 'desc', studentName, assigneeName).map(
				(row) => row.assessmentStatus
			)
		).toEqual(['SENT', 'DRAFT', null]);
		expect(
			sortSubmissionRows(submissions, 'status', 'asc', studentName, assigneeName).map(
				(row) => row.assessmentStatus
			)
		).toEqual(['DRAFT', 'SENT', null]);
	});
});
