import { describe, expect, it } from 'vitest';
import { buildNewCourseDraftPayload, reconcileCopiedCourseSettings } from './new-course-draft';

describe('new course draft payload', () => {
	it('reports settings omitted while copying to a different A+ course', () => {
		const result = reconcileCopiedCourseSettings(
			{
				visibleTagSlugs: ['aalto', 'english'],
				graders: [
					{ userId: 1, languages: ['en'], feedbackTags: ['aalto', 'english'], gradingTags: [] },
					{ userId: 2, languages: ['en'], feedbackTags: ['aalto'], gradingTags: [] }
				]
			},
			new Set(['aalto']),
			new Set([1])
		);

		expect(result).toEqual({
			visibleTagSlugs: ['aalto'],
			graders: [{ userId: 1, languages: ['en'], feedbackTags: ['aalto'], gradingTags: [] }],
			skippedTagCount: 1,
			skippedGraderCount: 1
		});
	});

	it('removes grader claims for tags that are not visible on the target course', () => {
		const result = reconcileCopiedCourseSettings(
			{
				visibleTagSlugs: ['visible'],
				graders: [
					{ userId: 1, languages: ['en'], feedbackTags: ['visible', 'hidden'], gradingTags: [] }
				]
			},
			new Set(['visible', 'hidden']),
			new Set([1])
		);

		expect(result.graders).toEqual([
			{ userId: 1, languages: ['en'], feedbackTags: ['visible'], gradingTags: [] }
		]);
	});

	it('carries grading tag claims through reconciliation and payload building', () => {
		const result = reconcileCopiedCourseSettings(
			{
				visibleTagSlugs: ['aalto', 'reviewers'],
				graders: [
					{
						userId: 1,
						languages: ['en'],
						feedbackTags: ['aalto'],
						gradingTags: ['reviewers', 'hidden']
					}
				]
			},
			new Set(['aalto', 'reviewers']),
			new Set([1])
		);

		expect(result.graders).toEqual([
			{ userId: 1, languages: ['en'], feedbackTags: ['aalto'], gradingTags: ['reviewers'] }
		]);

		const payload = buildNewCourseDraftPayload({
			courseId: 2,
			copyFromCourseId: 1,
			slug: 'next',
			name: 'Next',
			languages: ['en'],
			highlightLanguages: ['python'],
			listed: true,
			courseConfigUrl: '',
			visibleTagSlugs: result.visibleTagSlugs,
			availableTagSlugs: ['aalto', 'reviewers'],
			graders: result.graders
		});
		expect(payload?.graders).toEqual([
			{ userId: 1, languages: ['en'], feedbackTags: ['aalto'], gradingTags: ['reviewers'] }
		]);
	});

	it('preserves an explicitly empty tag visibility selection', () => {
		const payload = buildNewCourseDraftPayload({
			courseId: 1,
			copyFromCourseId: null,
			slug: 'test-course',
			name: 'Test Course',
			languages: ['en'],
			highlightLanguages: ['python'],
			listed: true,
			courseConfigUrl: '',
			visibleTagSlugs: [],
			availableTagSlugs: [],
			graders: []
		});
		expect(payload).toEqual({
			courseId: 1,
			copyFromCourseId: null,
			slug: 'test-course',
			name: 'Test Course',
			languages: ['en'],
			highlightLanguages: ['python'],
			listed: true,
			courseConfigUrl: null,
			visibleTagSlugs: [],
			graders: []
		});
	});

	it('preserves copied integration fields and graders', () => {
		const payload = buildNewCourseDraftPayload({
			courseId: 2,
			copyFromCourseId: 1,
			slug: 'next',
			name: 'Next',
			languages: ['fi', 'en'],
			highlightLanguages: ['scala', 'typst'],
			listed: false,
			courseConfigUrl: 'https://example.test/c.json',
			visibleTagSlugs: ['fi'],
			availableTagSlugs: ['fi'],
			graders: [{ userId: 11, languages: ['fi'], feedbackTags: ['fi'], gradingTags: [] }]
		});
		expect(payload?.copyFromCourseId).toBe(1);
		expect(payload?.courseConfigUrl).toBe('https://example.test/c.json');
		expect(payload?.highlightLanguages).toEqual(['scala', 'typst']);
		expect(payload?.visibleTagSlugs).toEqual(['fi']);
		expect(payload?.graders).toEqual([
			{ userId: 11, languages: ['fi'], feedbackTags: ['fi'], gradingTags: [] }
		]);
	});

	it('rejects malformed course config URLs', () => {
		const base = {
			courseId: 2,
			copyFromCourseId: null,
			slug: 'next',
			name: 'Next',
			languages: ['en'],
			highlightLanguages: ['python'],
			listed: true,
			visibleTagSlugs: [],
			availableTagSlugs: [],
			graders: []
		};
		expect(
			buildNewCourseDraftPayload({
				...base,
				courseConfigUrl: 'not a url'
			})
		).toBeNull();
	});

	it('can clear copied integration fields with empty inputs', () => {
		const payload = buildNewCourseDraftPayload({
			courseId: 2,
			copyFromCourseId: 1,
			slug: 'next',
			name: 'Next',
			languages: ['en'],
			highlightLanguages: ['python'],
			listed: true,
			courseConfigUrl: '  ',
			visibleTagSlugs: [],
			availableTagSlugs: [],
			graders: []
		});
		expect(payload?.courseConfigUrl).toBeNull();
	});

	it('rejects tags that are unavailable or hidden on the target course', () => {
		const base = {
			courseId: 2,
			copyFromCourseId: null,
			slug: 'next',
			name: 'Next',
			languages: ['en'],
			highlightLanguages: ['python'],
			listed: true,
			courseConfigUrl: '',
			availableTagSlugs: ['target'],
			graders: []
		};

		expect(buildNewCourseDraftPayload({ ...base, visibleTagSlugs: ['source-only'] })).toBeNull();
		expect(
			buildNewCourseDraftPayload({
				...base,
				visibleTagSlugs: [],
				graders: [{ userId: 11, languages: ['en'], feedbackTags: ['target'], gradingTags: [] }]
			})
		).toBeNull();
		expect(
			buildNewCourseDraftPayload({
				...base,
				visibleTagSlugs: [],
				graders: [{ userId: 11, languages: ['en'], feedbackTags: [], gradingTags: ['target'] }]
			})
		).toBeNull();
	});
});
