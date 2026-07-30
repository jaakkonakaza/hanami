import { describe, expect, it } from 'vitest';
import { testFetchContext } from '$lib/server/test-fixtures';
import { STUDENT_ROSTER_LIMITS } from '$lib/course/student-roster-limits';
import { sendReviewEmail } from './review-email-api.server';

const body = {
	subject: 'Feedback',
	html: '<p>Good work</p>',
	documentId: 'Document0001',
	expectedUpdatedAtMillis: 1
};

describe('review email response boundary', () => {
	it('accepts the bounded unique delivery recipients', async () => {
		await expect(
			sendReviewEmail(
				testFetchContext(
					async () =>
						Response.json({
							sent: true,
							recipients: ['student@example.test', 'grader@example.test'],
							updatedAtMillis: 2
						}),
					'session-id'
				),
				42,
				'7',
				body
			)
		).resolves.toMatchObject({
			sent: true,
			recipients: ['student@example.test', 'grader@example.test'],
			updatedAtMillis: 2
		});
	});

	it.each(
		[
			[],
			['same@example.test', 'same@example.test'],
			['one@example.test', 'two@example.test', 'three@example.test'],
			['x'.repeat(STUDENT_ROSTER_LIMITS.emailChars + 1)],
			['student@example.test\nBcc: attacker@example.test']
		].map((recipients) => [recipients] as const)
	)('rejects invalid recipient set %j', async (recipients) => {
		await expect(
			sendReviewEmail(
				testFetchContext(
					async () => Response.json({ sent: true, recipients, updatedAtMillis: 2 }),
					'session-id'
				),
				42,
				'7',
				body
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});
});
