import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { STUDENT_ROSTER_LIMITS } from './student-roster-limits';

const rosterSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/courses/StudentRosterProjection.kt',
		import.meta.url
	),
	'utf8'
);
const configurationSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/courses/CourseConfigurationValidator.kt',
		import.meta.url
	),
	'utf8'
);

function kotlinLimit(source: string, name: string): number {
	const match = source.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend student roster limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('frontend and backend student roster limit parity', () => {
	it('pins every frontend-consumed roster dimension', () => {
		expect(STUDENT_ROSTER_LIMITS).toEqual({
			students: kotlinLimit(rosterSource, 'MAX_STUDENTS'),
			usernameChars: kotlinLimit(rosterSource, 'MAX_USERNAME_CHARS'),
			fullNameChars: kotlinLimit(rosterSource, 'MAX_FULL_NAME_CHARS'),
			emailChars: kotlinLimit(rosterSource, 'MAX_EMAIL_CHARS'),
			studentIdChars: kotlinLimit(rosterSource, 'MAX_STUDENT_ID_CHARS'),
			tags: kotlinLimit(configurationSource, 'MAX_TAGS'),
			tagSlugChars: kotlinLimit(configurationSource, 'MAX_TAG_SLUG_CHARS'),
			participantUrlChars: kotlinLimit(rosterSource, 'MAX_PARTICIPANT_URL_CHARS')
		});
	});
});
