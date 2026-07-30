import * as v from 'valibot';
import type { FetchContext } from '$lib/server/backend';
import {
	backendFailure,
	backendOperation,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { positivePathId } from '$lib/server/path-parameters';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { postCoursesCourseIdStudentsStudentIdEmail } from '$lib/server/generated/backend-api';
import { STUDENT_ROSTER_LIMITS } from '$lib/course/student-roster-limits';

const emailResult = v.object({
	sent: v.literal(true),
	recipients: v.pipe(
		v.array(
			v.pipe(
				v.string(),
				v.nonEmpty(),
				v.maxLength(STUDENT_ROSTER_LIMITS.emailChars),
				v.check(
					(value) => ![...value].some((character) => /\p{Cc}/u.test(character)),
					'Recipient must not contain control characters'
				)
			)
		),
		v.minLength(1),
		v.maxLength(2),
		v.check(
			(recipients) => new Set(recipients).size === recipients.length,
			'Email recipients must be unique'
		)
	),
	updatedAtMillis: positiveSafeIntegerSchema
});

export async function sendReviewEmail(
	ctx: FetchContext,
	courseId: number,
	studentId: string,
	body: {
		subject: string;
		html: string;
		documentId: string;
		expectedUpdatedAtMillis: number;
	}
) {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdStudentsStudentIdEmail({
			client: createBackendClient(ctx),
			path: { courseId, studentId: positivePathId(studentId) },
			body
		})
	);
	if (!data) {
		const failure = backendFailure(error, response);
		return {
			sent: false as const,
			recipients: [] as string[],
			conflict: response.status === 409,
			error: failure.detail ?? failure.code,
			failure
		};
	}
	return {
		...validateBackendData(response, () => v.parse(emailResult, data)),
		conflict: false as const,
		error: null
	};
}
