import { describe, expect, it } from 'vitest';
import {
	validateCourseConfigurationTransfer,
	validateGraderCsvTransfer
} from './configuration-transfer';
import {
	formatEditableCourseConfigurationJson,
	editableCourseConfiguration
} from './editable-course-configuration';
import type { VersionedCourseConfiguration } from './course-configuration-models';

const tag = { slug: 'group-a', name: 'Group A', description: '', color: '#fff', fontWhite: false };

function configuration(
	overrides: Partial<VersionedCourseConfiguration> = {}
): VersionedCourseConfiguration {
	return {
		revision: 3,
		schemaVersion: 1,
		id: 42,
		slug: 'course-2026',
		name: 'Course',
		languages: ['en'],
		highlightLanguages: ['kotlin'],
		courseConfigUrl: null,
		templates: { automaticExtensions: true, extensions: [], excludedPathSegments: [] },
		ltiLoginUrl: null,
		listed: true,
		tags: [tag],
		visibleTagSlugs: ['group-a'],
		graders: [],
		manualGradingExercises: [],
		...overrides
	};
}

describe('course settings transfers', () => {
	it('exports only settings that are meaningful to edit', () => {
		const current = configuration();
		expect(JSON.parse(formatEditableCourseConfigurationJson(current))).toEqual(
			editableCourseConfiguration(current)
		);
		expect(formatEditableCourseConfigurationJson(current)).not.toContain('"id"');
		expect(formatEditableCourseConfigurationJson(current)).not.toContain('"graders"');
		expect(formatEditableCourseConfigurationJson(current)).not.toContain('"tags"');
		expect(formatEditableCourseConfigurationJson(current)).toContain(
			'"visibleTagSlugs": [\n    "group-a"\n  ]'
		);
	});

	it.each(['id', 'slug', 'revision', 'graders', 'tags'] as const)(
		'rejects the managed %s field',
		(field) => {
			const current = configuration();
			const editable = editableCourseConfiguration(current);
			expect(
				validateCourseConfigurationTransfer(
					JSON.stringify({ ...editable, [field]: current[field] }),
					current,
					new Set(['kotlin'])
				)
			).toMatchObject({
				ok: false,
				error: 'invalid_json',
				diagnostics: [{ message: expect.stringContaining('managed elsewhere') }]
			});
		}
	);

	it('rejects imported syntax languages the deployed highlighter cannot render', () => {
		const current = configuration();
		const imported = configuration({ highlightLanguages: ['unsupported'] });

		expect(
			validateCourseConfigurationTransfer(
				formatEditableCourseConfigurationJson(imported),
				current,
				new Set(['kotlin'])
			)
		).toMatchObject({
			ok: false,
			error: 'unsupported_highlight_language',
			diagnostics: [{ message: expect.stringContaining('not available') }]
		});
	});

	it('returns only validated editable settings', () => {
		const current = configuration({
			languages: ['en', 'fi'],
			visibleTagSlugs: ['group-a'],
			graders: [
				{
					userId: 9,
					languages: ['en', 'fi'],
					feedbackTags: ['group-a'],
					gradingTags: ['group-a']
				}
			]
		});
		const editable = editableCourseConfiguration(current);
		const result = validateCourseConfigurationTransfer(
			JSON.stringify({ ...editable, languages: ['fi'] }),
			current,
			new Set(['kotlin'])
		);

		expect(result).toEqual({
			ok: true,
			value: {
				...editable,
				languages: ['fi']
			}
		});
	});

	it('validates tag visibility without returning managed grader data', () => {
		const secondTag = {
			slug: 'group-b',
			name: 'Group B',
			description: '',
			color: '#000',
			fontWhite: true
		};
		const current = configuration({
			tags: [tag, secondTag],
			visibleTagSlugs: ['group-a', 'group-b'],
			graders: [
				{
					userId: 9,
					languages: ['en'],
					feedbackTags: ['group-a', 'group-b'],
					gradingTags: ['group-b']
				}
			]
		});
		const result = validateCourseConfigurationTransfer(
			JSON.stringify({
				...editableCourseConfiguration(current),
				visibleTagSlugs: ['group-a']
			}),
			current,
			new Set(['kotlin'])
		);

		expect(result).toMatchObject({
			ok: true,
			value: {
				visibleTagSlugs: ['group-a']
			}
		});
		if (!result.ok) throw new Error('Expected valid settings');
		expect(result.value).not.toHaveProperty('graders');
	});

	it('rejects grader tag claims that are not visible in the course', () => {
		const source = 'email;languages;feedbackTags;gradingTags\ngrader@example.test;en;hidden;\n';

		expect(validateGraderCsvTransfer(source, configuration())).toMatchObject({
			ok: false,
			error: 'unavailable_tag',
			diagnostics: [{ message: expect.stringContaining('hidden') }]
		});
	});

	it('locates malformed JSON and CSV values for inline diagnostics', () => {
		expect(
			validateCourseConfigurationTransfer('{', configuration(), new Set(['kotlin']))
		).toMatchObject({
			ok: false,
			error: 'invalid_json',
			diagnostics: [{ from: 0, message: expect.stringContaining('closing brace') }]
		});
		const source = 'email;languages;feedbackTags;gradingTags\n;en;;\n';
		expect(validateGraderCsvTransfer(source, configuration())).toMatchObject({
			ok: false,
			error: 'invalid_csv',
			diagnostics: [{ from: source.indexOf('\n') + 1 }]
		});
	});

	it('normalizes a valid grader import to a trailing newline', () => {
		const source = 'email;languages;feedbackTags;gradingTags\ngrader@example.test;en;group-a;';

		expect(validateGraderCsvTransfer(source, configuration())).toEqual({
			ok: true,
			value: `${source}\n`
		});
	});
});
