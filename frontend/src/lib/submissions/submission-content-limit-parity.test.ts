import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { SUBMISSION_CONTENT_LIMITS } from './submission-content-limits';

const submissionProjectionSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/aplus/AplusSubmissionProjection.kt',
		import.meta.url
	),
	'utf8'
);
const submissionContentSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/submissions/SubmissionContentModels.kt',
		import.meta.url
	),
	'utf8'
);
const courseConfigurationSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/courses/CourseConfigurationValidator.kt',
		import.meta.url
	),
	'utf8'
);
const courseStructureSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/courses/CourseStructureLimits.kt', import.meta.url),
	'utf8'
);
const templateMatchingSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/templates/TemplateMatching.kt', import.meta.url),
	'utf8'
);

function kotlinLimit(source: string, name: string): number {
	const match = source.match(new RegExp(`(?:private )?const val ${name} = ([0-9_ *]+)`));
	if (!match) throw new Error(`Missing backend limit ${name}`);
	return match[1]
		.split('*')
		.map((factor) => Number(factor.trim().replaceAll('_', '')))
		.reduce((product, factor) => product * factor, 1);
}

describe('frontend and backend submission content limit parity', () => {
	it('pins every frontend-consumed response dimension', () => {
		expect(SUBMISSION_CONTENT_LIMITS).toEqual({
			files: kotlinLimit(submissionProjectionSource, 'MAX_FILES'),
			filenameChars: kotlinLimit(courseStructureSource, 'MAX_FILENAME_CHARS'),
			submitters: kotlinLimit(submissionProjectionSource, 'MAX_SUBMITTERS'),
			submissionTimestampChars: kotlinLimit(
				courseStructureSource,
				'MAX_SUBMISSION_TIMESTAMP_CHARS'
			),
			tags: kotlinLimit(courseConfigurationSource, 'MAX_TAGS'),
			inlineFileBytes: kotlinLimit(submissionContentSource, 'MAX_INLINE_FILE_BYTES'),
			unchangedLines: kotlinLimit(templateMatchingSource, 'MAX_DIFF_LINES')
		});
	});
});
