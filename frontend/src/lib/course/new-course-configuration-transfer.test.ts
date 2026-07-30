import { describe, expect, it } from 'vitest';
import {
	formatNewCourseConfiguration,
	formatNewCourseGraderCsv,
	validateNewCourseConfiguration,
	validateNewCourseGraderCsv,
	type NewCourseConfigurationState
} from './new-course-configuration-transfer';
import { graderEmailsFromCsv } from './new-course-grader-csv';
import { COURSE_CONFIGURATION_LIMITS } from './course-configuration-validation';

function draft(): NewCourseConfigurationState {
	return {
		course: { id: 99 },
		copyFromCourseId: null,
		slug: 'programming-2026',
		name: 'Programming 2026',
		languages: ['en'],
		highlightLanguages: ['python'],
		courseConfigUrl: '',
		visibleTagSlugs: ['cohort-a'],
		availableTags: [{ slug: 'cohort-a' }],
		listed: true,
		graders: [
			{
				userId: 7,
				languages: ['en'],
				feedbackTags: ['cohort-a'],
				gradingTags: []
			}
		],
		graderEmails: { 7: 'grader@example.test' }
	};
}

describe('new course configuration transfer', () => {
	it('formats and validates the editable creation JSON', () => {
		const state = draft();
		const source = formatNewCourseConfiguration(state);
		const result = validateNewCourseConfiguration(source, state, ['python']);

		expect(result.valid).toBe(true);
		if (result.valid) {
			expect(result.value).toMatchObject({
				slug: 'programming-2026',
				name: 'Programming 2026',
				languages: ['en'],
				visibleTagSlugs: ['cohort-a']
			});
		}
	});

	it('rejects malformed field types and unsupported highlighting languages', () => {
		const state = draft();
		const malformed = JSON.stringify({
			...JSON.parse(formatNewCourseConfiguration(state)),
			languages: 'en'
		});
		expect(validateNewCourseConfiguration(malformed, state, ['python']).valid).toBe(false);

		const unsupported = JSON.stringify({
			...JSON.parse(formatNewCourseConfiguration(state)),
			highlightLanguages: ['not-bundled']
		});
		expect(validateNewCourseConfiguration(unsupported, state, ['python'])).toEqual({
			valid: false,
			error: 'The settings contain a language that syntax highlighting does not support.'
		});
	});

	it('round-trips grader email and claims through the CSV editor format', () => {
		const state = draft();
		const source = formatNewCourseGraderCsv(state);

		expect(source).toContain('grader@example.test;en;cohort-a;');
		expect(validateNewCourseGraderCsv(source, state)).toEqual({
			valid: true,
			value: [
				{
					email: 'grader@example.test',
					languages: ['en'],
					feedbackTags: ['cohort-a'],
					gradingTags: []
				}
			]
		});
	});

	it('maps exported CSV emails back to the backend user-id order', () => {
		expect(
			graderEmailsFromCsv(
				'email;languages;feedbackTags;gradingTags\n' +
					'first@example.test;;;\n' +
					'second@example.test;;;\n',
				[9, 3]
			)
		).toEqual({
			3: 'first@example.test',
			9: 'second@example.test'
		});
	});

	it('rejects grader CSV files that exceed course limits', () => {
		const header = 'email;languages;feedbackTags;gradingTags\n';
		const rows = Array.from(
			{ length: COURSE_CONFIGURATION_LIMITS.graders + 1 },
			(_, index) => `grader-${index}@example.test;;;`
		).join('\n');
		expect(validateNewCourseGraderCsv(`${header}${rows}\n`, draft()).valid).toBe(false);

		const longEmail = `${'x'.repeat(COURSE_CONFIGURATION_LIMITS.graderEmailChars)}@example.test`;
		expect(validateNewCourseGraderCsv(`${header}${longEmail};;;\n`, draft()).valid).toBe(false);
	});
});
