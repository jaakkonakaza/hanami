import { describe, expect, it, vi } from 'vitest';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';
import type { Course } from '$lib/course/model/course';
import type { Rubric } from '../rubric-model';
import type { AssessmentRow, StoredAssessment } from '../assessment-schema';
import { MAX_PUBLISHED_FEEDBACK_CHARS } from '../grading-limits';
import { GradingService, type GradingServiceDependencies } from './grading-service.server';

const ctx = {
	fetch: testFetch(async () => new Response()),
	cookies: testCookies('session'),
	...testRequestContext()
};
const course: Course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: [],
	role: 'TEACHER',
	available: true
};
const rubric: Rubric = {
	title: 'Assessment',
	type: 'points',
	aggregation: 'sum',
	categories: [{ id: 'quality', title: { en: 'Quality' }, maxPoints: 5, phrases: [] }]
};
const rubricSnapshot = {
	title: rubric.title,
	type: 'points' as const,
	aggregation: 'sum' as const,
	outputMaxPoints: null,
	columns: [],
	categories: rubric.categories.map((category) => ({
		...category,
		levels: []
	}))
};
const REVISION = '00000000-0000-4000-8000-000000000001';
const OTHER_REVISION = '00000000-0000-4000-8000-000000000002';

type StoredSelection = StoredAssessment['selections'][string];
type StoredSelectionInput = Omit<Partial<StoredSelection>, 'items'> & {
	items?: (Omit<StoredSelection['items'][number], 'authorUserId'> & {
		authorUserId?: StoredSelection['items'][number]['authorUserId'];
	})[];
};
type StoredAssessmentInput = Omit<Partial<StoredAssessment>, 'selections'> & {
	selections?: Record<string, StoredSelectionInput>;
};

function storedSelection(input: StoredSelectionInput): StoredSelection {
	return {
		items: (input.items ?? []).map((item) => ({ authorUserId: null, ...item })),
		pointsOverride: input.pointsOverride ?? null,
		comment: input.comment ?? '',
		grade: input.grade ?? null,
		ratingId: input.ratingId ?? null,
		rating: input.rating ?? null,
		reviewed: input.reviewed ?? false
	};
}

function assessment(overrides: StoredAssessmentInput = {}): StoredAssessment {
	const { selections = {}, sourceExcerpts = {}, ...fields } = overrides;
	return {
		rubricRevision: 7,
		rubricStructureHash: null,
		rubricSnapshot: null,
		submissionId: 100,
		memberIds: [7],
		selections: Object.fromEntries(
			Object.entries(selections).map(([id, selection]) => [id, storedSelection(selection)])
		),
		fileAnnotations: {},
		sourceExcerpts,
		generalFeedback: '',
		staffNotes: '',
		finalGrade: null,
		feedbackLanguage: 'en',
		...fields
	};
}

function row(studentId: number, value = assessment()): AssessmentRow {
	return {
		exerciseId: 8,
		studentId,
		assessment: value.rubricSnapshot ? value : { ...value, rubricSnapshot },
		status: 'READY',
		graderUserId: 9,
		sentAtMillis: null,
		sentByUserId: null,
		revision: REVISION
	};
}

function dependencies(
	overrides: Partial<GradingServiceDependencies> = {}
): GradingServiceDependencies {
	return {
		context: () => ctx,
		getCourse: vi.fn(async () => ({
			course,
			aplusUrl: 'https://plus.example'
		})),
		getRubric: vi.fn(async () => ({ rubric, revision: 7 })),
		loadStudent: vi.fn(async () => ({
			assessment: null,
			submission: null,
			lockedByOtherGrader: false,
			initialFiles: []
		})),
		getQueue: vi.fn(async () => ({
			exerciseId: 8,
			exerciseName: 'Exercise',
			exerciseMaxPoints: 5,
			entries: [],
			summary: { total: 0, unassigned: 0, draft: 0, ready: 0, sent: 0 },
			filteredTotal: 0,
			graderUserIds: [],
			previousCursor: null,
			nextCursor: null
		})),
		getQueueEntry: vi.fn(async () => null),
		saveAssessment: vi.fn<GradingServiceDependencies['saveAssessment']>(async () => ({
			success: true,
			revision: REVISION
		})),
		getAssessment: vi.fn(async () => null),
		getReadyAssessmentPage: vi.fn(async () => ({
			ok: true as const,
			page: { items: [], nextCursor: null }
		})),
		publishAssessment: vi.fn<GradingServiceDependencies['publishAssessment']>(async () => ({
			ok: true,
			data: { studentId: 7, points: 5, status: 'recorded' as const }
		})),
		renderFeedback: vi.fn(async () => serverSanitizedHtml('<p>Feedback</p>')),
		...overrides
	};
}

describe('GradingService', () => {
	it('refuses to mark an assessment ready when its rendered publication exceeds the backend limit', async () => {
		const deps = dependencies({
			renderFeedback: vi.fn(async () =>
				serverSanitizedHtml('x'.repeat(MAX_PUBLISHED_FEEDBACK_CHARS + 1))
			)
		});
		const value = assessment({ rubricRevision: 7 });

		await expect(
			new GradingService(deps).save({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessment: value,
				status: 'READY',
				expectedRevision: REVISION,
				acknowledgeRubricRevision: false
			})
		).resolves.toEqual({
			success: false,
			retryable: false,
			conflictReason: null,
			failureReason: 'feedback-too-large'
		});
		expect(deps.renderFeedback).toHaveBeenCalledWith(rubric, value, 'en', 'email');
		expect(deps.saveAssessment).not.toHaveBeenCalled();
	});

	it('does not render publication feedback for a draft save', async () => {
		const deps = dependencies();
		const value = assessment({ rubricRevision: 7 });

		await expect(
			new GradingService(deps).save({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessment: value,
				status: 'DRAFT',
				expectedRevision: REVISION,
				acknowledgeRubricRevision: false
			})
		).resolves.toMatchObject({ success: true });
		expect(deps.getRubric).not.toHaveBeenCalled();
		expect(deps.renderFeedback).not.toHaveBeenCalled();
	});

	it('renders previews and calculates their score from the same rubric', async () => {
		const deps = dependencies();
		const service = new GradingService(deps);
		const value = assessment({
			selections: {
				quality: { items: [], pointsOverride: 3, comment: '', grade: null }
			}
		});

		await expect(
			service.preview({
				courseId: 42,
				exerciseId: 8,
				studentId: null,
				assessment: value
			})
		).resolves.toEqual({ html: '<p>Feedback</p>', points: 3 });
		expect(deps.renderFeedback).toHaveBeenCalledWith(rubric, value, 'en', 'light-dark');
	});

	it('previews a sent assessment against its stored rubric snapshot', async () => {
		const stored = { ...row(7), status: 'SENT' as const };
		const deps = dependencies({ getAssessment: vi.fn(async () => stored) });
		const service = new GradingService(deps);
		const value = assessment({
			selections: {
				quality: { items: [], pointsOverride: 3, comment: '', grade: null }
			}
		});

		await expect(
			service.preview({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessment: value
			})
		).resolves.toEqual({ html: '<p>Feedback</p>', points: 3 });
		expect(deps.renderFeedback).toHaveBeenCalledWith(rubricSnapshot, value, 'en', 'light-dark');
		expect(deps.getRubric).not.toHaveBeenCalled();
	});

	it('previews an existing row from its matching stored rubric snapshot', async () => {
		const stored = row(
			7,
			assessment({
				rubricRevision: 3,
				rubricSnapshot: { ...rubricSnapshot, title: 'Stored' }
			})
		);
		const deps = dependencies({
			getAssessment: vi.fn(async () => stored),
			getRubric: vi.fn(async () => ({
				rubric: { ...rubric, title: 'Current' },
				revision: 8
			}))
		});

		await expect(
			new GradingService(deps).preview({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessment: assessment({ rubricRevision: 3 })
			})
		).resolves.toMatchObject({ points: 0 });
		expect(deps.renderFeedback).toHaveBeenCalledWith(
			expect.objectContaining({ title: 'Stored' }),
			expect.anything(),
			'en',
			'light-dark'
		);
		expect(deps.getRubric).not.toHaveBeenCalled();
	});

	it('rejects a preview after a concurrent text-only rubric update', async () => {
		const deps = dependencies({
			getRubric: vi.fn(async () => ({
				rubric: {
					...rubric,
					categories: [
						{
							...rubric.categories[0],
							phrases: [
								{
									id: 'Phrase000001',
									points: null,
									text: { en: 'Updated wording' }
								}
							]
						}
					]
				},
				revision: 8
			}))
		});

		await expect(
			new GradingService(deps).preview({
				courseId: 42,
				exerciseId: 8,
				studentId: null,
				assessment: assessment({ rubricRevision: 7 })
			})
		).rejects.toThrow('Rubric changed after the preview was requested');
		expect(deps.renderFeedback).not.toHaveBeenCalled();
	});

	it('keeps staff notes out of the publication and sends the assessment revision', async () => {
		const publishedRubric = {
			title: 'Saved assessment',
			type: 'points' as const,
			aggregation: 'sum' as const,
			outputMaxPoints: null,
			categories: [{ ...rubric.categories[0], levels: [] }],
			columns: []
		};
		const value = assessment({
			staffNotes: 'Private note',
			rubricSnapshot: publishedRubric
		});
		const stored = row(7, value);
		const deps = dependencies({ getAssessment: vi.fn(async () => stored) });
		const service = new GradingService(deps);

		await expect(
			service.send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: REVISION
			})
		).resolves.toEqual({ studentId: 7, status: 'recorded', points: 5 });
		expect(deps.renderFeedback).toHaveBeenCalledWith(publishedRubric, value, 'en', 'email');
		expect(deps.publishAssessment).toHaveBeenCalledWith(ctx, 42, 8, 7, {
			feedbackHtml: '<p>Feedback</p>',
			assessmentRevision: REVISION
		});
	});

	it('does not post oversized rendered feedback for an existing ready assessment', async () => {
		const stored = row(7);
		const deps = dependencies({
			getAssessment: vi.fn(async () => stored),
			renderFeedback: vi.fn(async () =>
				serverSanitizedHtml('x'.repeat(MAX_PUBLISHED_FEEDBACK_CHARS + 1))
			)
		});

		await expect(
			new GradingService(deps).send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: stored.revision
			})
		).resolves.toEqual({
			studentId: 7,
			status: 'failed',
			kind: 'definite',
			error: 'Rendered feedback is too large to publish to A+'
		});
		expect(deps.publishAssessment).not.toHaveBeenCalled();
	});

	it('refuses to publish a row the sender has not seen', async () => {
		const deps = dependencies({ getAssessment: vi.fn(async () => row(7)) });
		const service = new GradingService(deps);

		await expect(
			service.send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: OTHER_REVISION
			})
		).resolves.toEqual({
			studentId: 7,
			status: 'failed',
			kind: 'stale-assessment',
			error: 'Assessment changed after it was loaded'
		});
		expect(deps.publishAssessment).not.toHaveBeenCalled();
	});

	it('never renders or posts a complete draft', async () => {
		const draft = { ...row(7), status: 'DRAFT' as const };
		const deps = dependencies({ getAssessment: vi.fn(async () => draft) });

		await expect(
			new GradingService(deps).send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: draft.revision
			})
		).resolves.toEqual({
			studentId: 7,
			status: 'failed',
			kind: 'not-ready',
			error: 'Assessment is not ready for publication'
		});
		expect(deps.renderFeedback).not.toHaveBeenCalled();
		expect(deps.publishAssessment).not.toHaveBeenCalled();
	});

	it('publishes the stored row when the queue explicitly sends it', async () => {
		const deps = dependencies({ getAssessment: vi.fn(async () => row(7)) });
		const service = new GradingService(deps);

		await expect(
			service.send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: 'stored'
			})
		).resolves.toEqual({ studentId: 7, status: 'recorded', points: 5 });
	});

	it('continues a ready batch after one assessment cannot be rendered', async () => {
		const first = row(7, assessment({ generalFeedback: 'broken' }));
		const second = row(8, assessment({ generalFeedback: 'valid' }));
		const deps = dependencies({
			getReadyAssessmentPage: vi.fn(async () => ({
				ok: true as const,
				page: {
					items: [
						{ studentId: 7, revision: first.revision },
						{ studentId: 8, revision: second.revision }
					],
					nextCursor: null
				}
			})),
			getAssessment: vi.fn(async (_ctx, _courseId, _exerciseId, studentId) =>
				studentId === 7 ? first : second
			),
			renderFeedback: vi.fn(async (_rubric, value) => {
				if (value.generalFeedback === 'broken') throw new Error('Invalid feedback');
				return serverSanitizedHtml('<p>Feedback</p>');
			}),
			publishAssessment: vi.fn<GradingServiceDependencies['publishAssessment']>(
				async (_ctx, _courseId, _exerciseId, studentId) => ({
					ok: true,
					data: { studentId, points: 4, status: 'recorded' as const }
				})
			)
		});
		const service = new GradingService(deps);

		await expect(
			service.sendReadyPage({
				courseId: 42,
				exerciseId: 8,
				afterStudentId: null
			})
		).resolves.toEqual({
			results: [
				{
					studentId: 7,
					status: 'failed',
					kind: 'definite',
					error: 'Feedback could not be rendered'
				},
				{ studentId: 8, status: 'recorded', points: 4 }
			],
			nextCursor: null,
			error: null
		});
		expect(deps.publishAssessment).toHaveBeenCalledTimes(1);
		expect(deps.getRubric).not.toHaveBeenCalled();
	});

	it.each([
		['stale_course', 'stale-course'],
		['exercise_maximum_changed', 'exercise-maximum-changed'],
		['stale_submission', 'stale-submission'],
		['assessment_not_ready', 'not-ready']
	] as const)('maps %s to the typed %s review state', async (code, kind) => {
		const stored = row(7);
		const deps = dependencies({
			getAssessment: vi.fn(async () => stored),
			publishAssessment: vi.fn(async () => ({
				ok: false as const,
				failure: { status: 409, code }
			}))
		});

		await expect(
			new GradingService(deps).send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: stored.revision
			})
		).resolves.toEqual({
			studentId: 7,
			status: 'failed',
			kind,
			error: code
		});
	});

	it('keeps uncertain publication failures typed for reconciliation', async () => {
		const stored = row(7);
		const deps = dependencies({
			getReadyAssessmentPage: vi.fn(async () => ({
				ok: true as const,
				page: {
					items: [{ studentId: 7, revision: stored.revision }],
					nextCursor: null
				}
			})),
			getAssessment: vi.fn(async () => stored),
			publishAssessment: vi.fn(async () => {
				throw new Error('connection closed after sending');
			})
		});

		await expect(
			new GradingService(deps).sendReadyPage({
				courseId: 42,
				exerciseId: 8,
				afterStudentId: null
			})
		).resolves.toEqual({
			results: [
				{
					studentId: 7,
					status: 'failed',
					kind: 'transport-uncertain',
					error: 'Publication outcome could not be confirmed'
				}
			],
			nextCursor: null,
			error: null
		});
	});

	it('treats a direct already-sent race as definitively recorded without points', async () => {
		const stored = row(7);
		const deps = dependencies({
			getAssessment: vi.fn(async () => stored),
			publishAssessment: vi.fn(async () => ({
				ok: false as const,
				failure: { status: 409, code: 'assessment_already_sent' }
			}))
		});

		await expect(
			new GradingService(deps).send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: stored.revision
			})
		).resolves.toEqual({ studentId: 7, status: 'already-recorded' });
	});

	it('treats a ready-page row that became SENT as definitively recorded', async () => {
		const stored = row(7);
		const deps = dependencies({
			getReadyAssessmentPage: vi.fn(async () => ({
				ok: true as const,
				page: {
					items: [{ studentId: 7, revision: stored.revision }],
					nextCursor: null
				}
			})),
			getAssessment: vi.fn(async () => ({
				...stored,
				status: 'SENT' as const
			}))
		});

		await expect(
			new GradingService(deps).sendReadyPage({
				courseId: 42,
				exerciseId: 8,
				afterStudentId: null
			})
		).resolves.toEqual({
			results: [{ studentId: 7, status: 'already-recorded' }],
			nextCursor: null,
			error: null
		});
		expect(deps.publishAssessment).not.toHaveBeenCalled();
	});

	it('publishes only one bounded ready-reference page per service call', async () => {
		const first = row(7);
		const events: string[] = [];
		const deps = dependencies({
			getReadyAssessmentPage: vi.fn(async (_ctx, _courseId, _exerciseId, cursor) => {
				events.push(`page:${cursor ?? 'start'}`);
				return {
					ok: true as const,
					page: {
						items: [{ studentId: 7, revision: first.revision }],
						nextCursor: 7
					}
				};
			}),
			getAssessment: vi.fn(async (_ctx, _courseId, _exerciseId, studentId) => {
				events.push(`row:${studentId}`);
				return first;
			}),
			publishAssessment: vi.fn(async (_ctx, _courseId, _exerciseId, studentId) => {
				events.push(`publish:${studentId}`);
				return {
					ok: true as const,
					data: { studentId, points: 5, status: 'recorded' as const }
				};
			})
		});

		await expect(
			new GradingService(deps).sendReadyPage({
				courseId: 42,
				exerciseId: 8,
				afterStudentId: null
			})
		).resolves.toMatchObject({ nextCursor: 7, error: null });

		expect(events).toEqual(['page:start', 'row:7', 'publish:7']);
		expect(deps.getReadyAssessmentPage).toHaveBeenCalledTimes(1);
	});

	it('preserves an assessment_sending failure as a typed uncertain result', async () => {
		const stored = row(7);
		const deps = dependencies({
			getAssessment: vi.fn(async () => stored),
			publishAssessment: vi.fn(async () => ({
				ok: false as const,
				failure: { status: 409, code: 'assessment_sending' }
			}))
		});

		await expect(
			new GradingService(deps).send({
				courseId: 42,
				exerciseId: 8,
				studentId: 7,
				assessmentRevision: stored.revision
			})
		).resolves.toEqual({
			studentId: 7,
			status: 'failed',
			kind: 'sending',
			error: 'assessment_sending'
		});
	});
});
