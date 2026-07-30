import { describe, expect, it, vi } from 'vitest';
import type { Course } from '$lib/course/model/course';
import type { CourseStudentList } from '$lib/course/model/student';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';
import {
	FeedbackPageService,
	type FeedbackPageDependencies,
	type FeedbackPageInput
} from './feedback-page.server';

const ctx = {
	fetch: testFetch(async () => new Response()),
	cookies: testCookies('session'),
	...testRequestContext()
};
const studentCourse: Course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	languages: ['fi'],
	highlightLanguages: [],
	role: 'STUDENT',
	available: true
};
const input: FeedbackPageInput = {
	ctx,
	course: studentCourse,
	userId: 7,
	preferences: EMPTY_USER_PREFERENCES,
	requestedTags: undefined,
	aplusUrl: 'https://plus.example',
	assessmentCursor: null,
	documentCursor: null,
	staffStudentId: null
};

function dependencies(overrides: Partial<FeedbackPageDependencies> = {}): FeedbackPageDependencies {
	return {
		loadStudentFeedback: vi.fn(async () => ({
			items: [],
			nextCursor: null
		})),
		loadStudents: vi.fn(
			async (): Promise<CourseStudentList> => ({
				students: [],
				total: 0,
				filters: { languages: [], tags: [] },
				activeTags: [],
				defaultTag: null,
				userTags: [],
				fetchedAtMillis: 0,
				freshness: 'fresh',
				refreshing: false
			})
		),
		loadDocuments: vi.fn(async () => ({ items: [], nextCursor: null })),
		renderMarkdown: vi.fn(async (markdown) => serverSanitizedHtml(`<p>${markdown}</p>`)),
		...overrides
	};
}

describe('FeedbackPageService', () => {
	it('keeps the student list lightweight and renders assessment details separately', async () => {
		const deps = dependencies({
			loadStudentFeedback: vi.fn(async () => ({
				items: [
					{
						kind: 'assessment' as const,
						assessmentRef: '100:8:7',
						exerciseId: 8,
						rubricTitle: 'Assessment',
						totalPoints: 4,
						maxPoints: 5,
						sentAtMillis: 100,
						occurredAtMillis: 100
					}
				],
				nextCursor: { document: '100:Document0001', assessment: '100:8:7' }
			}))
		});
		const service = new FeedbackPageService(deps);
		const result = await service.load(input);

		expect(result.staff).toBeNull();
		const student = await result.student;
		expect(student?.items).toEqual([
			expect.objectContaining({ kind: 'assessment', assessmentRef: '100:8:7' })
		]);
		expect(deps.renderMarkdown).not.toHaveBeenCalled();

		const assessment = await service.renderAssessment({
			exerciseId: 8,
			feedbackLanguage: 'en',
			rubricTitle: 'Assessment',
			totalPoints: 4,
			unroundedTotal: 3.75,
			maxPoints: 5,
			type: 'scale',
			aggregation: 'average',
			overridden: false,
			sentAtMillis: 100,
			categories: [
				{
					id: 'quality',
					title: { en: 'Quality', fi: 'Laatu' },
					points: 4,
					maxPoints: 5,
					phraseTexts: { Feedback0001: { en: 'Clear', fi: 'Selkeä' } },
					rating: {
						title: { en: 'Proficient', fi: 'Taitava' },
						descriptor: { en: 'Clear work', fi: 'Selkeää työtä' },
						points: 4,
						maxPoints: 5
					},
					items: [
						{
							id: 'Feedback0001',
							content: '',
							phraseId: 'Feedback0001',
							tone: 'note'
						}
					],
					comment: ''
				}
			],
			generalFeedback: 'Well done',
			fileAnnotations: {},
			sourceExcerpts: {}
		});
		expect(assessment.feedback.numberLocale).toBe('en');
		expect(assessment.feedback.generalFeedbackHtml).toBe('<p>Well done</p>');
		expect(assessment.feedback.categories[0]).toMatchObject({
			title: 'Quality',
			points: 4,
			maxPoints: 5,
			ratingTitle: 'Proficient',
			ratingDescriptor: 'Clear work'
		});
		expect(assessment.feedback.total).toEqual({
			heading: 'Total',
			points: 4,
			maxPoints: 5
		});
		expect(assessment.feedback.categories[0].groups[0].items[0].tone).toBe('note');
		expect(assessment.feedback.categories[0].groups[0].items[0].contentHtml).toBe('<p>Clear</p>');
		expect(deps.loadStudentFeedback).toHaveBeenCalledWith(ctx, 42, null, null);
		expect(deps.loadStudents).not.toHaveBeenCalled();
		expect(deps.loadDocuments).not.toHaveBeenCalled();
	});

	it('coalesces the independent staff list and document loads', async () => {
		const deps = dependencies();
		const result = await new FeedbackPageService(deps).load({
			...input,
			course: { ...studentCourse, role: 'TEACHER' },
			requestedTags: ['cohort']
		});

		expect(result.student).toBeNull();
		expect(await result.staff).toMatchObject({
			total: 0,
			documents: [],
			documentNextCursor: null,
			aplusUrl: 'https://plus.example'
		});
		expect(deps.loadStudents).toHaveBeenCalledWith(
			ctx,
			expect.objectContaining({ role: 'TEACHER' }),
			7,
			EMPTY_USER_PREFERENCES,
			['cohort']
		);
		expect(deps.loadDocuments).toHaveBeenCalledWith(ctx, 42, {
			hasContent: true,
			sort: 'modified',
			direction: 'desc',
			limit: 50
		});
	});
});
