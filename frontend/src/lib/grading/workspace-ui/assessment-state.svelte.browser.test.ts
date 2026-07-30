import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushSync } from 'svelte';
import { newAnnotation } from '$lib/annotations/annotations';
import { ReviewState } from '$lib/review/review-state.svelte';
import type { Rubric } from '$lib/grading/rubric-model';
import { AssessmentState, type SaveAssessmentFn } from './assessment-state.svelte';
import { attachAssessmentState } from './assessment-state-root.svelte';

const fileKey = '1/exercise/main.py@100:501';
const rubric: Rubric = { title: 'Exercise', type: 'points', aggregation: 'sum', categories: [] };

let cleanup: (() => void) | undefined;

afterEach(() => {
	cleanup?.();
	cleanup = undefined;
	vi.useRealTimers();
});

describe('assessment autosave', () => {
	it('saves annotation tone changes', async () => {
		vi.useFakeTimers();
		const annotation = newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 2 },
			{ id: 'ToneChange01', contentHtml: '<p>Feedback</p>' }
		);
		const review = new ReviewState({
			courseId: 1,
			studentId: '12',
			lang: 'en',
			document: {
				studentId: '12',
				title: '',
				blocks: [],
				fileAnnotations: { [fileKey]: [annotation] }
			},
			documentId: 'assessment',
			openSource: 'keys',
			loadFiles: vi.fn(async () => []),
			saveDocument: vi.fn(async () => ({ success: true, documentId: 'assessment' }))
		});
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: '00000000-0000-4000-8000-000000000001'
		}));
		const state = new AssessmentState({
			courseId: 1,
			exerciseId: 100,
			studentId: 12,
			submissionId: 501,
			memberIds: [12],
			rubric,
			initialFeedbackLanguage: 'en',
			feedbackLanguages: ['en'],
			review,
			save
		});

		cleanup = attachAssessmentState(state);
		state.seed(null);
		flushSync();

		review.setAnnotationTone(fileKey, 'ToneChange01', 'good');
		flushSync();
		expect(state.saveState).toBe('unsaved');

		await vi.advanceTimersByTimeAsync(1500);
		expect(save).toHaveBeenCalledOnce();
		expect(save.mock.calls[0][0].assessment.fileAnnotations[fileKey][0].tone).toBe('good');
	});
});
