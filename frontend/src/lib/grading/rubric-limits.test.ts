import { describe, expect, it } from 'vitest';
import type { Rubric, RubricPhrase } from '$lib/grading/rubric-model';
import {
	encodedRubric,
	RUBRIC_LIMITS,
	rubricEncodedBytes,
	rubricLimitViolations
} from './rubric-limits';

type Encoded = Record<string, unknown>;

function phrase(index: number, text = 'Feedback'): RubricPhrase {
	return {
		id: `P${String(index).padStart(11, '0')}`,
		points: null,
		text: { en: text },
		tone: 'note',
		group: null
	};
}

function rubric(phrases: RubricPhrase[] = []): Rubric {
	return {
		title: 'Assessment',
		type: 'points',
		aggregation: 'sum',
		columns: [],
		categories: [
			{
				id: 'Category0001',
				title: { en: 'Quality' },
				maxPoints: 5,
				gradeScale: null,
				levels: [],
				phrases
			}
		]
	};
}

describe('rubric storage budgets', () => {
	it('counts the backend canonical encoding instead of editor-only defaults', () => {
		const value = rubric();
		const canonical = {
			title: 'Assessment',
			type: 'points',
			aggregation: 'sum',
			categories: [{ id: 'Category0001', title: { en: 'Quality' }, maxPoints: 5 }]
		};

		expect(rubricEncodedBytes(value)).toBe(
			new TextEncoder().encode(JSON.stringify(canonical)).byteLength
		);
		expect(rubricLimitViolations(value)).toEqual(new Set());
	});

	it('reports structural and per-localization ceilings', () => {
		const value = rubric();
		value.categories = Array.from({ length: RUBRIC_LIMITS.categories + 1 }, (_, index) => ({
			...value.categories[0],
			id: `C${String(index).padStart(11, '0')}`
		}));
		value.categories[0].title = Object.fromEntries(
			Array.from({ length: RUBRIC_LIMITS.localizedVariants + 1 }, (_, index) => [
				`l${index}`,
				index === 0 ? 'x'.repeat(RUBRIC_LIMITS.localizedValueChars + 1) : 'Title'
			])
		);

		const violations = rubricLimitViolations(value);
		expect(violations).toContain('categories');
		expect(violations).toContain('localized-variants');
		expect(violations).toContain('localized-value-chars');
	});

	it('distinguishes aggregate text and UTF-8 byte ceilings', () => {
		const textHeavy = rubric(
			Array.from({ length: 32 }, (_, index) =>
				phrase(index, 'x'.repeat(RUBRIC_LIMITS.localizedValueChars))
			)
		);
		expect(rubricLimitViolations(textHeavy)).toContain('text-chars');

		const byteHeavy = rubric(
			Array.from({ length: 22 }, (_, index) =>
				phrase(index, '界'.repeat(RUBRIC_LIMITS.localizedValueChars))
			)
		);
		const violations = rubricLimitViolations(byteHeavy);
		expect(violations).toContain('bytes');
		expect(violations).not.toContain('text-chars');
	});
});

describe('encodedRubric', () => {
	it('includes columns, levels, and a nonzero category maxPoints for a matrix rubric', () => {
		const matrix: Rubric = {
			title: 'Matrix',
			type: 'matrix',
			aggregation: 'sum',
			columns: [{ id: 'quality', title: { en: 'Quality' }, fraction: 100 }],
			categories: [
				{
					id: 'Category0001',
					title: { en: 'Quality' },
					maxPoints: 10,
					gradeScale: null,
					levels: [{ id: 'Level0000001', columnId: 'quality', descriptor: { en: 'Complete' } }],
					phrases: []
				}
			]
		};

		const encoded = encodedRubric(matrix) as Encoded;
		expect(encoded.columns).toEqual(matrix.columns);
		expect(encoded).not.toHaveProperty('outputMaxPoints');

		const category = (encoded.categories as Encoded[])[0];
		expect(category.maxPoints).toBe(10);
		expect(category.levels).toEqual(matrix.categories[0].levels);
		expect(category).not.toHaveProperty('gradeScale');
	});

	it('includes outputMaxPoints and a category gradeScale, and omits a zero maxPoints, for a scale rubric', () => {
		const scale: Rubric = {
			title: 'Scale',
			type: 'scale',
			aggregation: 'average',
			outputMaxPoints: 7,
			columns: [],
			categories: [
				{
					id: 'Category0001',
					title: { en: 'Quality' },
					maxPoints: 0,
					gradeScale: { max: 5, step: 1 },
					levels: [],
					phrases: []
				}
			]
		};

		const encoded = encodedRubric(scale) as Encoded;
		expect(encoded.outputMaxPoints).toBe(7);
		expect(encoded).not.toHaveProperty('columns');

		const category = (encoded.categories as Encoded[])[0];
		expect(category.gradeScale).toEqual({ max: 5, step: 1 });
		expect(category).not.toHaveProperty('maxPoints');
		expect(category).not.toHaveProperty('levels');
	});

	it('includes a non-null phrase points, a non-default tone, and a group; omits their defaults', () => {
		const points: Rubric = {
			title: 'Points',
			type: 'points',
			aggregation: 'sum',
			columns: [],
			categories: [
				{
					id: 'Category0001',
					title: { en: 'Quality' },
					maxPoints: 5,
					gradeScale: null,
					levels: [],
					phrases: [
						{
							id: 'Phrase000001',
							points: 3,
							text: { en: 'Good' },
							tone: 'good',
							group: { en: 'Style' }
						},
						{ id: 'Phrase000002', points: null, text: { en: 'Neutral' }, tone: 'note', group: null }
					]
				}
			]
		};

		const encoded = encodedRubric(points) as Encoded;
		const category = (encoded.categories as Encoded[])[0];
		const [decorated, plain] = category.phrases as Encoded[];

		expect(decorated.points).toBe(3);
		expect(decorated.tone).toBe('good');
		expect(decorated.group).toEqual({ en: 'Style' });

		expect(plain).not.toHaveProperty('points');
		expect(plain).not.toHaveProperty('tone');
		expect(plain).not.toHaveProperty('group');
	});
});
