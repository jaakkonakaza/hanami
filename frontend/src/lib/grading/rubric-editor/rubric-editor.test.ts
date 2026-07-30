import { describe, expect, test } from 'vitest';
import type { Rubric } from '$lib/grading/rubric-model';
import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import {
	categoryMaxPointsInvalid,
	columnFractionInvalid,
	editableRubric,
	gradeScaleErrors,
	matchingCategories,
	matchingPhrases,
	missingLanguages,
	moveItem,
	noFullColumn,
	normalizedRubric,
	outputMaxPointsInvalid,
	phrasePointsInvalid,
	rubricEditorValidation,
	rubricFingerprint
} from './rubric-editor';
import { rubricExerciseMaximumValid } from '$lib/grading/rubric-model';

const rubric: Rubric = {
	title: ' Example ',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'requirements',
			title: { en: 'Requirements', fi: 'Vaatimukset' },
			maxPoints: 5,
			gradeScale: null,
			phrases: [
				{
					id: 'map',
					points: null,
					text: { en: 'Clear map', fi: 'Selkeä kartta' },
					tone: 'good',
					group: { en: 'World', fi: 'Maailma' }
				},
				{
					id: 'walkthrough',
					points: 0,
					text: { en: 'Working walkthrough', fi: 'Toimiva läpipeluuohje' },
					tone: 'note',
					group: null
				}
			]
		},
		{
			id: 'quality',
			title: { en: 'Code quality', fi: 'Koodin laatu' },
			maxPoints: 10,
			phrases: []
		}
	]
};

const matrix: Rubric = {
	title: 'Matrix',
	type: 'matrix',
	aggregation: 'sum',
	columns: [
		{ id: 'developing', title: { en: 'Developing' }, fraction: 50 },
		{ id: 'meets', title: { en: 'Meets' }, fraction: 100 }
	],
	categories: [
		{
			id: 'criterion',
			title: { en: 'Criterion' },
			maxPoints: 4,
			gradeScale: null,
			levels: [
				{ id: 'level-a', columnId: 'developing', descriptor: { en: 'Partly' } },
				{ id: 'level-b', columnId: 'meets', descriptor: { en: 'Fully' } }
			],
			phrases: []
		}
	]
};

const scale: Rubric = {
	title: 'Scale',
	type: 'scale',
	aggregation: 'average',
	outputMaxPoints: 20,
	categories: [
		{
			id: 'holistic',
			title: { en: 'Holistic' },
			maxPoints: 0,
			gradeScale: { max: 100, step: 5 },
			phrases: []
		}
	]
};

test('requires a positive finite assignment maximum before rubric editing can be saved', () => {
	expect(rubricExerciseMaximumValid(10)).toBe(true);
	expect(rubricExerciseMaximumValid(null)).toBe(false);
	expect(rubricExerciseMaximumValid(0)).toBe(false);
	expect(rubricExerciseMaximumValid(-1)).toBe(false);
	expect(rubricExerciseMaximumValid(Number.NaN)).toBe(false);
});

describe('rubric editor helpers', () => {
	test('filters categories across every configured language', () => {
		const multilingual = editableRubric(rubric, ['en', 'fi', 'sv']);
		multilingual.categories[0].phrases[0].text.sv = 'Tydlig karta';
		expect(matchingCategories(rubric, 'quality').map((category) => category.id)).toEqual([
			'quality'
		]);
		expect(matchingCategories(rubric, 'läpipeluu').map((category) => category.id)).toEqual([
			'requirements'
		]);
		expect(matchingCategories(matrix, 'fully').map((category) => category.id)).toEqual([
			'criterion'
		]);
		expect(matchingPhrases(rubric.categories[0], 'world').map((phrase) => phrase.id)).toEqual([
			'map'
		]);
		expect(matchingPhrases(multilingual.categories[0], 'karta').map((phrase) => phrase.id)).toEqual(
			['map']
		);
	});

	test('creates editable group fields without mutating the loaded rubric', () => {
		const editable = editableRubric(rubric, ['en', 'fi', 'sv']);
		expect(editable.categories[0].phrases[1].group).toEqual({
			en: '',
			fi: '',
			sv: ''
		});
		expect(editable.categories[0].title.sv).toBe('');
		expect(rubric.categories[0].phrases[1].group).toBeNull();
	});

	test('narrows a loaded rubric to the course languages when other translations are dropped', () => {
		const localized = editableRubric(rubric, ['sv', 'fi'], false);

		expect(localized.categories[0].title).toEqual({
			sv: '',
			fi: 'Vaatimukset'
		});
		expect(localized.categories[0].phrases[0].text).toEqual({
			sv: '',
			fi: 'Selkeä kartta'
		});
		expect(localized.categories[0].phrases[1].group).toEqual({
			sv: '',
			fi: ''
		});
	});

	test('keeps the typed matrix shape editable', () => {
		const editable = editableRubric(matrix, ['en']);

		expect(editable.columns).toEqual(matrix.columns);
		expect(editable.categories[0].levels).toEqual(matrix.categories[0].levels);
	});

	test('normalizes optional values and fingerprints semantic changes', () => {
		const editable = editableRubric(rubric);
		const baseline = rubricFingerprint(editable);
		expect(normalizedRubric(editable).title).toBe('Example');
		expect(normalizedRubric(editable).categories[0].phrases[1].group).toBeNull();
		editable.categories[0].phrases[0].text.en = 'A clearer map';
		expect(rubricFingerprint(editable)).not.toBe(baseline);
	});

	test('normalizes every backend point field to a whole number', () => {
		const editable = editableRubric(rubric);
		editable.categories[0].maxPoints = 5.6;
		editable.categories[0].phrases[0].points = -2.6;

		const normalized = normalizedRubric(editable);

		const normalizedScale = normalizedRubric({
			...scale,
			categories: scaleWith({ max: 7.6, step: 1.6 })
		});

		expect(normalized.categories[0].maxPoints).toBe(6);
		expect(normalized.categories[0].phrases[0].points).toBe(-3);
		expect(normalizedScale.categories[0].gradeScale).toEqual({
			max: 8,
			step: 2
		});
	});

	test('keeps an out-of-range column fraction visible instead of coercing it away', () => {
		const editable = {
			...matrix,
			columns: [
				{ id: 'developing', title: { en: 'Developing' }, fraction: 49.6 },
				{ id: 'meets', title: { en: ' Meets ' }, fraction: 140 }
			]
		};

		expect(normalizedRubric(editable).columns).toEqual([
			{ id: 'developing', title: { en: 'Developing' }, fraction: 50 },
			{ id: 'meets', title: { en: 'Meets' }, fraction: 140 }
		]);

		const validation = rubricEditorValidation(editable);
		expect(validation.valid).toBe(false);
		expect([...validation.columnFractions]).toEqual(['meets']);
		expect(rubricFingerprint(editable)).not.toBe(rubricFingerprint(matrix));
	});

	test('emits only the fields the rubric type defines', () => {
		const points = normalizedRubric({
			...rubric,
			outputMaxPoints: 30,
			columns: matrix.columns
		});
		expect(points.outputMaxPoints).toBeUndefined();
		expect(points.columns).toBeUndefined();
		expect(points.categories[0].levels).toBeUndefined();
		expect(points.categories[0].gradeScale).toBeUndefined();

		const normalizedScale = normalizedRubric({
			...scale,
			categories: [{ ...scale.categories[0], maxPoints: 12 }]
		});
		expect(normalizedScale.outputMaxPoints).toBe(20);
		expect(normalizedScale.categories[0].maxPoints).toBe(0);

		const normalizedMatrix = normalizedRubric(matrix);
		expect(normalizedMatrix.categories[0].levels).toHaveLength(2);
		expect(normalizedMatrix.categories[0].gradeScale).toBeUndefined();
	});

	test('keeps phrase points off the types that must not carry them', () => {
		const scored = { ...rubric.categories[0].phrases[1], points: -3 };
		const converted = normalizedRubric({
			...matrix,
			categories: [{ ...matrix.categories[0], phrases: [scored] }]
		});

		expect(converted.categories[0].phrases[0].points).toBeNull();
		expect(normalizedRubric(rubric).categories[0].phrases[1].points).toBe(0);
	});

	test('reports a grade-scale step outside its maximum instead of clamping it', () => {
		const editable = {
			...scale,
			categories: scaleWith({ max: 2.2, step: 9.8 })
		};

		expect(normalizedRubric(editable).categories[0].gradeScale).toEqual({
			max: 2,
			step: 10
		});
		expect(rubricEditorValidation(editable).gradeScales).toEqual(new Set(['holistic']));
	});

	test('keeps a cleared grade-scale maximum on a scale rubric and blocks saving', () => {
		const editable = { ...scale, categories: scaleWith({ max: 0, step: 1 }) };

		const validation = rubricEditorValidation(editable);

		expect(validation.valid).toBe(false);
		expect(validation.gradeScales).toEqual(new Set(['holistic']));
		expect(normalizedRubric(editable).categories[0].gradeScale).toEqual({
			max: 0,
			step: 1
		});
	});

	test('keeps a cleared output maximum on a scale rubric and blocks saving', () => {
		const editable = { ...scale, outputMaxPoints: null };

		const validation = rubricEditorValidation(editable);

		expect(validation.valid).toBe(false);
		expect(validation.outputMaxPoints).toBe(true);
		expect(normalizedRubric(editable).outputMaxPoints).toBe(0);
	});

	test('bounds a grade scale the way the backend does', () => {
		expect(gradeScaleErrors({ max: 5, step: 5 })).toEqual({
			max: false,
			step: false
		});
		expect(gradeScaleErrors({ max: 0, step: 1 })).toEqual({
			max: true,
			step: false
		});
		expect(gradeScaleErrors({ max: 5, step: 0 })).toEqual({
			max: false,
			step: true
		});
		expect(gradeScaleErrors({ max: 5, step: 6 })).toEqual({
			max: false,
			step: true
		});
	});

	test('moves items without changing the input array and ignores invalid moves', () => {
		const values = ['one', 'two', 'three'];
		expect(moveItem(values, 1, -1)).toEqual(['two', 'one', 'three']);
		expect(values).toEqual(['one', 'two', 'three']);
		expect(moveItem(values, 0, -1)).toBe(values);
	});

	test('accepts a complete rubric of every type', () => {
		expect(rubricEditorValidation(editableRubric(rubric)).valid).toBe(true);
		expect(rubricEditorValidation(matrix).valid).toBe(true);
		expect(rubricEditorValidation(scale).valid).toBe(true);
	});

	test('reports the editable fields that prevent saving', () => {
		const invalid = editableRubric(rubric);
		invalid.title = ' ';
		invalid.categories[0].title = { en: ' ' };
		invalid.categories[0].phrases[0].text = { en: '' };

		const validation = rubricEditorValidation(invalid);

		expect(validation.valid).toBe(false);
		expect(validation.titleMissing).toBe(true);
		expect(validation.categoryTitles).toEqual(new Set(['requirements']));
		expect(validation.phraseTexts).toEqual(new Set(['map']));
	});

	test('requires at least one category', () => {
		const validation = rubricEditorValidation({
			title: 'Empty',
			type: 'points',
			aggregation: 'sum',
			categories: []
		});

		expect(validation.valid).toBe(false);
		expect(validation.categoryMissing).toBe(true);
	});

	test('bounds category max points per rubric type', () => {
		const category = rubric.categories[0];
		expect(categoryMaxPointsInvalid(rubric, { ...category, maxPoints: 0 })).toBe(true);
		expect(categoryMaxPointsInvalid(rubric, { ...category, maxPoints: 1 })).toBe(false);
		expect(
			categoryMaxPointsInvalid(rubric, {
				...category,
				maxPoints: MAX_GRADING_POINTS
			})
		).toBe(false);
		expect(
			categoryMaxPointsInvalid(rubric, {
				...category,
				maxPoints: MAX_GRADING_POINTS + 1
			})
		).toBe(true);
		expect(categoryMaxPointsInvalid(scale, { ...category, maxPoints: 0 })).toBe(false);
		expect(categoryMaxPointsInvalid(scale, { ...category, maxPoints: 5 })).toBe(true);

		const invalid = editableRubric(rubric);
		invalid.categories[1].maxPoints = 0;

		const validation = rubricEditorValidation(invalid);

		expect(validation.valid).toBe(false);
		expect(validation.maxPoints).toEqual(new Set(['quality']));
	});

	test('bounds an averaged output maximum and rejects one on summed rubrics', () => {
		expect(outputMaxPointsInvalid({ ...scale, outputMaxPoints: 0 })).toBe(true);
		expect(outputMaxPointsInvalid({ ...scale, outputMaxPoints: 1 })).toBe(false);
		expect(outputMaxPointsInvalid({ ...scale, outputMaxPoints: MAX_GRADING_POINTS })).toBe(false);
		expect(outputMaxPointsInvalid({ ...scale, outputMaxPoints: MAX_GRADING_POINTS + 1 })).toBe(
			true
		);
		expect(outputMaxPointsInvalid({ ...rubric, outputMaxPoints: MAX_GRADING_POINTS + 1 })).toBe(
			true
		);

		const validation = rubricEditorValidation({
			...scale,
			outputMaxPoints: MAX_GRADING_POINTS + 1
		});

		expect(validation.valid).toBe(false);
		expect(validation.outputMaxPoints).toBe(true);
	});

	test('bounds a column fraction like the rubric schema', () => {
		expect(columnFractionInvalid({ id: 'a', title: { en: 'A' }, fraction: 0 })).toBe(false);
		expect(columnFractionInvalid({ id: 'a', title: { en: 'A' }, fraction: 100 })).toBe(false);
		expect(columnFractionInvalid({ id: 'a', title: { en: 'A' }, fraction: 101 })).toBe(true);
		expect(columnFractionInvalid({ id: 'a', title: { en: 'A' }, fraction: -1 })).toBe(true);

		const validation = rubricEditorValidation({
			...matrix,
			columns: [matrix.columns![0], { ...matrix.columns![1], fraction: 101 }]
		});

		expect(validation.valid).toBe(false);
		expect(validation.columnFractions).toEqual(new Set(['meets']));
	});

	test('bounds phrase points like the rubric schema', () => {
		expect(phrasePointsInvalid(null)).toBe(false);
		expect(phrasePointsInvalid(-MAX_GRADING_POINTS)).toBe(false);
		expect(phrasePointsInvalid(MAX_GRADING_POINTS)).toBe(false);
		expect(phrasePointsInvalid(MAX_GRADING_POINTS + 1)).toBe(true);
		expect(phrasePointsInvalid(-MAX_GRADING_POINTS - 1)).toBe(true);

		const invalid = editableRubric(rubric);
		invalid.categories[0].phrases[1].points = MAX_GRADING_POINTS + 1;

		const validation = rubricEditorValidation(invalid);

		expect(validation.valid).toBe(false);
		expect(validation.phrasePoints).toEqual(new Set(['walkthrough']));
	});

	test('flags a matrix whose criteria do not cover every column', () => {
		const missingCell = {
			...matrix,
			categories: [{ ...matrix.categories[0], levels: [matrix.categories[0].levels![0]] }]
		};

		expect(rubricEditorValidation(missingCell).matrixShape).toBe(true);
		expect(rubricEditorValidation(missingCell).valid).toBe(false);
		expect(rubricEditorValidation({ ...matrix, columns: [] }).matrixShape).toBe(true);
		expect(rubricEditorValidation(matrix).matrixShape).toBe(false);
		expect(rubricEditorValidation({ ...rubric, columns: [] }).matrixShape).toBe(false);
	});

	test('warns only while no matrix column awards a full criterion maximum', () => {
		expect(noFullColumn(matrix)).toBe(false);
		expect(
			noFullColumn({
				...matrix,
				columns: matrix.columns!.map((column) => ({ ...column, fraction: 80 }))
			})
		).toBe(true);
		expect(noFullColumn(rubric)).toBe(false);
	});

	test('lists the languages a required rubric text is still missing', () => {
		const languages = ['en', 'fi', 'sv'];

		expect(missingLanguages(editableRubric(rubric, languages), languages)).toEqual(new Set(['sv']));
		expect(missingLanguages(editableRubric(rubric, ['en', 'fi']), ['en', 'fi'])).toEqual(new Set());
		expect(missingLanguages(matrix, ['en', 'fi'])).toEqual(new Set(['fi']));
	});

	test('blocks saving when the normalized rubric exceeds a backend storage budget', () => {
		const invalid = editableRubric(rubric);
		invalid.categories = Array.from({ length: RUBRIC_LIMITS.categories + 1 }, (_, index) => ({
			...structuredClone(rubric.categories[0]),
			id: `C${String(index).padStart(11, '0')}`
		}));

		const validation = rubricEditorValidation(invalid);

		expect(validation.valid).toBe(false);
		expect(validation.limitViolations).toContain('categories');
	});
});

function scaleWith(gradeScale: { max: number; step: number }) {
	return [{ ...scale.categories[0], gradeScale }];
}
