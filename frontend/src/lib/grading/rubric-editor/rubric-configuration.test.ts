import { describe, expect, it } from 'vitest';
import { validateRubricConfiguration } from './rubric-configuration';

const validConfiguration = {
	title: 'Review',
	type: 'points' as const,
	aggregation: 'sum' as const,
	outputMaxPoints: null,
	columns: [],
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Quality', fi: 'Laatu' },
			maxPoints: 10,
			gradeScale: null,
			levels: [],
			phrases: [
				{
					id: 'Phrase000001',
					points: 2,
					text: { en: 'Clear', fi: 'Selkeä' },
					tone: 'good',
					group: null
				}
			]
		}
	]
};

const matrixConfiguration = {
	title: 'Matrix',
	type: 'matrix' as const,
	aggregation: 'sum' as const,
	outputMaxPoints: null,
	columns: [
		{ id: 'Column000001', title: { en: 'Low' }, fraction: 0 },
		{ id: 'Column000002', title: { en: 'High' }, fraction: 100 }
	],
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Quality' },
			maxPoints: 4,
			gradeScale: null,
			levels: [
				{
					id: 'Level0000001',
					columnId: 'Column000001',
					descriptor: { en: 'Not yet' }
				},
				{
					id: 'Level0000002',
					columnId: 'Column000002',
					descriptor: { en: 'Meets' }
				}
			],
			phrases: []
		}
	]
};

const scaleConfiguration = {
	title: 'Scale',
	type: 'scale' as const,
	aggregation: 'average' as const,
	outputMaxPoints: 20,
	columns: [],
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Quality' },
			maxPoints: 0,
			gradeScale: { max: 100, step: 5 },
			levels: [],
			phrases: []
		}
	]
};

function validate(configuration: unknown) {
	return validateRubricConfiguration(JSON.stringify(configuration));
}

describe('rubric configuration validation', () => {
	it('parses a valid configuration of every rubric type', () => {
		expect(validate(validConfiguration)).toEqual({
			valid: true,
			rubric: validConfiguration
		});
		expect(validate(matrixConfiguration)).toMatchObject({ valid: true });
		expect(validate(scaleConfiguration)).toMatchObject({ valid: true });
	});

	it('distinguishes malformed JSON from an invalid rubric', () => {
		expect(validateRubricConfiguration('{')).toMatchObject({
			valid: false,
			kind: 'json',
			diagnostics: [{ from: 0, message: expect.stringContaining('closing brace') }]
		});
		expect(validate({ ...validConfiguration, categories: [] })).toMatchObject({
			valid: false,
			kind: 'rubric'
		});
		const invalidRubric = validate({
			...validConfiguration,
			categories: [{ ...validConfiguration.categories[0], maxPoints: -1 }]
		});
		expect(invalidRubric).toMatchObject({ valid: false, kind: 'rubric' });
		if (!invalidRubric.valid) {
			expect(invalidRubric.error).toContain('categories[0].maxPoints');
			expect(invalidRubric.diagnostics[0]).toMatchObject({
				from: expect.any(Number),
				to: expect.any(Number)
			});
		}
		expect(
			validate({
				...validConfiguration,
				categories: [
					{
						...validConfiguration.categories[0],
						phrases: [{ ...validConfiguration.categories[0].phrases[0], points: 'two' }]
					}
				]
			})
		).toMatchObject({
			valid: false,
			kind: 'rubric',
			error: expect.stringContaining('categories[0].phrases[0].points')
		});
		expect(
			validate({
				...validConfiguration,
				categories: [
					{
						...validConfiguration.categories[0],
						phrases: [{ ...validConfiguration.categories[0].phrases[0], points: 1.5 }]
					}
				]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
	});

	it('rejects unknown fields, invalid languages, and duplicate ids', () => {
		expect(validate({ ...validConfiguration, obsolete: true })).toMatchObject({
			valid: false,
			kind: 'rubric'
		});
		expect(
			validate({
				...validConfiguration,
				categories: [{ ...validConfiguration.categories[0], title: { '': 'Quality' } }]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
		expect(
			validate({
				...validConfiguration,
				categories: [validConfiguration.categories[0], validConfiguration.categories[0]]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
		expect(
			validate({
				...validConfiguration,
				categories: [
					validConfiguration.categories[0],
					{ ...validConfiguration.categories[0], id: 'Category0002' }
				]
			})
		).toMatchObject({
			valid: false,
			kind: 'rubric',
			error: expect.stringContaining('phrase ids must be unique')
		});
	});

	it('rejects a rubric carrying data another type owns', () => {
		expect(validate({ ...validConfiguration, columns: matrixConfiguration.columns })).toMatchObject(
			{
				valid: false,
				kind: 'rubric'
			}
		);
		expect(validate({ ...validConfiguration, outputMaxPoints: 10 })).toMatchObject({
			valid: false,
			kind: 'rubric'
		});
		expect(
			validate({
				...scaleConfiguration,
				categories: [{ ...scaleConfiguration.categories[0], maxPoints: 10 }]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
		expect(
			validate({
				...scaleConfiguration,
				categories: [
					{
						...scaleConfiguration.categories[0],
						phrases: [validConfiguration.categories[0].phrases[0]]
					}
				]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
	});

	it('requires a complete matrix row for every criterion', () => {
		expect(
			validate({
				...matrixConfiguration,
				categories: [
					{
						...matrixConfiguration.categories[0],
						levels: [matrixConfiguration.categories[0].levels[0]]
					}
				]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
		expect(
			validate({
				...matrixConfiguration,
				columns: [
					matrixConfiguration.columns[0],
					{ ...matrixConfiguration.columns[1], fraction: 101 }
				]
			})
		).toMatchObject({ valid: false, kind: 'rubric' });
	});
});
