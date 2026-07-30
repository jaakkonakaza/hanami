import { describe, expect, it } from 'vitest';
import { newAnnotation } from '$lib/annotations/annotations';
import type { Rubric } from '$lib/grading/rubric-model';
import { buildSteps, categoryDone, clampStep, gradeTotalMax } from './steps';

const twoStepRubric = (): Rubric => ({
	title: 'Text adventure',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Basic requirements', fi: 'Perusvaatimukset' },
			maxPoints: 200,
			phrases: [],
			gradeScale: null
		},
		{
			id: 'Category0002',
			title: { en: 'Code quality', fi: 'Koodin laatu' },
			maxPoints: 10,
			phrases: [{ id: 'Phrase000001', points: -2, text: { en: 'Naming', fi: 'Nimeäminen' } }]
		}
	]
});

const scaleRubric = (): Rubric => ({
	title: 'Text adventure (scale)',
	type: 'scale',
	aggregation: 'average',
	outputMaxPoints: 200,
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Basic requirements', fi: 'Perusvaatimukset' },
			maxPoints: 0,
			phrases: [],
			gradeScale: { max: 200, step: 10 }
		}
	]
});

const pointsRubric = (): Rubric => ({
	title: 'Text adventure (points)',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'Category0002',
			title: { en: 'Code quality', fi: 'Koodin laatu' },
			maxPoints: 10,
			phrases: [{ id: 'Phrase000001', points: -2, text: { en: 'Naming', fi: 'Nimeäminen' } }],
			gradeScale: null
		}
	]
});

const selection = (
	items: { phraseId: string | null; content?: string }[] = [],
	pointsOverride: number | null = null
) => ({
	items: items.map((item, i) => ({
		id: `i${i}`,
		phraseId: item.phraseId,
		tone: 'note' as const,
		content: item.content ?? 'x'
	})),
	pointsOverride,
	comment: '',
	grade: null as number | null
});

describe('buildSteps', () => {
	it('produces one step per category plus a trailing Finalize', () => {
		const steps = buildSteps(twoStepRubric());
		expect(steps).toHaveLength(3);
		expect(steps[0]).toMatchObject({ kind: 'category', index: 0 });
		expect(steps[1]).toMatchObject({ kind: 'category', index: 1 });
		expect(steps[2]).toEqual({ kind: 'finalize', index: 2 });
		expect(steps[0].kind === 'category' && steps[0].category.id).toBe('Category0001');
	});
});

describe('categoryDone', () => {
	const scale = scaleRubric();
	const points = pointsRubric();
	const [graded] = scale.categories;
	const [pointsMode] = points.categories;

	it('is false without a selection', () => {
		expect(categoryDone(scale, graded, undefined)).toBe(false);
		expect(categoryDone(points, pointsMode, undefined)).toBe(false);
	});

	it('grade-scale categories are done once a grade is picked, including 0', () => {
		const withItem = { ...selection([{ phraseId: 'Phrase000001' }]), comment: 'x' };
		expect(categoryDone(scale, graded, withItem)).toBe(false);
		expect(categoryDone(scale, graded, { ...withItem, grade: 0 })).toBe(true);
		expect(categoryDone(scale, graded, { ...withItem, grade: 150 })).toBe(true);
	});

	it('points-mode categories are done when reviewed or given substantive feedback', () => {
		expect(categoryDone(points, pointsMode, selection())).toBe(false);
		expect(categoryDone(points, pointsMode, { ...selection(), reviewed: true })).toBe(true);
		expect(categoryDone(points, pointsMode, selection([], 7))).toBe(true);
		expect(categoryDone(points, pointsMode, selection([{ phraseId: 'Phrase000001' }]))).toBe(true);
		expect(categoryDone(points, pointsMode, selection([{ phraseId: null }]))).toBe(true);
		expect(
			categoryDone(points, pointsMode, selection([{ phraseId: null, content: '<p></p>' }]))
		).toBe(false);
		expect(
			categoryDone(points, pointsMode, { ...selection(), comment: 'Reviewed in detail' })
		).toBe(true);
		expect(categoryDone(points, pointsMode, { ...selection(), comment: '<p></p>' })).toBe(false);
	});

	it('an annotation filed under the category completes a points-mode category', () => {
		const annotations = {
			'1/pack/a.py': [
				newAnnotation(
					{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 6 },
					{
						id: 'Annotation01',
						contentHtml: '<p>x</p>',
						categoryId: 'Category0002',
						phraseId: 'Phrase000001'
					}
				)
			]
		};
		expect(categoryDone(points, pointsMode, selection(), annotations)).toBe(true);
		expect(categoryDone(scale, graded, selection(), annotations)).toBe(false);
	});
});

describe('gradeTotalMax', () => {
	it('returns the output maximum for a scale rubric', () => {
		expect(gradeTotalMax(scaleRubric())).toBe(200);
	});

	it('sums category maxima for a points rubric', () => {
		expect(gradeTotalMax(twoStepRubric())).toBe(210);
	});
});

describe('clampStep', () => {
	it('clamps ?step= to a valid index and defaults to 0', () => {
		expect(clampStep(null, 3)).toBe(0);
		expect(clampStep('x', 3)).toBe(0);
		expect(clampStep('-2', 3)).toBe(0);
		expect(clampStep('1', 3)).toBe(1);
		expect(clampStep('99', 3)).toBe(2);
	});
});
