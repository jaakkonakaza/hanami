export const COURSE_STRUCTURE_LIMITS = {
	courseConfigNameChars: 255,
	weeks: 512,
	weekNameChars: 255,
	exercises: 2_048,
	exerciseNameChars: 255,
	formFieldsPerExercise: 512,
	fileFields: 10_000,
	fileFieldKeyChars: 255,
	filenameChars: 1_024,
	submissionsPerExercise: 10_000,
	submissions: 20_000,
	submissionTimestampChars: 64,
	difficulties: 256,
	difficultyNameChars: 64
} as const;
