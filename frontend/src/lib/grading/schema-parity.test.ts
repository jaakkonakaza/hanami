import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { assessmentDraftSchema, assessmentRowSchema } from './assessment-schema';
import { RUBRIC_LIMITS } from './rubric-limits';
import { rubricSchema } from './rubric-schema';

const categoryId = 'Category0001';

const category = (maxPoints: number) => ({
	id: categoryId,
	title: { en: 'Quality' },
	maxPoints,
	gradeScale: null,
	levels: [],
	phrases: []
});

const rubric = (maxPoints: number) => ({
	title: 'Review',
	type: 'points' as const,
	aggregation: 'sum' as const,
	columns: [],
	categories: [category(maxPoints)]
});

const assessment = (selection: Record<string, unknown>) => ({
	submissionId: 1,
	selections: {
		[categoryId]: {
			items: [],
			pointsOverride: null,
			comment: '',
			...selection
		}
	},
	fileAnnotations: {},
	sourceExcerpts: {},
	generalFeedback: '',
	staffNotes: ''
});

const draftAnnotation = (overrides: Record<string, unknown> = {}) => ({
	id: 'Annotation01',
	region: { startLine: 2, startColumn: 3 },
	markdown: 'Feedback',
	tone: 'note',
	staffOnly: false,
	...overrides
});

const withAnnotation = (annotation: unknown) => ({
	...assessment({}),
	fileAnnotations: { '1/module/file.py@2:3': [annotation] }
});

const accepts = <TSchema extends v.GenericSchema>(schema: TSchema, value: unknown) =>
	v.safeParse(schema, value).success;

// Every case here mirrors a rule the Kotlin validators enforce (Rubric.validate and
// Assessment.validatedFor). A frontend schema that drifts from them lets the editor build a
// payload the backend refuses.
describe('rubric and assessment schema parity with the backend', () => {
	it('bounds the rubric total at the backend maximum', () => {
		expect(accepts(rubricSchema, rubric(MAX_GRADING_POINTS))).toBe(true);
		expect(accepts(rubricSchema, rubric(MAX_GRADING_POINTS + 1))).toBe(false);
	});

	// Each category's maxPoints already sits within its own field bound here; only their sum
	// crosses MAX_GRADING_POINTS, so this exercises the summed-total ceiling itself rather than
	// the per-field bound a single oversized category would trip instead. A scale rubric can never
	// reach this check: its total *is* outputMaxPoints, which the per-type bound already clamps to
	// 1..MAX_GRADING_POINTS before the ceiling check runs (see "requires an output maximum" below).
	it('bounds the summed category total, not just a single category maxPoints', () => {
		const half = MAX_GRADING_POINTS / 2;
		const twoCategories = (maxPointsEach: number) => ({
			title: 'Review',
			type: 'points' as const,
			aggregation: 'sum' as const,
			columns: [],
			categories: [
				{ ...category(maxPointsEach), id: 'Category0001' },
				{ ...category(maxPointsEach), id: 'Category0002' }
			]
		});

		expect(accepts(rubricSchema, twoCategories(half))).toBe(true);
		expect(accepts(rubricSchema, twoCategories(half + 1))).toBe(false);
	});

	it('bounds a category grade-scale maximum at the backend maximum', () => {
		const scaled = {
			...rubric(0),
			type: 'scale' as const,
			aggregation: 'average' as const,
			outputMaxPoints: 5,
			categories: [{ ...category(0), gradeScale: { max: MAX_GRADING_POINTS + 1, step: 1 } }]
		};

		expect(accepts(rubricSchema, scaled)).toBe(false);
	});

	it('bounds the averaged output maximum at the backend maximum', () => {
		const averaged = (outputMaxPoints: number) => ({
			...rubric(0),
			type: 'scale' as const,
			aggregation: 'average' as const,
			categories: [{ ...category(0), gradeScale: { max: 5, step: 1 } }],
			outputMaxPoints
		});

		expect(accepts(rubricSchema, averaged(MAX_GRADING_POINTS))).toBe(true);
		expect(accepts(rubricSchema, averaged(MAX_GRADING_POINTS + 1))).toBe(false);
	});

	it('requires a positive grade-scale maximum with a step inside it', () => {
		const scaled = (gradeScale: { max: number; step: number }) => ({
			...rubric(0),
			type: 'scale' as const,
			aggregation: 'average' as const,
			outputMaxPoints: 5,
			categories: [{ ...category(0), gradeScale }]
		});

		expect(accepts(rubricSchema, scaled({ max: 5, step: 5 }))).toBe(true);
		expect(accepts(rubricSchema, scaled({ max: 0, step: 1 }))).toBe(false);
		expect(accepts(rubricSchema, scaled({ max: 5, step: 0 }))).toBe(false);
		expect(accepts(rubricSchema, scaled({ max: 5, step: 6 }))).toBe(false);
	});

	it('bounds phrase points at the backend maximum in both directions', () => {
		const phrased = (points: number) => ({
			...rubric(1),
			categories: [
				{
					...category(1),
					phrases: [{ id: 'Phrase000001', points, text: { en: 'Missing tests' } }]
				}
			]
		});

		expect(accepts(rubricSchema, phrased(-MAX_GRADING_POINTS))).toBe(true);
		expect(accepts(rubricSchema, phrased(MAX_GRADING_POINTS))).toBe(true);
		expect(accepts(rubricSchema, phrased(-MAX_GRADING_POINTS - 1))).toBe(false);
		expect(accepts(rubricSchema, phrased(MAX_GRADING_POINTS + 1))).toBe(false);
	});

	it('bounds every rubric matrix integer before it crosses the JSON boundary', () => {
		const matrix = {
			title: 'Review',
			type: 'matrix' as const,
			aggregation: 'sum' as const,
			columns: [{ id: 'quality', title: { en: 'Quality' }, fraction: 100 }],
			categories: [
				{
					...category(MAX_GRADING_POINTS),
					levels: [{ id: 'Level0000001', columnId: 'quality', descriptor: { en: 'Complete' } }]
				}
			]
		};

		expect(accepts(rubricSchema, matrix)).toBe(true);
		expect(
			accepts(rubricSchema, {
				...matrix,
				categories: [{ ...matrix.categories[0], maxPoints: MAX_GRADING_POINTS + 1 }]
			})
		).toBe(false);
		expect(
			accepts(rubricSchema, {
				...matrix,
				columns: [{ ...matrix.columns[0], fraction: 101 }]
			})
		).toBe(false);
	});

	it('enforces the backend rubric text and localization budgets', () => {
		expect(
			accepts(rubricSchema, {
				...rubric(1),
				title: 'x'.repeat(RUBRIC_LIMITS.titleChars + 1)
			})
		).toBe(false);
		expect(
			accepts(rubricSchema, {
				...rubric(1),
				categories: [
					{
						...category(1),
						title: { en: 'x'.repeat(RUBRIC_LIMITS.localizedValueChars + 1) }
					}
				]
			})
		).toBe(false);
	});

	// Each fixture below is a valid rubric of the named type with exactly one thing broken, so a
	// failure pins the rule under test rather than an unrelated violation already baked into the
	// fixture. If any `rubric.type !== 'x' || ...` guard in rubric-schema.ts were dropped or
	// inverted, its row here would start passing.
	describe('rejects a rubric that breaks exactly one type-conditional rule', () => {
		const validMatrix = () => ({
			title: 'Matrix',
			type: 'matrix' as const,
			aggregation: 'sum' as const,
			columns: [{ id: 'quality', title: { en: 'Quality' }, fraction: 100 }],
			categories: [
				{
					...category(10),
					levels: [{ id: 'Level0000001', columnId: 'quality', descriptor: { en: 'Complete' } }]
				}
			]
		});
		const validPoints = () => rubric(10);
		const validScale = () => ({
			title: 'Scale',
			type: 'scale' as const,
			aggregation: 'average' as const,
			outputMaxPoints: 5,
			columns: [],
			categories: [{ ...category(0), gradeScale: { max: 5, step: 1 } }]
		});

		it.each([
			['matrix', validMatrix],
			['points', validPoints],
			['scale', validScale]
		])('accepts a valid %s rubric baseline', (_, build) => {
			expect(accepts(rubricSchema, build())).toBe(true);
		});

		const cases: Array<[string, () => unknown]> = [
			[
				'matrix rubrics must not define an output maximum',
				() => ({ ...validMatrix(), outputMaxPoints: 5 })
			],
			[
				'matrix rubrics require columns',
				() => {
					const base = validMatrix();
					return { ...base, columns: [], categories: [{ ...base.categories[0], levels: [] }] };
				}
			],
			[
				'matrix categories must not define a gradeScale',
				() => {
					const base = validMatrix();
					return {
						...base,
						categories: [{ ...base.categories[0], gradeScale: { max: 5, step: 1 } }]
					};
				}
			],
			[
				'matrix categories need exactly one level for every column (wrong count)',
				() => {
					const base = validMatrix();
					return { ...base, categories: [{ ...base.categories[0], levels: [] }] };
				}
			],
			[
				'matrix categories need exactly one level for every column (wrong columnId)',
				() => {
					const base = validMatrix();
					return {
						...base,
						categories: [
							{
								...base.categories[0],
								levels: [{ ...base.categories[0].levels[0], columnId: 'bogus' }]
							}
						]
					};
				}
			],
			[
				'points rubrics must not define columns',
				() => ({
					...validPoints(),
					columns: [{ id: 'quality', title: { en: 'Quality' }, fraction: 100 }]
				})
			],
			[
				'scale rubrics must not define columns',
				() => ({
					...validScale(),
					columns: [{ id: 'quality', title: { en: 'Quality' }, fraction: 100 }]
				})
			],
			[
				'points categories must not define achievement levels',
				() => {
					const base = validPoints();
					return {
						...base,
						categories: [
							{
								...base.categories[0],
								levels: [
									{ id: 'Level0000001', columnId: 'quality', descriptor: { en: 'Complete' } }
								]
							}
						]
					};
				}
			],
			[
				'scale categories must not define achievement levels',
				() => {
					const base = validScale();
					return {
						...base,
						categories: [
							{
								...base.categories[0],
								levels: [
									{ id: 'Level0000001', columnId: 'quality', descriptor: { en: 'Complete' } }
								]
							}
						]
					};
				}
			],
			[
				'points categories must not define a gradeScale',
				() => {
					const base = validPoints();
					return {
						...base,
						categories: [{ ...base.categories[0], gradeScale: { max: 5, step: 1 } }]
					};
				}
			],
			[
				'points rubrics must not define an output maximum',
				() => ({ ...validPoints(), outputMaxPoints: 5 })
			],
			[
				'scale categories require a gradeScale',
				() => {
					const base = validScale();
					return { ...base, categories: [{ ...base.categories[0], gradeScale: null }] };
				}
			],
			[
				'scale categories must not define maxPoints',
				() => {
					const base = validScale();
					return { ...base, categories: [{ ...base.categories[0], maxPoints: 5 }] };
				}
			],
			[
				'scale rubrics require an output maximum',
				() => ({ ...validScale(), outputMaxPoints: null })
			],
			[
				'phrase points require a points rubric',
				() => {
					const base = validMatrix();
					return {
						...base,
						categories: [
							{
								...base.categories[0],
								phrases: [{ id: 'Phrase000001', points: 5, text: { en: 'Missing tests' } }]
							}
						]
					};
				}
			]
		];

		it.each(cases)('rejects: %s', (_, build) => {
			expect(accepts(rubricSchema, build())).toBe(false);
		});
	});

	it('rejects a selection carrying both a grade and an achievement level', () => {
		expect(accepts(assessmentDraftSchema, assessment({ grade: 3 }))).toBe(true);
		expect(accepts(assessmentDraftSchema, assessment({ ratingId: 'Level0000001' }))).toBe(true);
		expect(accepts(assessmentDraftSchema, assessment({ ratingId: 'handwritten-level' }))).toBe(
			false
		);
		expect(accepts(assessmentDraftSchema, assessment({ grade: 3, ratingId: 'Level0000001' }))).toBe(
			false
		);
	});

	it('bounds assessment scoring integers at the rubric-wide maximum', () => {
		expect(accepts(assessmentDraftSchema, assessment({ pointsOverride: MAX_GRADING_POINTS }))).toBe(
			true
		);
		expect(
			accepts(assessmentDraftSchema, assessment({ pointsOverride: MAX_GRADING_POINTS + 1 }))
		).toBe(false);
		expect(accepts(assessmentDraftSchema, assessment({ grade: -1 }))).toBe(false);
		expect(
			accepts(assessmentDraftSchema, {
				...assessment({}),
				finalGrade: MAX_GRADING_POINTS + 1
			})
		).toBe(false);
	});

	it('strips fields owned by the persistence and publication boundary', () => {
		const parsed = v.parse(assessmentDraftSchema, {
			...assessment({
				items: [
					{
						id: 'Feedback0001',
						phraseId: null,
						tone: 'note',
						content: 'Feedback',
						authorUserId: 7
					}
				],
				rating: { title: { en: 'Level' }, descriptor: {}, points: 3, maxPoints: 5 }
			}),
			memberIds: [7],
			rubricSnapshot: rubric(5),
			rubricStructureHash: 'server-owned',
			fileAnnotations: {
				'1/module/file.py@2:3': [
					draftAnnotation({
						categoryId,
						tone: 'good'
					})
				]
			}
		});

		expect(parsed).not.toHaveProperty('memberIds');
		expect(parsed).not.toHaveProperty('rubricSnapshot');
		expect(parsed).not.toHaveProperty('rubricStructureHash');
		expect(parsed.selections[categoryId]).not.toHaveProperty('rating');
		expect(parsed.selections[categoryId].items[0]).not.toHaveProperty('authorUserId');
		expect(parsed.fileAnnotations['1/module/file.py@2:3'][0]).toMatchObject({
			id: 'Annotation01',
			categoryId,
			tone: 'good'
		});
	});

	it('stores raw source excerpts separately and rejects presentation data', () => {
		const withExcerpt = {
			...withAnnotation(draftAnnotation()),
			sourceExcerpts: {
				Annotation01: {
					firstLine: 1,
					text: 'before\nreturn 1\nafter',
					sourceLanguage: 'python',
					truncatedBefore: true,
					truncatedAfter: true
				}
			}
		};
		expect(accepts(assessmentDraftSchema, withExcerpt)).toBe(true);
		expect(
			accepts(
				assessmentDraftSchema,
				withAnnotation(
					draftAnnotation({
						syntaxTokens: [{ text: 'return', color: '#000000' }]
					})
				)
			)
		).toBe(false);
		expect(
			accepts(assessmentDraftSchema, {
				...withExcerpt,
				sourceExcerpts: {
					Annotation01: {
						...withExcerpt.sourceExcerpts.Annotation01,
						tokens: []
					}
				}
			})
		).toBe(false);
		expect(
			accepts(assessmentDraftSchema, {
				...withAnnotation(draftAnnotation()),
				sourceExcerpts: { Annotation02: { firstLine: 1, text: 'orphan' } }
			})
		).toBe(false);
		expect(
			accepts(assessmentDraftSchema, {
				...withAnnotation(draftAnnotation()),
				sourceExcerpts: { Annotation01: { firstLine: 3, text: 'wrong line' } }
			})
		).toBe(false);
	});

	it('accepts only the native client-owned annotation fields in assessment drafts', () => {
		expect(accepts(assessmentDraftSchema, withAnnotation(draftAnnotation()))).toBe(true);
		expect(
			accepts(assessmentDraftSchema, withAnnotation(draftAnnotation({ authorUserId: 7 })))
		).toBe(false);
		expect(
			accepts(assessmentDraftSchema, withAnnotation(draftAnnotation({ region: { startLine: 0 } })))
		).toBe(false);
		expect(
			accepts(assessmentDraftSchema, withAnnotation(draftAnnotation({ id: 'not-a-hanami-id' })))
		).toBe(false);

		const missingRegion: Record<string, unknown> = draftAnnotation();
		delete missingRegion.region;
		expect(accepts(assessmentDraftSchema, withAnnotation(missingRegion))).toBe(false);
	});

	it('requires the canonical stored assessment fields emitted by Kotlin serialization', () => {
		const storedRow = {
			exerciseId: 8,
			studentId: 7,
			assessment: {
				rubricRevision: 3,
				rubricStructureHash: 'a'.repeat(64),
				rubricSnapshot: rubric(5),
				submissionId: 1,
				memberIds: [7],
				feedbackLanguage: 'en',
				selections: {
					[categoryId]: {
						items: [
							{
								id: 'Feedback0001',
								phraseId: null,
								tone: 'note',
								content: 'Feedback',
								authorUserId: 9
							}
						],
						pointsOverride: null,
						comment: '',
						grade: null,
						ratingId: null,
						rating: null,
						reviewed: false
					}
				},
				fileAnnotations: {},
				sourceExcerpts: {},
				generalFeedback: '',
				staffNotes: '',
				finalGrade: null
			},
			status: 'DRAFT',
			graderUserId: 9,
			sentAtMillis: null,
			sentByUserId: null,
			revision: '00000000-0000-4000-8000-000000000001'
		};

		expect(accepts(assessmentRowSchema, storedRow)).toBe(true);
		for (const field of ['rubricStructureHash', 'rubricSnapshot', 'finalGrade']) {
			const invalid = structuredClone(storedRow);
			delete (invalid.assessment as Record<string, unknown>)[field];
			expect(accepts(assessmentRowSchema, invalid)).toBe(false);
		}
		const missingReviewed = structuredClone(storedRow);
		delete (missingReviewed.assessment.selections[categoryId] as Record<string, unknown>).reviewed;
		expect(accepts(assessmentRowSchema, missingReviewed)).toBe(false);
		const missingAuthor = structuredClone(storedRow);
		delete (missingAuthor.assessment.selections[categoryId].items[0] as Record<string, unknown>)
			.authorUserId;
		expect(accepts(assessmentRowSchema, missingAuthor)).toBe(false);
		expect(
			accepts(assessmentRowSchema, {
				...storedRow,
				assessment: { ...storedRow.assessment, memberIds: [8] }
			})
		).toBe(false);
	});
});
