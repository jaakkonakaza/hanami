import * as v from 'valibot';
import { absoluteHttpUrlSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { TAG_SLUG } from '$lib/course/course-configuration-validation';
import { STUDENT_ROSTER_LIMITS } from '$lib/course/student-roster-limits';

function boundedNullableString(maxChars: number) {
	return v.nullable(
		v.pipe(
			v.string(),
			v.maxLength(maxChars),
			v.check(
				(value) => ![...value].some((character) => /\p{Cc}/u.test(character)),
				'Text must not contain control characters'
			)
		)
	);
}

export const courseStudentSchema = v.object({
	id: positiveSafeIntegerSchema,
	username: boundedNullableString(STUDENT_ROSTER_LIMITS.usernameChars),
	fullName: boundedNullableString(STUDENT_ROSTER_LIMITS.fullNameChars),
	email: boundedNullableString(STUDENT_ROSTER_LIMITS.emailChars),
	studentId: boundedNullableString(STUDENT_ROSTER_LIMITS.studentIdChars),
	tagSlugs: v.pipe(
		v.array(v.pipe(v.string(), v.regex(TAG_SLUG))),
		v.maxLength(STUDENT_ROSTER_LIMITS.tags),
		v.check((tags) => new Set(tags).size === tags.length, 'Student tags must be unique')
	),
	participantPageUrl: v.nullable(
		v.pipe(
			absoluteHttpUrlSchema,
			v.maxLength(STUDENT_ROSTER_LIMITS.participantUrlChars),
			v.check((value) => {
				const url = new URL(value);
				return !url.hash && (!url.port || Number(url.port) > 0);
			}, 'Participant URL must not have a fragment or port zero')
		)
	)
});

export const courseStudentDisplaySchema = v.pick(courseStudentSchema, [
	'id',
	'username',
	'fullName',
	'tagSlugs',
	'participantPageUrl'
]);

export type CourseStudentDisplay = v.InferOutput<typeof courseStudentDisplaySchema>;
