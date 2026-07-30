import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { COURSE_STRUCTURE_LIMITS } from './course-structure-limits';

const backendSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/courses/CourseStructureLimits.kt', import.meta.url),
	'utf8'
);

function kotlinLimit(name: string): number {
	const match = backendSource.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend course structure limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('frontend and backend course structure limit parity', () => {
	it('pins every frontend-consumed structure dimension', () => {
		expect(COURSE_STRUCTURE_LIMITS).toEqual({
			courseConfigNameChars: kotlinLimit('MAX_COURSE_CONFIG_NAME_CHARS'),
			weeks: kotlinLimit('MAX_WEEKS'),
			weekNameChars: kotlinLimit('MAX_WEEK_NAME_CHARS'),
			exercises: kotlinLimit('MAX_EXERCISES'),
			exerciseNameChars: kotlinLimit('MAX_EXERCISE_NAME_CHARS'),
			formFieldsPerExercise: kotlinLimit('MAX_FORM_FIELDS_PER_EXERCISE'),
			fileFields: kotlinLimit('MAX_FILE_FIELDS'),
			fileFieldKeyChars: kotlinLimit('MAX_FILE_FIELD_KEY_CHARS'),
			filenameChars: kotlinLimit('MAX_FILENAME_CHARS'),
			submissionsPerExercise: kotlinLimit('MAX_SUBMISSIONS_PER_EXERCISE'),
			submissions: kotlinLimit('MAX_SUBMISSIONS'),
			submissionTimestampChars: kotlinLimit('MAX_SUBMISSION_TIMESTAMP_CHARS'),
			difficulties: kotlinLimit('MAX_DIFFICULTIES'),
			difficultyNameChars: kotlinLimit('MAX_DIFFICULTY_NAME_CHARS')
		});
	});
});
