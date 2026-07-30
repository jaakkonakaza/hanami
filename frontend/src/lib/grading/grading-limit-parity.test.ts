import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import {
	MAX_GRADING_OVERVIEW_EXERCISES,
	MAX_GRADING_OVERVIEW_WORKLOADS,
	MAX_GRADING_QUERY_ENTRIES,
	MAX_GRADING_QUEUE_ENTRIES,
	MAX_GRADING_QUEUE_EXERCISE_NAME_CHARS,
	MAX_GRADING_QUEUE_LANGUAGE_TAGS,
	MAX_GRADING_QUEUE_MEMBERS,
	MAX_GRADING_QUEUE_MEMBER_NAME_CHARS,
	MAX_GRADING_QUEUE_TAGS,
	MAX_GRADING_QUEUE_TAG_SLUG_CHARS,
	MAX_GRADING_QUEUE_TIMESTAMP_CHARS,
	MAX_GRADING_SEARCH_CHARS,
	MAX_PUBLISHED_FEEDBACK_CHARS
} from './grading-limits';

const gradingPaginationSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/grading/GradingPagination.kt', import.meta.url),
	'utf8'
);
const rubricSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/grading/Rubric.kt', import.meta.url),
	'utf8'
);
const submissionProjectionSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/aplus/AplusSubmissionProjection.kt',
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
const studentRosterSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/courses/StudentRosterProjection.kt',
		import.meta.url
	),
	'utf8'
);
const gradingOverviewSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/grading/GradingOverviewReadStore.kt',
		import.meta.url
	),
	'utf8'
);
const feedbackHtmlSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/content/FeedbackHtmlSanitizer.kt', import.meta.url),
	'utf8'
);

function kotlinLimit(source: string, name: string): number {
	const match = source.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('frontend and backend grading limit parity', () => {
	it('pins the shared search budget', () => {
		expect(MAX_GRADING_SEARCH_CHARS).toBe(
			kotlinLimit(gradingPaginationSource, 'MAX_GRADING_SEARCH_CHARS')
		);
	});

	it('pins the rendered publication budget', () => {
		expect(MAX_PUBLISHED_FEEDBACK_CHARS).toBe(
			kotlinLimit(feedbackHtmlSource, 'MAX_FEEDBACK_HTML_LENGTH')
		);
	});

	it('pins grading overview query and aggregate dimensions', () => {
		expect({
			queryEntries: MAX_GRADING_QUERY_ENTRIES,
			exercises: MAX_GRADING_OVERVIEW_EXERCISES,
			workloads: MAX_GRADING_OVERVIEW_WORKLOADS
		}).toEqual({
			queryEntries: kotlinLimit(gradingPaginationSource, 'MAX_GRADING_QUERY_ENTRIES'),
			exercises: kotlinLimit(gradingOverviewSource, 'MAX_GRADING_OVERVIEW_EXERCISES'),
			workloads: kotlinLimit(gradingOverviewSource, 'MAX_GRADING_OVERVIEW_WORKLOADS')
		});
	});

	it('pins grading queue response limits to backend-owned domain limits', () => {
		expect({
			entries: MAX_GRADING_QUEUE_ENTRIES,
			exerciseName: MAX_GRADING_QUEUE_EXERCISE_NAME_CHARS,
			languageTags: MAX_GRADING_QUEUE_LANGUAGE_TAGS,
			memberName: MAX_GRADING_QUEUE_MEMBER_NAME_CHARS,
			members: MAX_GRADING_QUEUE_MEMBERS,
			points: MAX_GRADING_POINTS,
			tags: MAX_GRADING_QUEUE_TAGS,
			tagSlug: MAX_GRADING_QUEUE_TAG_SLUG_CHARS,
			timestamp: MAX_GRADING_QUEUE_TIMESTAMP_CHARS
		}).toEqual({
			entries: kotlinLimit(studentRosterSource, 'MAX_STUDENTS'),
			exerciseName: kotlinLimit(courseStructureSource, 'MAX_EXERCISE_NAME_CHARS'),
			languageTags: kotlinLimit(courseConfigurationSource, 'MAX_LANGUAGES'),
			memberName: kotlinLimit(studentRosterSource, 'MAX_FULL_NAME_CHARS'),
			members: kotlinLimit(submissionProjectionSource, 'MAX_SUBMITTERS'),
			points: kotlinLimit(rubricSource, 'MAX_GRADING_POINTS'),
			tags: kotlinLimit(courseConfigurationSource, 'MAX_TAGS'),
			tagSlug: kotlinLimit(courseConfigurationSource, 'MAX_TAG_SLUG_CHARS'),
			timestamp: kotlinLimit(courseStructureSource, 'MAX_SUBMISSION_TIMESTAMP_CHARS')
		});
	});
});
