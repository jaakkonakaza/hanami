import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { COURSE_CONFIGURATION_LIMITS } from './course-configuration-validation';

const backendValidatorSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/courses/CourseConfigurationValidator.kt',
		import.meta.url
	),
	'utf8'
);

function kotlinLimit(name: string): number {
	const match = backendValidatorSource.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend course configuration limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('frontend and backend course configuration limit parity', () => {
	it('pins every cross-language configuration budget', () => {
		expect(COURSE_CONFIGURATION_LIMITS).toEqual({
			nameChars: kotlinLimit('MAX_NAME_CHARS'),
			urlChars: kotlinLimit('MAX_URL_CHARS'),
			encodedBytes: kotlinLimit('MAX_ENCODED_BYTES'),
			languages: kotlinLimit('MAX_LANGUAGES'),
			highlightLanguages: kotlinLimit('MAX_HIGHLIGHT_LANGUAGES'),
			tags: kotlinLimit('MAX_TAGS'),
			graders: kotlinLimit('MAX_GRADERS'),
			manualGradingExercises: kotlinLimit('MAX_MANUAL_GRADING_EXERCISES'),
			tagNameChars: kotlinLimit('MAX_TAG_NAME_CHARS'),
			tagDescriptionChars: kotlinLimit('MAX_TAG_DESCRIPTION_CHARS'),
			tagColorChars: kotlinLimit('MAX_TAG_COLOR_CHARS'),
			graderUsernameChars: kotlinLimit('MAX_GRADER_USERNAME_CHARS'),
			graderFullNameChars: kotlinLimit('MAX_GRADER_FULL_NAME_CHARS'),
			graderEmailChars: kotlinLimit('MAX_GRADER_EMAIL_CHARS')
		});
	});
});
