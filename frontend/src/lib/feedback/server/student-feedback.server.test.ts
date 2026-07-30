import { describe, expect, it, vi } from 'vitest';

vi.mock(import('$lib/server/config'), () => ({
	BACKEND_URL: 'http://backend.test',
	FRONTEND_SERVICE_SECRET: 'frontend-service-secret-with-32-bytes'
}));

import { testFetchContext } from '$lib/server/test-fixtures';
import { loadStudentAssessment, loadStudentFeedback } from './student-feedback.server';
import {
	STUDENT_ASSESSMENT_PAGE_LIMIT,
	STUDENT_DOCUMENT_PAGE_LIMIT,
	STUDENT_FEEDBACK_PAGE_LIMIT
} from '$lib/feedback/student-feedback-pagination';

const studentAssessment = {
	exerciseId: 8,
	feedbackLanguage: 'en',
	rubricTitle: 'Assessment',
	totalPoints: 4,
	unroundedTotal: 4,
	maxPoints: 5,
	type: 'points',
	aggregation: 'sum',
	overridden: false,
	sentAtMillis: 100,
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Quality' },
			points: 4,
			maxPoints: 5,
			rating: null,
			phraseTexts: {
				Phrase000001: { en: 'Clear work' }
			},
			items: [
				{
					id: 'Feedback0001',
					content: '',
					phraseId: 'Phrase000001',
					tone: 'good'
				}
			],
			comment: ''
		}
	],
	generalFeedback: '',
	fileAnnotations: {},
	sourceExcerpts: {}
};

const studentAssessmentSummary = {
	assessmentRef: '100:8:7',
	exerciseId: 8,
	rubricTitle: 'Assessment',
	totalPoints: 4,
	maxPoints: 5,
	sentAtMillis: 100
};

function assessmentDetailContext(assessment: unknown) {
	return testFetchContext(async () => {
		return Response.json(assessment);
	}, 'session-id');
}

describe('student feedback response contract', () => {
	it('loads and validates one assessment detail by stable reference', async () => {
		let requestedPath = '';
		const context = testFetchContext(async (request) => {
			const url =
				request instanceof Request
					? new URL(request.url)
					: new URL(request instanceof URL ? request.href : request);
			requestedPath = url.pathname;
			return Response.json(studentAssessment);
		}, 'session-id');

		await expect(loadStudentAssessment(context, 42, '100:8:7')).resolves.toMatchObject({
			exerciseId: 8,
			rubricTitle: 'Assessment'
		});
		expect(requestedPath).toBe('/internal/frontend/courses/42/my/assessments/100%3A8%3A7');
	});

	it('requires generated document ids', async () => {
		const context = testFetchContext(async (request) => {
			const url =
				request instanceof Request
					? new URL(request.url)
					: new URL(request instanceof URL ? request.href : request);
			if (url.pathname.endsWith('/my/documents')) {
				return Response.json(
					{
						items: [
							{
								id: 'document-1',
								updatedAtMillis: 1,
								title: 'Feedback',
								commentCount: 0
							}
						],
						nextCursor: null
					},
					{ headers: { 'x-request-id': 'invalid-document-id' } }
				);
			}
			return Response.json({ items: [], nextCursor: null });
		}, 'session-id');

		await expect(loadStudentFeedback(context, 42)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'invalid-document-id' }
		});
	});

	it('merges both sources chronologically without repeating unconsumed entries', async () => {
		const requestedUrls: URL[] = [];
		const documentItems = Array.from({ length: 21 }, (_, index) => ({
			id: `Document${String(index + 1).padStart(4, '0')}`,
			updatedAtMillis: 300 - index,
			title: `Review ${index + 1}`,
			commentCount: index
		}));
		const assessmentItems = [
			{
				...studentAssessmentSummary,
				assessmentRef: '290:8:7',
				sentAtMillis: 290
			},
			{
				...studentAssessmentSummary,
				assessmentRef: '250:9:7',
				exerciseId: 9,
				sentAtMillis: 250
			}
		];
		const context = testFetchContext(async (request) => {
			const url =
				request instanceof Request
					? new URL(request.url)
					: new URL(request instanceof URL ? request.href : request);
			requestedUrls.push(url);
			if (url.pathname.endsWith('/my/documents')) {
				const after = Number(url.searchParams.get('cursor')?.split(':')[0] ?? Infinity);
				return Response.json({
					items: documentItems.filter((item) => item.updatedAtMillis < after),
					nextCursor: null
				});
			}
			const after = Number(url.searchParams.get('cursor')?.split(':')[0] ?? Infinity);
			return Response.json({
				items: assessmentItems.filter((item) => item.sentAtMillis < after),
				nextCursor: null
			});
		}, 'session-id');

		const first = await loadStudentFeedback(context, 42);
		expect(first.items).toHaveLength(STUDENT_FEEDBACK_PAGE_LIMIT);
		expect(first.items.map((item) => item.occurredAtMillis)).toEqual(
			first.items.map((item) => item.occurredAtMillis).toSorted((left, right) => right - left)
		);
		expect(
			first.items.filter((item) => item.kind === 'assessment').map((item) => item.assessmentRef)
		).toEqual(['290:8:7']);
		expect(first.nextCursor).toEqual({
			document: '282:Document0019',
			assessment: '290:8:7'
		});

		const second = await loadStudentFeedback(
			context,
			42,
			first.nextCursor?.assessment,
			first.nextCursor?.document
		);
		expect(second.items.map((item) => item.occurredAtMillis)).toEqual([281, 280, 250]);
		expect(second.nextCursor).toBeNull();
		expect(
			requestedUrls
				.findLast((url) => url.pathname.endsWith('/my/assessments'))
				?.searchParams.get('cursor')
		).toBe('290:8:7');
		expect(
			requestedUrls
				.findLast((url) => url.pathname.endsWith('/my/documents'))
				?.searchParams.get('cursor')
		).toBe('282:Document0019');
	});

	it('accepts the maximum document page and rejects oversized assessment pages', async () => {
		const document = {
			id: 'Document0001',
			updatedAtMillis: 100,
			title: 'Review',
			commentCount: 0
		};
		const responseContext = (documents: unknown[], assessments: unknown[]) =>
			testFetchContext(async (request) => {
				const url =
					request instanceof Request
						? new URL(request.url)
						: new URL(request instanceof URL ? request.href : request);
				return url.pathname.endsWith('/my/documents')
					? Response.json({ items: documents, nextCursor: null })
					: Response.json({ items: assessments, nextCursor: null });
			}, 'session-id');

		await expect(
			loadStudentFeedback(
				responseContext(
					Array.from({ length: STUDENT_DOCUMENT_PAGE_LIMIT }, () => document),
					[studentAssessmentSummary]
				),
				42
			)
		).resolves.toMatchObject({
			items: { length: STUDENT_FEEDBACK_PAGE_LIMIT }
		});
		await expect(
			loadStudentFeedback(
				responseContext(
					[],
					Array.from({ length: STUDENT_ASSESSMENT_PAGE_LIMIT + 1 }, () => studentAssessmentSummary)
				),
				42
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('accepts floating-point scoring noise but rejects a material maximum overshoot', async () => {
		await expect(
			loadStudentAssessment(
				assessmentDetailContext({
					...studentAssessment,
					totalPoints: 5,
					unroundedTotal: 5 + Number.EPSILON * 10
				}),
				42,
				'100:8:7'
			)
		).resolves.toMatchObject({ totalPoints: 5 });

		await expect(
			loadStudentAssessment(
				assessmentDetailContext({
					...studentAssessment,
					totalPoints: 5,
					unroundedTotal: 5.000_001
				}),
				42,
				'100:8:7'
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it.each([
		[
			'an invalid feedback tone',
			() => {
				const assessment = structuredClone(studentAssessment);
				assessment.categories[0].items[0].tone = 'excellent';
				return assessment;
			}
		],
		[
			'a phrase snapshot that is not referenced by an empty feedback item',
			() => {
				const assessment = structuredClone(studentAssessment);
				assessment.categories[0].items[0].content = 'Standalone feedback';
				return assessment;
			}
		],
		[
			'duplicate feedback item IDs across categories',
			() => {
				const assessment = structuredClone(studentAssessment);
				assessment.categories.push({
					...structuredClone(assessment.categories[0]),
					id: 'Category0002'
				});
				return assessment;
			}
		]
	])('rejects %s', async (_, invalidAssessment) => {
		await expect(
			loadStudentAssessment(assessmentDetailContext(invalidAssessment()), 42, '100:8:7')
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it.each([
		{ document: '100:document-1', assessment: null },
		{ document: null, assessment: '8:0' },
		{ document: null, assessment: '8:7:6:5' }
	])('rejects malformed response cursors', async ({ document, assessment }) => {
		const context = testFetchContext(async (request) => {
			const url =
				request instanceof Request
					? new URL(request.url)
					: new URL(request instanceof URL ? request.href : request);
			return url.pathname.endsWith('/my/documents')
				? Response.json({ items: [], nextCursor: document })
				: Response.json({ items: [], nextCursor: assessment });
		}, 'session-id');

		await expect(loadStudentFeedback(context, 42)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response' }
		});
	});
});
