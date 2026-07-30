import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import {
	appliedPhraseIds,
	categoryComplete,
	categoryMax,
	categoryPoints,
	levelPoints,
	localized,
	preferredRubricLanguage,
	rubricLanguages,
	scoreRubric,
	snapGradeToScale,
	totalPoints
} from './rubric';
import { newAnnotation } from '$lib/annotations/annotations';
import type { Annotation } from '$lib/annotations/annotations';
import type { Rubric, RubricCategory } from '$lib/grading/rubric-model';
import type { CategorySelection } from '$lib/grading/rubric';

type SharedScoringCase = {
	name: string;
	rubric: Rubric;
	assessment: {
		selections?: Record<string, Partial<CategorySelection>>;
		fileAnnotations?: Record<string, Annotation[]>;
		finalGrade?: number | null;
	};
	expected: {
		total: number | null;
		unroundedTotal?: number | null;
		maxPoints: number;
		complete: boolean;
		overridden: boolean;
		categories?: { id: string; points: number | null }[];
	};
};

const sharedScoringCases = JSON.parse(
	readFileSync(
		new URL('../../../../test-fixtures/contracts/rubric-scoring-cases.json', import.meta.url),
		'utf8'
	)
) as SharedScoringCase[];

describe('shared scoring contract', () => {
	it.each(sharedScoringCases)('$name', ({ rubric, assessment, expected }) => {
		const normalizedRubric: Rubric = {
			...rubric,
			categories: rubric.categories.map((candidate) => ({
				...candidate,
				phrases: candidate.phrases ?? [],
				levels: candidate.levels ?? []
			}))
		};
		const selections = Object.fromEntries(
			Object.entries(assessment.selections ?? {}).map(([id, value]) => [
				id,
				{ items: [], pointsOverride: null, comment: '', ...value }
			])
		);
		const result = scoreRubric(
			normalizedRubric,
			selections,
			assessment.fileAnnotations ?? {},
			assessment.finalGrade ?? null
		);
		expect(result).toMatchObject({
			total: expected.total,
			maxPoints: expected.maxPoints,
			complete: expected.complete,
			overridden: expected.overridden
		});
		if (typeof expected.unroundedTotal === 'number') {
			expect(result.unroundedTotal).toBeCloseTo(expected.unroundedTotal, 10);
		} else if (expected.unroundedTotal === null) {
			expect(result.unroundedTotal).toBeNull();
		}
		const scored = new Map(result.categories.map(({ categoryId, points }) => [categoryId, points]));
		for (const expectedCategory of expected.categories ?? []) {
			expect(scored.get(expectedCategory.id)).toBe(expectedCategory.points);
		}
	});
});

const category: RubricCategory = {
	id: 'Category0001',
	title: { en: 'Basic requirements', fi: 'Perusvaatimukset' },
	maxPoints: 20,
	phrases: [
		{ id: 'Phrase000001', points: -2, text: { en: 'Missing quit', fi: 'Quit puuttuu' } },
		{ id: 'Phrase000002', points: -5, text: { en: 'Crashes', fi: 'Kaatuu' } }
	]
};

const rubric: Rubric = {
	title: 'Adventure',
	type: 'points',
	aggregation: 'sum',
	categories: [
		category,
		{ id: 'Category0002', title: { en: 'Quality', fi: 'Laatu' }, maxPoints: 10, phrases: [] }
	]
};

const selection = (phraseIds: string[], pointsOverride: number | null = null) => ({
	items: phraseIds.map((phraseId, i) => ({
		id: `i${i}`,
		phraseId,
		tone: 'note' as const,
		content: 'x'
	})),
	pointsOverride,
	comment: ''
});

const annotation = (id: string, categoryId: string | null, phraseId: string | null): Annotation =>
	newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 6 },
		{
			id: id
				.replaceAll(/[^A-Za-z0-9]/g, '')
				.padEnd(12, 'x')
				.slice(0, 12),
			contentHtml: '<p>x</p>',
			categoryId,
			phraseId
		}
	);

describe('appliedPhraseIds', () => {
	it('derives from general items and category-filed annotations, deduped', () => {
		const ids = appliedPhraseIds('Category0001', selection(['Phrase000001', 'Phrase000002']), {
			'18/Hello/a.py': [
				annotation('a1', 'Category0001', 'Phrase000002'),
				annotation('a2', 'Category0002', 'Phrase000001')
			]
		});
		expect(ids).toEqual(new Set(['Phrase000001', 'Phrase000002']));
	});

	it('ignores annotations without a phrase link', () => {
		expect(
			appliedPhraseIds('Category0001', undefined, {
				'a.py': [annotation('a1', 'Category0001', null)]
			})
		).toEqual(new Set());
	});
});

describe('categoryPoints', () => {
	it('uses the grade scale maximum for numeric-scale categories', () => {
		expect(categoryMax({ ...category, maxPoints: 0, gradeScale: { max: 200, step: 10 } })).toBe(
			200
		);
	});

	it('stays incomplete without a review or substantive interaction', () => {
		expect(categoryPoints(rubric, category, undefined)).toBe(0);
		expect(
			scoreRubric(
				{ title: 'Review', type: 'points', aggregation: 'sum', categories: [category] },
				{
					Category0001: { ...selection([]), reviewed: true }
				}
			)
		).toMatchObject({ complete: true, total: 20 });
	});

	it('treats markup-only rich text as unreviewed, like the backend', () => {
		const single: Rubric = {
			title: 'Review',
			type: 'points',
			aggregation: 'sum',
			categories: [category]
		};
		expect(
			scoreRubric(single, {
				Category0001: { ...selection([]), comment: '<p> &nbsp; </p>' }
			}).complete
		).toBe(false);
		expect(
			scoreRubric(single, {
				Category0001: {
					...selection([]),
					comment: '<span data-hanami-math="inline"></span>'
				}
			})
		).toMatchObject({ complete: true, total: 20 });
	});

	it('applies phrase deltas from items', () => {
		expect(categoryPoints(rubric, category, selection(['Phrase000001', 'Phrase000002']))).toBe(13);
	});

	it('applies phrase deltas from annotations, deduped against items', () => {
		expect(
			categoryPoints(rubric, category, selection(['Phrase000002']), {
				'a.py': [
					annotation('a1', 'Category0001', 'Phrase000002'),
					annotation('a2', 'Category0001', 'Phrase000001')
				]
			})
		).toBe(13);
	});

	it('clamps to the 0..max range', () => {
		const harsh: RubricCategory = {
			...category,
			maxPoints: 3,
			phrases: [{ id: 'p', points: -10, text: { en: 'x', fi: 'x' } }]
		};
		expect(categoryPoints(rubric, harsh, selection(['p']))).toBe(0);
	});

	it('lets an override win, clamped', () => {
		expect(categoryPoints(rubric, category, selection(['Phrase000001'], 7))).toBe(7);
		expect(categoryPoints(rubric, category, selection([], 99))).toBe(20);
	});

	it('lets a numeric grade win over everything', () => {
		expect(categoryPoints(rubric, category, { ...selection(['Phrase000001'], 7), grade: 17 })).toBe(
			17
		);
	});

	it('clamps hand-typed grades to the category scale, like the backend', () => {
		const scaled: RubricCategory = {
			...category,
			maxPoints: 0,
			gradeScale: { max: 200, step: 10 }
		};
		expect(categoryPoints(rubric, scaled, { ...selection([]), grade: -5 })).toBe(0);
		expect(categoryPoints(rubric, scaled, { ...selection([]), grade: 1800 })).toBe(200);
	});
});

describe('categoryComplete', () => {
	const matrixCategory: RubricCategory = {
		id: 'matrix',
		title: { en: 'Matrix' },
		maxPoints: 4,
		levels: [{ id: 'matrix-meets', columnId: 'meets', descriptor: { en: 'Meets' } }],
		phrases: []
	};
	const matrixRubric: Rubric = {
		title: 'Matrix',
		type: 'matrix',
		aggregation: 'sum',
		columns: [{ id: 'meets', title: { en: 'Meets' }, fraction: 100 }],
		categories: [matrixCategory]
	};
	const scaled: RubricCategory = {
		...category,
		maxPoints: 0,
		gradeScale: { max: 10, step: 1 },
		phrases: []
	};
	const scaledRubric: Rubric = {
		title: 'Scaled',
		type: 'scale',
		aggregation: 'average',
		outputMaxPoints: 10,
		categories: [scaled]
	};

	it('rejects a stale ratingId exactly when the score is null', () => {
		const stale = { ...selection([]), ratingId: 'removed-level' };
		expect(categoryComplete(matrixRubric, matrixCategory, stale)).toBe(false);
		expect(scoreRubric(matrixRubric, { matrix: stale }).total).toBeNull();
		expect(
			categoryComplete(matrixRubric, matrixCategory, { ...selection([]), ratingId: 'matrix-meets' })
		).toBe(true);
	});

	it('honors a points override for grade-scale categories, like the score', () => {
		expect(categoryComplete(scaledRubric, scaled, selection([], 7))).toBe(true);
		expect(categoryPoints(scaledRubric, scaled, selection([], 7))).toBe(7);
		expect(categoryComplete(scaledRubric, scaled, selection([]))).toBe(false);
	});
});

describe('snapGradeToScale', () => {
	const coarse = { max: 10, step: 3 };

	it('snaps onto the grid counting down from the maximum', () => {
		expect(snapGradeToScale(10, coarse)).toBe(10);
		expect(snapGradeToScale(8, coarse)).toBe(7);
		expect(snapGradeToScale(2, coarse)).toBe(1);
	});

	it('keeps zero reachable below the lowest grid value', () => {
		expect(snapGradeToScale(0, coarse)).toBe(0);
	});

	it('clamps values outside the scale', () => {
		expect(snapGradeToScale(-4, coarse)).toBe(0);
		expect(snapGradeToScale(99, coarse)).toBe(10);
	});

	it('snaps to the nearest step when the maximum divides evenly', () => {
		const wide = { max: 200, step: 10 };
		expect(snapGradeToScale(163, wide)).toBe(160);
		expect(snapGradeToScale(7, wide)).toBe(10);
		expect(snapGradeToScale(3, wide)).toBe(0);
	});
});

describe('totalPoints', () => {
	it('sums categories after each deduction category is reviewed', () => {
		expect(
			totalPoints(rubric, {
				Category0001: selection(['Phrase000001']),
				Category0002: { ...selection([]), reviewed: true }
			})
		).toBe(28);
	});

	it('lets a final grade win over the sum', () => {
		expect(totalPoints(rubric, { Category0001: selection(['Phrase000001']) }, {}, 5)).toBe(5);
	});

	it('clamps the final grade to the summed scale maxima', () => {
		expect(totalPoints(rubric, {}, {}, -5)).toBe(0);
		expect(totalPoints(rubric, {}, {}, 9999)).toBe(30);
	});

	it('normalizes unequal category scales for an equal mean', () => {
		const averaged: Rubric = {
			title: 'Competencies',
			type: 'scale',
			aggregation: 'average',
			outputMaxPoints: 100,
			categories: [
				{
					id: 'correctness',
					title: { en: 'Correctness' },
					maxPoints: 0,
					gradeScale: { max: 30, step: 1 },
					phrases: []
				},
				{
					id: 'design',
					title: { en: 'Design' },
					maxPoints: 0,
					gradeScale: { max: 20, step: 1 },
					phrases: []
				},
				{
					id: 'communication',
					title: { en: 'Communication' },
					maxPoints: 0,
					gradeScale: { max: 10, step: 1 },
					phrases: []
				}
			]
		};
		const score = scoreRubric(averaged, {
			correctness: { ...selection([]), grade: 24 },
			design: { ...selection([]), grade: 14 },
			communication: { ...selection([]), grade: 9 }
		});
		expect(score).toMatchObject({
			complete: true,
			unroundedTotal: 80,
			total: 80,
			maxPoints: 100
		});
	});

	it('keeps every criterion incomplete until each is rated', () => {
		const matrix: Rubric = {
			title: 'Matrix',
			type: 'matrix',
			aggregation: 'sum',
			columns: [{ id: 'meets', title: { en: 'Meets' }, fraction: 100 }],
			categories: [
				{
					id: 'first',
					title: { en: 'First' },
					maxPoints: 4,
					levels: [
						{ id: 'first-meets', columnId: 'meets', descriptor: { en: 'Meets the criterion' } }
					],
					phrases: []
				},
				{
					id: 'second',
					title: { en: 'Second' },
					maxPoints: 6,
					levels: [
						{ id: 'second-meets', columnId: 'meets', descriptor: { en: 'Meets the criterion' } }
					],
					phrases: []
				}
			]
		};
		expect(scoreRubric(matrix, {}).total).toBeNull();
		expect(
			scoreRubric(matrix, {
				first: { ...selection([]), ratingId: 'first-meets' },
				second: { ...selection([]), ratingId: 'second-meets' }
			}).total
		).toBe(10);
	});
});

describe('levelPoints', () => {
	const derived: Rubric = {
		title: 'Derived cell points',
		type: 'matrix',
		aggregation: 'sum',
		columns: [
			{ id: 'partial', title: { en: 'Partial' }, fraction: 33 },
			{ id: 'half', title: { en: 'Half' }, fraction: 50 }
		],
		categories: []
	};

	it('rounds the fraction of the category maximum half up', () => {
		const seven: RubricCategory = {
			id: 'seven',
			title: { en: 'Seven' },
			maxPoints: 7,
			phrases: []
		};
		const five: RubricCategory = { id: 'five', title: { en: 'Five' }, maxPoints: 5, phrases: [] };
		expect(
			levelPoints(derived, seven, {
				id: 'seven-partial',
				columnId: 'partial',
				descriptor: { en: '' }
			})
		).toBe(2);
		expect(
			levelPoints(derived, five, { id: 'five-half', columnId: 'half', descriptor: { en: '' } })
		).toBe(3);
	});
});

describe('localized', () => {
	it('picks the requested language with an en fallback', () => {
		expect(localized({ en: 'Quality', fi: 'Laatu' }, 'fi')).toBe('Laatu');
		expect(localized({ en: 'Quality', fi: '' }, 'fi')).toBe('Quality');
	});
});

describe('rubric languages', () => {
	it('exposes every authored language variant', () => {
		expect(rubricLanguages(rubric)).toEqual(['en', 'fi']);
		expect(
			rubricLanguages({
				title: 'English only',
				type: 'points',
				aggregation: 'sum',
				categories: [
					{
						id: 'one',
						title: { en: 'Title', fi: '' },
						maxPoints: 0,
						phrases: [{ id: 'p', points: null, text: { en: 'Text', fi: '' } }]
					}
				]
			})
		).toEqual(['en']);
		expect(
			rubricLanguages(
				{
					...rubric,
					categories: [
						{
							...category,
							title: { ...category.title, sv: 'Grundkrav' }
						}
					]
				},
				['sv', 'en', 'fi']
			)
		).toEqual(['sv', 'en', 'fi']);
	});

	it('defaults to the student language and falls back to the course language', () => {
		expect(preferredRubricLanguage(rubric, ['sv', 'fi'], 'en', ['en', 'fi'])).toBe('fi');
		expect(preferredRubricLanguage(rubric, ['sv'], 'fi', ['en', 'fi'])).toBe('fi');
	});
});
