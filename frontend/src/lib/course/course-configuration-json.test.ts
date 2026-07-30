import { describe, expect, it } from 'vitest';
import {
	parseCourseConfiguration,
	parseCourseConfigurationJson,
	withCurrentRevision
} from './course-configuration-json';
import { COURSE_CONFIGURATION_LIMITS } from './course-configuration-validation';
import { grader } from './course-configuration-test-fixtures';

const valid = {
	revision: 1,
	schemaVersion: 1,
	id: 7,
	slug: 'o1',
	name: 'O1',
	languages: ['en'],
	highlightLanguages: ['python'],
	courseConfigUrl: null,
	templates: { automaticExtensions: true, extensions: [], excludedPathSegments: ['lib'] },
	ltiLoginUrl: null,
	listed: true,
	tags: [{ slug: 'andy', name: 'Andy', description: '', color: '#fff', fontWhite: false }],
	visibleTagSlugs: ['andy'],
	graders: [grader(11, ['en'], ['andy'])],
	manualGradingExercises: []
};

describe('course configuration JSON', () => {
	it('rewrites imported JSON onto the live revision', () => {
		const parsed = parseCourseConfigurationJson(
			JSON.stringify({
				revision: 1,
				schemaVersion: 1,
				id: 7,
				slug: 'o1',
				name: 'O1',
				languages: ['en'],
				highlightLanguages: ['python'],
				courseConfigUrl: null,
				templates: { automaticExtensions: true, extensions: [], excludedPathSegments: ['lib'] },
				ltiLoginUrl: null,
				listed: true,
				tags: [],
				visibleTagSlugs: [],
				graders: [],
				manualGradingExercises: []
			})
		);
		expect(withCurrentRevision(parsed, 4).revision).toBe(4);
	});

	it('parses trusted transport values without serializing them through JSON', () => {
		expect(parseCourseConfiguration(valid)).toMatchObject({ id: 7, revision: 1 });
	});

	it.each(['courseConfigUrl', 'ltiLoginUrl'] as const)(
		'requires and validates the current %s field',
		(field) => {
			const missing: Partial<typeof valid> = { ...valid };
			delete missing[field];
			expect(() => parseCourseConfiguration(missing)).toThrow(
				`${field} must be an absolute HTTP(S) URL or null`
			);
			for (const value of ['/relative', 'javascript:alert(1)', 'https://user@plus.example/path']) {
				expect(() => parseCourseConfiguration({ ...valid, [field]: value })).toThrow(
					`${field} must be an absolute HTTP(S) URL or null`
				);
			}
		}
	);

	it('rejects fractional and unsafe integer identifiers', () => {
		for (const value of [1.5, Number.MAX_SAFE_INTEGER + 1]) {
			expect(() => parseCourseConfiguration({ ...valid, id: value })).toThrow(
				'id must be a positive integer'
			);
			expect(() => parseCourseConfiguration({ ...valid, revision: value })).toThrow(
				'revision must be a positive integer'
			);
		}
	});

	it('rejects unsupported versions and unknown fields', () => {
		expect(() =>
			parseCourseConfigurationJson(JSON.stringify({ ...valid, schemaVersion: 99 }))
		).toThrow('Unsupported schemaVersion');
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					graders: [{ userId: 11, languages: ['en'], feedbackTags: [], gradingTags: [], tags: [] }]
				})
			)
		).toThrow('Unknown graders[0] field: tags');
		expect(() =>
			parseCourseConfigurationJson(JSON.stringify({ ...valid, unexpected: true }))
		).toThrow('Unknown field');
	});

	it('rejects inconsistent references and duplicate languages', () => {
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({ ...valid, visibleTagSlugs: [], graders: valid.graders })
			)
		).toThrow('unavailable tag');
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({ ...valid, highlightLanguages: ['python', 'python'] })
			)
		).toThrow('highlightLanguages must be unique');
	});

	it('bounds configuration collections and stored strings', () => {
		const configuredGrader = valid.graders[0];
		const tag = valid.tags[0];
		const invalid = [
			{ ...valid, name: 'x'.repeat(COURSE_CONFIGURATION_LIMITS.nameChars + 1) },
			{
				...valid,
				languages: Array(COURSE_CONFIGURATION_LIMITS.languages + 1).fill('en')
			},
			{
				...valid,
				highlightLanguages: Array(COURSE_CONFIGURATION_LIMITS.highlightLanguages + 1).fill('python')
			},
			{
				...valid,
				courseConfigUrl: 'https://example.test/' + 'x'.repeat(COURSE_CONFIGURATION_LIMITS.urlChars)
			},
			{ ...valid, tags: Array(COURSE_CONFIGURATION_LIMITS.tags + 1).fill(tag) },
			{
				...valid,
				visibleTagSlugs: Array(COURSE_CONFIGURATION_LIMITS.tags + 1).fill(tag.slug)
			},
			{
				...valid,
				graders: Array(COURSE_CONFIGURATION_LIMITS.graders + 1).fill(configuredGrader)
			},
			{
				...valid,
				manualGradingExercises: Array.from(
					{ length: COURSE_CONFIGURATION_LIMITS.manualGradingExercises + 1 },
					(_, index) => index + 1
				)
			},
			{
				...valid,
				tags: [
					{
						...tag,
						description: 'x'.repeat(COURSE_CONFIGURATION_LIMITS.tagDescriptionChars + 1)
					}
				],
				visibleTagSlugs: [tag.slug]
			},
			{
				...valid,
				graders: [
					{
						...configuredGrader,
						email: 'x'.repeat(COURSE_CONFIGURATION_LIMITS.graderEmailChars + 1)
					}
				]
			}
		];

		for (const configuration of invalid) {
			expect(() => parseCourseConfiguration(configuration)).toThrow();
		}
	});

	it('rejects an aggregate configuration that exceeds the encoded byte budget', () => {
		const tags = Array.from({ length: COURSE_CONFIGURATION_LIMITS.tags }, (_, index) => {
			const slug = `t${index.toString().padStart(3, '0')}${'x'.repeat(46)}`;
			return { ...valid.tags[0], slug };
		});
		const tagSlugs = tags.map((tag) => tag.slug);
		const oversized = {
			...valid,
			tags,
			visibleTagSlugs: tagSlugs,
			graders: Array.from({ length: COURSE_CONFIGURATION_LIMITS.graders }, (_, index) => ({
				userId: index + 1,
				languages: ['en'],
				feedbackTags: tagSlugs,
				gradingTags: tagSlugs
			}))
		};

		expect(() => parseCourseConfiguration(oversized)).toThrow('Configuration is too large');
	});

	it('requires positive staff grader identities', () => {
		expect(() =>
			parseCourseConfiguration({
				...valid,
				graders: [{ ...valid.graders[0], userId: 0 }]
			})
		).toThrow('positive integer');
		expect(() =>
			parseCourseConfiguration({
				...valid,
				graders: [{ ...valid.graders[0], role: 'STUDENT' }]
			})
		).toThrow('must be ASSISTANT or TEACHER');
	});

	it('requires complete template settings', () => {
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					templates: { extensions: [], excludedPathSegments: [] }
				})
			)
		).toThrow('templates.automaticExtensions must be a boolean');
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					templates: {
						automaticExtensions: false,
						extensions: null,
						excludedPathSegments: []
					}
				})
			)
		).toThrow('templates.extensions must be an array');
	});

	it('normalizes and validates template settings', () => {
		expect(
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					templates: {
						automaticExtensions: false,
						extensions: ['.PY', 'py'],
						excludedPathSegments: ['LIB']
					}
				})
			).templates
		).toEqual({ automaticExtensions: false, extensions: ['py'], excludedPathSegments: ['lib'] });
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					templates: {
						automaticExtensions: false,
						extensions: ['py.ts'],
						excludedPathSegments: []
					}
				})
			)
		).toThrow('invalid value');
		expect(
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					templates: {
						automaticExtensions: true,
						extensions: [],
						excludedPathSegments: [' LIB ', 'lib', 'generated files']
					}
				})
			).templates.excludedPathSegments
		).toEqual(['lib', 'generated files']);
		expect(() =>
			parseCourseConfigurationJson(
				JSON.stringify({
					...valid,
					templates: {
						automaticExtensions: true,
						extensions: ['py'],
						excludedPathSegments: []
					}
				})
			)
		).toThrow('must be empty');
	});
});
