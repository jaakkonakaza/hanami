import { describe, expect, it, vi } from 'vitest';
import type { InitialGradingStudent } from '$lib/grading/workspace';
import { GradingStudentContent } from './grading-student-content.svelte';

describe('GradingStudentContent', () => {
	it('opens and prefetches every known submission file after the initial file', () => {
		const prefetch = vi.fn();
		const review = {
			openKeys: new Set<string>(),
			cache: new Map(),
			prefetch
		};
		const assessment = { seed: vi.fn() };
		const initial = {
			studentId: 42,
			submissionId: 91,
			status: 'ready',
			data: {
				submission: {
					grade: 8,
					maxPoints: 10,
					status: 'ready',
					htmlUrl: 'https://plus.example.test/submissions/91',
					fileCount: 3,
					autoFeedback: '',
					submitters: [42],
					submissionTags: []
				},
				assessment: null,
				lockedByOtherGrader: false
			},
			initialFiles: []
		} satisfies InitialGradingStudent;

		const content = new GradingStudentContent({
			initial,
			entry: {
				studentId: 42,
				submissionId: 91,
				submissionTime: null,
				autoGrade: null,
				submissionTags: [],
				languageTags: [],
				claimedTagSlugs: [],
				assessmentStatus: null,
				assessmentPoints: null,
				graderUserId: null,
				members: [],
				assigneeUserId: null,
				gradingMode: 'MANUAL'
			},
			scope: {
				weekId: 3,
				module: 'assignment',
				submittableFileNames: ['main.py', 'helpers.py', 'README.md']
			},
			exerciseId: 7,
			review,
			assessment,
			load: vi.fn()
		});
		content.prefetch();

		expect(prefetch).toHaveBeenCalledOnce();
		expect(prefetch).toHaveBeenCalledWith([
			{
				weekId: 3,
				module: 'assignment',
				filename: 'main.py',
				exerciseId: 7,
				submissionId: 91
			},
			{
				weekId: 3,
				module: 'assignment',
				filename: 'helpers.py',
				exerciseId: 7,
				submissionId: 91
			},
			{
				weekId: 3,
				module: 'assignment',
				filename: 'README.md',
				exerciseId: 7,
				submissionId: 91
			}
		]);
		expect(review.openKeys).toHaveLength(3);
	});

	it('does not open or prefetch the source ZIP beside its extracted files', () => {
		const prefetch = vi.fn();
		const review = {
			openKeys: new Set<string>(),
			cache: new Map(),
			prefetch
		};
		const assessment = { seed: vi.fn() };
		const initial = {
			studentId: 42,
			submissionId: 91,
			status: 'ready',
			data: {
				submission: {
					grade: 8,
					maxPoints: 10,
					status: 'ready',
					htmlUrl: 'https://plus.example.test/submissions/91',
					fileCount: 8,
					autoFeedback: '',
					submitters: [42],
					submissionTags: []
				},
				assessment: null,
				lockedByOtherGrader: false
			},
			initialFiles: []
		} satisfies InitialGradingStudent;

		const content = new GradingStudentContent({
			initial,
			entry: {
				studentId: 42,
				submissionId: 91,
				submissionTime: null,
				autoGrade: null,
				submissionTags: [],
				languageTags: [],
				claimedTagSlugs: [],
				assessmentStatus: null,
				assessmentPoints: null,
				graderUserId: null,
				members: [],
				assigneeUserId: null,
				gradingMode: 'MANUAL'
			},
			scope: {
				weekId: 3,
				module: 'capstone',
				submittableFileNames: ['signal-lost.zip']
			},
			exerciseId: 7,
			review,
			assessment,
			load: vi.fn()
		});
		content.prefetch();

		expect(review.openKeys).toHaveLength(0);
		expect(prefetch).not.toHaveBeenCalled();
	});
});
