export const SUBMISSION_CONTENT_LIMITS = {
	files: 500,
	filenameChars: 1_024,
	submitters: 100,
	submissionTimestampChars: 64,
	tags: 256,
	inlineFileBytes: 5 * 1024 * 1024,
	unchangedLines: 5_000
} as const;
