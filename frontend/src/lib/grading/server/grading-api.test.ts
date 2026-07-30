import { describe, expect, it } from 'vitest';
import { testFetchContext } from '$lib/server/test-fixtures';
import {
	getGradingQueue,
	getReadyAssessmentPage,
	publishAssessment,
	saveAssessment
} from './grading-api.server';
import { READY_ASSESSMENT_PAGE_LIMIT } from '$lib/grading/grading-pagination';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import type { GradingQueue } from '../queue';
import {
	MAX_GRADING_QUEUE_ENTRIES,
	MAX_GRADING_QUEUE_MEMBERS,
	MAX_GRADING_QUEUE_MEMBER_NAME_CHARS,
	MAX_GRADING_QUEUE_TAGS,
	MAX_GRADING_QUEUE_TAG_SLUG_CHARS
} from '../grading-limits';

const assessment = {
	submissionId: 1,
	selections: {},
	fileAnnotations: {},
	sourceExcerpts: {},
	generalFeedback: '',
	staffNotes: '',
	finalGrade: null,
	feedbackLanguage: 'en'
};
const REVISION = '00000000-0000-4000-8000-000000000001';

const validQueue: GradingQueue = {
	exerciseId: 2,
	exerciseName: 'Exercise',
	exerciseMaxPoints: 10,
	entries: [
		{
			studentId: 3,
			submissionId: 4,
			submissionTime: '2026-07-27T10:00:00Z',
			autoGrade: 8,
			submissionTags: ['needs-review'],
			languageTags: ['en'],
			claimedTagSlugs: ['needs-review'],
			assessmentStatus: 'DRAFT',
			assessmentPoints: 9,
			graderUserId: 5,
			members: [{ id: 3, fullName: 'Student' }],
			assigneeUserId: null,
			gradingMode: 'AUTOMATIC'
		}
	],
	summary: {
		total: 1,
		unassigned: 0,
		draft: 1,
		ready: 0,
		sent: 0
	},
	filteredTotal: 1,
	graderUserIds: [5],
	previousCursor: null,
	nextCursor: null
};

type QueueMutation = (queue: GradingQueue) => void;

function mutatedQueueResponse(mutate: QueueMutation) {
	const queue = structuredClone(validQueue);
	mutate(queue);
	return getGradingQueue(
		testFetchContext(async () => Response.json(queue), 'session'),
		1,
		2
	);
}

describe('grading queue response contract', () => {
	it('accepts a bounded, internally consistent queue', async () => {
		await expect(
			getGradingQueue(
				testFetchContext(async () => Response.json(validQueue), 'session'),
				1,
				2
			)
		).resolves.toEqual(validQueue);
	});

	it('rejects a non-finite JSON number', async () => {
		const body = JSON.stringify(validQueue).replace('"autoGrade":8', '"autoGrade":1e999');
		await expect(
			getGradingQueue(
				testFetchContext(
					async () => new Response(body, { headers: { 'Content-Type': 'application/json' } }),
					'session'
				),
				1,
				2
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it.each<[string, QueueMutation]>([
		[
			'a missing primary member',
			(queue) => {
				queue.entries[0].members = [{ id: 6, fullName: null }];
			}
		],
		[
			'duplicate member IDs',
			(queue) => {
				queue.entries[0].members.push({ id: 3, fullName: null });
			}
		],
		[
			'a non-positive member ID',
			(queue) => {
				queue.entries[0].members[0].id = 0;
			}
		],
		[
			'too many members',
			(queue) => {
				queue.entries[0].members = Array.from(
					{ length: MAX_GRADING_QUEUE_MEMBERS + 1 },
					(_, index) => ({ id: index + 1, fullName: null })
				);
			}
		],
		[
			'an overlong member name',
			(queue) => {
				queue.entries[0].members[0].fullName = 'x'.repeat(MAX_GRADING_QUEUE_MEMBER_NAME_CHARS + 1);
			}
		],
		[
			'duplicate tags',
			(queue) => {
				queue.entries[0].submissionTags = ['duplicate', 'duplicate'];
			}
		],
		[
			'too many tags',
			(queue) => {
				queue.entries[0].claimedTagSlugs = Array.from(
					{ length: MAX_GRADING_QUEUE_TAGS + 1 },
					(_, index) => `tag-${index}`
				);
			}
		],
		[
			'an overlong tag',
			(queue) => {
				queue.entries[0].submissionTags = ['x'.repeat(MAX_GRADING_QUEUE_TAG_SLUG_CHARS + 1)];
			}
		],
		[
			'a malformed timestamp',
			(queue) => {
				queue.entries[0].submissionTime = 'July 27';
			}
		],
		[
			'a negative assessment result',
			(queue) => {
				queue.entries[0].assessmentPoints = -1;
			}
		],
		[
			'an excessive exercise maximum',
			(queue) => {
				queue.exerciseMaxPoints = MAX_GRADING_POINTS + 1;
			}
		],
		[
			'duplicate grader IDs',
			(queue) => {
				queue.graderUserIds = [5, 5];
			}
		],
		[
			'too many grader IDs',
			(queue) => {
				queue.graderUserIds = Array.from(
					{ length: MAX_GRADING_QUEUE_ENTRIES + 1 },
					(_, index) => index + 1
				);
			}
		],
		[
			'an entry grader missing from the grader index',
			(queue) => {
				queue.graderUserIds = [];
			}
		],
		[
			'a filtered total above the summary total',
			(queue) => {
				queue.filteredTotal = 2;
			}
		],
		[
			'more entries than the filtered total',
			(queue) => {
				queue.filteredTotal = 0;
			}
		],
		[
			'inconsistent status totals',
			(queue) => {
				queue.summary.ready = 1;
			}
		],
		[
			'duplicate queue entries',
			(queue) => {
				queue.entries.push(structuredClone(queue.entries[0]));
				queue.filteredTotal = 2;
				queue.summary.total = 2;
			}
		],
		[
			'legacy top-level identity fields',
			(queue) => {
				Object.assign(queue.entries[0], { fullName: 'Leaked name', memberIds: [3] });
			}
		],
		[
			'raw member metadata',
			(queue) => {
				Object.assign(queue.entries[0].members[0], { tagSlugs: ['private'] });
			}
		]
	])('rejects %s', async (_, mutate) => {
		await expect(mutatedQueueResponse(mutate)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response' }
		});
	});
});

describe('grading API revisions', () => {
	it.each([null, '', '0', '1x', '00000000-0000-0000-0000-00000000000x'])(
		'rejects invalid revision %s',
		async (revision) => {
			const ctx = testFetchContext(async () => {
				const headers = new Headers({ 'Content-Type': 'application/json' });
				if (revision !== null) headers.set('X-Assessment-Revision', revision);
				return new Response('{}', { status: 200, headers });
			}, 'session');

			await expect(
				saveAssessment(ctx, 1, 2, 3, {
					assessment,
					status: 'READY',
					expectedRevision: null,
					acknowledgeRubricRevision: false
				})
			).resolves.toEqual({
				success: false,
				retryable: true,
				conflictReason: null
			});
		}
	);

	it('accepts an opaque UUID revision', async () => {
		const ctx = testFetchContext(
			async () =>
				new Response('{}', {
					status: 200,
					headers: {
						'Content-Type': 'application/json',
						'X-Assessment-Revision': REVISION
					}
				}),
			'session'
		);

		await expect(
			saveAssessment(ctx, 1, 2, 3, {
				assessment,
				status: 'READY',
				expectedRevision: null,
				acknowledgeRubricRevision: false
			})
		).resolves.toEqual({ success: true, revision: REVISION });
	});

	it.each([
		['stale_rubric', 'stale-rubric'],
		['stale_course', 'stale-course']
	] as const)('maps %s to the blocking conflict %s', async (code, conflictReason) => {
		const ctx = testFetchContext(
			async () =>
				Response.json({ code }, { status: 409, headers: { 'Content-Type': 'application/json' } }),
			'session'
		);

		await expect(
			saveAssessment(ctx, 1, 2, 3, {
				assessment,
				status: 'DRAFT',
				expectedRevision: REVISION,
				acknowledgeRubricRevision: false
			})
		).resolves.toMatchObject({
			success: false,
			retryable: false,
			conflictReason
		});
	});

	it('reports a malformed successful response as retryable without inventing a conflict', async () => {
		const ctx = testFetchContext(
			async () =>
				new Response('{}', {
					status: 200,
					headers: {
						'Content-Type': 'application/json',
						'X-Request-ID': 'line break'
					}
				}),
			'session'
		);

		await expect(
			saveAssessment(ctx, 1, 2, 3, {
				assessment,
				status: 'READY',
				expectedRevision: null,
				acknowledgeRubricRevision: false
			})
		).resolves.toMatchObject({
			success: false,
			retryable: true,
			conflictReason: null
		});
	});
});

describe('grading publication contract', () => {
	it('rejects malformed publication outcomes with request correlation', async () => {
		const ctx = testFetchContext(
			async () =>
				Response.json(
					{ studentId: 3, points: 5, state: 'UNKNOWN' },
					{ headers: { 'x-request-id': 'publication-contract' } }
				),
			'session'
		);

		await expect(
			publishAssessment(ctx, 1, 2, 3, {
				feedbackHtml: '<p>Feedback</p>',
				assessmentRevision: REVISION
			})
		).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'publication-contract' }
		});
	});

	it('bounds ready-assessment pages at the backend publication batch size', async () => {
		const items = Array.from({ length: READY_ASSESSMENT_PAGE_LIMIT }, (_, index) => ({
			studentId: index + 1,
			revision: REVISION
		}));
		const result = await getReadyAssessmentPage(
			testFetchContext(
				async () => Response.json({ items, nextCursor: Number.MAX_SAFE_INTEGER }),
				'session'
			),
			1,
			2,
			null
		);
		expect(result).toMatchObject({ ok: true, page: { items } });

		await expect(
			getReadyAssessmentPage(
				testFetchContext(
					async () => Response.json({ items: [...items, items[0]], nextCursor: null }),
					'session'
				),
				1,
				2,
				null
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});
});
