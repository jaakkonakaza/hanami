import { describe, expect, it } from 'vitest';
import type { Rubric, RubricType } from '$lib/grading/rubric-model';
import { RubricEditorState } from './rubric-editor-state.svelte';
import { gradeTotalMax } from '$lib/grading/rubric';
import { skeletonRubric } from './skeletons';
import { rubricEditorValidation } from './rubric-editor';

const pointsRubric = (): Rubric => ({
	title: 'Review',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'quality',
			title: { en: 'Quality' },
			maxPoints: 5,
			gradeScale: null,
			phrases: [
				{
					id: 'clear',
					text: { en: 'Clear' },
					points: -1,
					tone: 'good',
					group: null
				}
			]
		}
	]
});

const matrixRubric = (): Rubric => ({
	title: 'Matrix',
	type: 'matrix',
	aggregation: 'sum',
	columns: [
		{ id: 'developing', title: { en: 'Developing' }, fraction: 50 },
		{ id: 'meets', title: { en: 'Meets' }, fraction: 100 }
	],
	categories: [
		{
			id: 'correctness',
			title: { en: 'Correctness' },
			maxPoints: 6,
			gradeScale: null,
			levels: [
				{
					id: 'correctness-developing',
					columnId: 'developing',
					descriptor: { en: 'Partly' }
				},
				{
					id: 'correctness-meets',
					columnId: 'meets',
					descriptor: { en: 'Fully' }
				}
			],
			phrases: []
		},
		{
			id: 'design',
			title: { en: 'Design' },
			maxPoints: 4,
			gradeScale: null,
			levels: [
				{
					id: 'design-developing',
					columnId: 'developing',
					descriptor: { en: 'Coupled' }
				},
				{
					id: 'design-meets',
					columnId: 'meets',
					descriptor: { en: 'Cohesive' }
				}
			],
			phrases: []
		}
	]
});

describe('RubricEditorState', () => {
	it('restores removed categories without losing their phrases', () => {
		const state = new RubricEditorState(pointsRubric(), ['en']);

		state.removeCategory(0);
		expect(state.rubric.categories).toEqual([]);

		state.undo();
		expect(state.rubric.categories[0]?.phrases[0]?.id).toBe('clear');
		expect(state.activeCategoryId).toBe('quality');
	});

	it('discards edits back to the last saved normalized rubric', () => {
		const state = new RubricEditorState(pointsRubric(), ['en']);
		state.rubric.title = 'Changed';
		state.rubric.categories[0]!.maxPoints = 8;
		expect(state.dirty).toBe(true);

		state.discard();
		expect(state.rubric.title).toBe('Review');
		expect(state.rubric.categories[0]?.maxPoints).toBe(5);
		expect(state.dirty).toBe(false);
	});

	it('preserves category navigation while synchronized JSON updates existing categories', () => {
		const initial = pointsRubric();
		initial.categories.push({
			id: 'testing',
			title: { en: 'Testing' },
			maxPoints: 5,
			gradeScale: null,
			phrases: []
		});
		const state = new RubricEditorState(initial, ['en']);
		state.selectCategory('testing');

		state.replaceDraft({ ...initial, title: 'Edited in JSON' });

		expect(state.activeCategoryId).toBe('testing');
		expect(state.expandedCategories.has('testing')).toBe(true);
	});

	it('advances the revision only after a save succeeds', () => {
		const state = new RubricEditorState(pointsRubric(), ['en'], 41);

		state.markSaved({ ...pointsRubric(), title: 'Saved' }, 42);

		expect(state.revision).toBe(42);
	});

	it('starts on the first course language', () => {
		expect(new RubricEditorState(pointsRubric(), ['fi', 'en']).activeLanguage).toBe('fi');
	});

	describe('typeChosen', () => {
		it('starts unchosen for a brand-new rubric and chosen for a loaded one', () => {
			expect(
				new RubricEditorState({ title: '', type: 'points', aggregation: 'sum', categories: [] }, [
					'en'
				]).typeChosen
			).toBe(false);
			expect(new RubricEditorState(pointsRubric(), ['en']).typeChosen).toBe(true);
		});

		it('stays chosen after the last criterion is removed', () => {
			const state = new RubricEditorState(
				{ title: '', type: 'points', aggregation: 'sum', categories: [] },
				['en']
			);
			state.useSkeleton(skeletonRubric('points', ['en'], 10));
			state.rubric.title = 'Week 1';

			for (let index = state.rubric.categories.length - 1; index >= 0; index -= 1) {
				state.removeCategory(index);
			}

			expect(state.rubric.categories).toEqual([]);
			expect(state.typeChosen).toBe(true);
			expect(state.rubric.title).toBe('Week 1');
		});

		it('counts an imported JSON rubric as a chosen type', () => {
			const state = new RubricEditorState(
				{ title: '', type: 'points', aggregation: 'sum', categories: [] },
				['en']
			);

			state.replaceDraft(matrixRubric());

			expect(state.typeChosen).toBe(true);
		});

		it('returns to unchosen when a brand-new draft is discarded', () => {
			const state = new RubricEditorState(
				{ title: '', type: 'points', aggregation: 'sum', categories: [] },
				['en']
			);
			state.useSkeleton(skeletonRubric('matrix', ['en'], 10));

			state.discard();

			expect(state.typeChosen).toBe(false);
		});
	});

	describe('matchExerciseMaximum', () => {
		it('moves a scale rubric output maximum onto the assignment maximum', () => {
			const state = new RubricEditorState(skeletonRubric('scale', ['en'], 20), ['en']);

			state.matchExerciseMaximum(60);

			expect(state.rubric.outputMaxPoints).toBe(60);
			expect(gradeTotalMax(state.rubric)).toBe(60);
		});

		it('spreads the assignment maximum across the criteria of a point-based rubric', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			state.matchExerciseMaximum(11);

			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([6, 5]);
			expect(gradeTotalMax(state.rubric)).toBe(11);
		});
	});

	describe('setAggregation', () => {
		it('switches a matrix to percentage rows and restores summed row maxima', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			state.setAggregation('average', 10);

			expect(state.rubric.outputMaxPoints).toBe(10);
			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([0, 0]);
			expect(gradeTotalMax(state.rubric)).toBe(10);

			state.setAggregation('sum', 10);

			expect(state.rubric.outputMaxPoints).toBeNull();
			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([6, 4]);
			expect(gradeTotalMax(state.rubric)).toBe(10);
		});

		it('balances matrix maxima when the saved sum does not match the assignment', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			state.setAggregation('average', 4);
			state.setAggregation('sum', 4);

			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([2, 2]);
		});

		it('preserves point category maxima when toggling aggregation', () => {
			const rubric = pointsRubric();
			rubric.categories.push({
				id: 'testing',
				title: { en: 'Testing' },
				maxPoints: 3,
				gradeScale: null,
				phrases: []
			});
			const state = new RubricEditorState(rubric, ['en']);

			state.setAggregation('average', 8);
			state.setAggregation('sum', 8);

			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([5, 3]);
		});

		it('preserves scale maxima when toggling aggregation', () => {
			const rubric = skeletonRubric('scale', ['en'], 10);
			rubric.categories[0]!.gradeScale = { max: 4, step: 2 };
			rubric.categories[1]!.gradeScale = { max: 3, step: 1 };
			rubric.categories[2]!.gradeScale = { max: 3, step: 1 };
			const state = new RubricEditorState(rubric, ['en']);

			state.setAggregation('sum', 10);
			state.setAggregation('average', 10);
			state.setAggregation('sum', 10);

			expect(state.rubric.categories.map((category) => category.gradeScale?.max)).toEqual([
				4, 3, 3
			]);
			expect(state.rubric.categories.map((category) => category.gradeScale?.step)).toEqual([
				2, 1, 1
			]);
		});

		it('keeps every summed row valid when there are more criteria than assignment points', () => {
			const averaged = skeletonRubric('matrix', ['en'], 4);
			averaged.aggregation = 'average';
			averaged.outputMaxPoints = 2;
			for (const category of averaged.categories) category.maxPoints = 0;
			averaged.categories.push(structuredClone(averaged.categories[0]!));
			averaged.categories[3]!.id = 'fourth';
			for (const [index, level] of (averaged.categories[3]!.levels ?? []).entries()) {
				level.id = `fourth-${index}`;
			}
			averaged.categories.push(structuredClone(averaged.categories[0]!));
			averaged.categories[4]!.id = 'fifth';
			for (const [index, level] of (averaged.categories[4]!.levels ?? []).entries()) {
				level.id = `fifth-${index}`;
			}

			const state = new RubricEditorState(averaged, ['en']);
			state.setAggregation('sum', 2);

			expect(state.rubric.categories.every((category) => category.maxPoints >= 1)).toBe(true);
			expect(gradeTotalMax(state.rubric)).toBe(5);
		});
	});

	it('replaces the whole draft without an undo when a skeleton is chosen', () => {
		const state = new RubricEditorState(pointsRubric(), ['en']);
		state.removeCategory(0);
		expect(state.undoAction).not.toBeNull();

		state.useSkeleton(skeletonRubric('scale', ['en'], 20));

		expect(state.rubric.type).toBe('scale');
		expect(state.undoAction).toBeNull();
		expect(state.activeCategoryId).toBe(state.rubric.categories[0]?.id);
		expect(state.expandedCategories.has(state.rubric.categories[0]!.id)).toBe(true);
	});

	describe('convertType', () => {
		it('keeps criterion identity, titles, and phrases across every target type', () => {
			for (const target of ['matrix', 'scale'] as const) {
				const state = new RubricEditorState(pointsRubric(), ['en']);

				state.convertType(target);

				expect(state.rubric.type).toBe(target);
				expect(state.rubric.title).toBe('Review');
				expect(state.rubric.categories.map((category) => category.id)).toEqual(['quality']);
				expect(state.rubric.categories[0]?.title).toEqual({ en: 'Quality' });
				expect(state.rubric.categories[0]?.phrases.map((phrase) => phrase.text)).toEqual([
					{ en: 'Clear' }
				]);
			}
		});

		it('clears phrase points that only a points rubric may carry', () => {
			const state = new RubricEditorState(pointsRubric(), ['en']);

			state.convertType('matrix');

			expect(state.rubric.categories[0]?.phrases[0]?.points).toBeNull();
		});

		it('keeps criterion maxima between the two point-based types', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			state.convertType('points');

			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([6, 4]);
			expect(state.rubric.columns ?? []).toEqual([]);
			expect(
				state.rubric.categories.every((category) => (category.levels ?? []).length === 0)
			).toBe(true);
		});

		it('carries a summed grading total across rubric types', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			state.convertType('scale');
			expect(state.rubric.aggregation).toBe('sum');
			expect(state.rubric.outputMaxPoints ?? null).toBeNull();
			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([0, 0]);
			expect(state.rubric.categories[0]?.gradeScale).toEqual({
				max: 5,
				step: 5
			});

			state.convertType('points');
			expect(state.rubric.outputMaxPoints ?? null).toBeNull();
			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([5, 5]);
			expect(state.rubric.categories[0]?.gradeScale ?? null).toBeNull();
		});

		it('carries an averaged output maximum across rubric types', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);
			state.setAggregation('average', 10);

			state.convertType('scale');
			expect(state.rubric.aggregation).toBe('average');
			expect(state.rubric.outputMaxPoints).toBe(10);
			expect(state.rubric.categories[0]?.gradeScale).toEqual({ max: 100, step: 5 });

			state.convertType('points');
			expect(state.rubric.outputMaxPoints).toBe(10);
			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([5, 5]);
		});

		it('builds a full matrix row for every criterion', () => {
			const state = new RubricEditorState(pointsRubric(), ['en']);

			state.convertType('matrix');

			const columnIds = state.rubric.columns?.map((column) => column.id);
			expect(columnIds).toHaveLength(4);
			expect(state.rubric.columns?.map((column) => column.fraction)).toEqual([0, 33, 67, 100]);
			expect(state.rubric.categories[0]?.levels?.map((level) => level.columnId)).toEqual(columnIds);
			expect(rubricEditorValidation(state.rubric).matrixShape).toBe(false);
		});

		it('restores the previous draft and navigation when undone', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);
			state.selectCategory('design');
			state.expandedCategories.add('correctness');
			state.categoryQuery = 'cohesive';

			state.convertType('points');
			expect(state.undoAction?.message).toBeTruthy();
			expect(state.activeCategoryId).toBe('correctness');
			state.rubric.title = 'Rewritten';
			state.rubric.categories[0].title.en = 'Renamed';
			state.rubric.categories[0].maxPoints = 99;
			expect(state.undo()).toBeNull();

			expect(state.rubric).toEqual(matrixRubric());
			expect(state.categoryQuery).toBe('cohesive');
			expect(state.activeCategoryId).toBe('design');
			expect(state.expandedCategories.has('correctness')).toBe(true);
			expect(state.dirty).toBe(false);
		});

		it('detaches the converted draft from the undo snapshot', () => {
			const state = new RubricEditorState(pointsRubric(), ['en']);

			state.convertType('matrix');
			state.rubric.categories[0].phrases[0].text.en = 'Muddy';
			state.undo();

			expect(state.rubric.categories[0]?.phrases[0]?.text).toEqual({
				en: 'Clear'
			});
		});

		it('ignores a conversion to the type the rubric already has', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);
			const columnIds = state.rubric.columns?.map((column) => column.id);

			state.convertType('matrix');

			expect(state.rubric.columns?.map((column) => column.id)).toEqual(columnIds);
			expect(state.undoAction).toBeNull();
		});
	});

	describe('distributeEvenly', () => {
		it('spreads a remainder so the maxima sum to the assignment maximum exactly', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);
			state.rubric.categories.push({
				id: 'communication',
				title: { en: 'Communication' },
				maxPoints: 1,
				gradeScale: null,
				levels: [
					{
						id: 'communication-developing',
						columnId: 'developing',
						descriptor: { en: 'Terse' }
					},
					{
						id: 'communication-meets',
						columnId: 'meets',
						descriptor: { en: 'Clear' }
					}
				],
				phrases: []
			});

			state.distributeEvenly(11);

			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([4, 4, 3]);
			expect(gradeTotalMax(state.rubric)).toBe(11);
		});

		it('leaves scale criteria alone, since their scales carry the maximum', () => {
			const state = new RubricEditorState(skeletonRubric('scale', ['en'], 20), ['en']);

			state.distributeEvenly(20);

			expect(state.rubric.categories.map((category) => category.maxPoints)).toEqual([0, 0, 0]);
		});
	});

	describe('matrix columns', () => {
		it('adds a column, balances all level percentages, and creates a cell in every criterion', () => {
			const state = new RubricEditorState(matrixRubric(), ['en', 'fi', 'sv']);

			state.addMatrixColumn();

			const added = state.rubric.columns?.at(-1);
			expect(added?.fraction).toBe(100);
			expect(state.rubric.columns?.map((column) => column.fraction)).toEqual([0, 50, 100]);
			expect(added?.title).toEqual({
				en: 'Level 3',
				fi: 'Taso 3',
				sv: 'Nivå 3'
			});
			for (const category of state.rubric.categories) {
				expect(category.levels?.map((level) => level.columnId)).toEqual(
					state.rubric.columns?.map((column) => column.id)
				);
				expect(category.levels?.at(-1)?.descriptor).toEqual({
					en: '',
					fi: '',
					sv: ''
				});
			}
			expect(rubricEditorValidation(state.rubric).matrixShape).toBe(false);
		});

		it('leaves unsupported column heading translations blank', () => {
			const state = new RubricEditorState(matrixRubric(), ['de']);

			state.addMatrixColumn();

			expect(state.rubric.columns?.at(-1)?.title).toEqual({ de: '' });
		});

		it('restores a removed column and all of its cells', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);
			const column = state.rubric.columns![1];

			state.removeMatrixColumn(column.id);
			expect(state.rubric.columns).toHaveLength(1);
			for (const category of state.rubric.categories) expect(category.levels).toHaveLength(1);

			expect(state.undo()).toEqual({ kind: 'matrix-column', id: column.id });
			expect(state.rubric).toEqual(matrixRubric());
		});

		it('keeps matrix ids stable while reordering criteria and columns', () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			state.moveCategory(0, 1);
			state.moveMatrixColumn(0, 1);

			expect(state.rubric.categories.map((category) => category.id)).toEqual([
				'design',
				'correctness'
			]);
			expect(state.rubric.columns?.map((column) => column.id)).toEqual(['meets', 'developing']);
			const moved = state.rubric.categories.find((category) => category.id === 'correctness');
			expect(moved?.levels?.map((level) => level.id)).toEqual([
				'correctness-developing',
				'correctness-meets'
			]);
		});
	});

	describe('addCategory', () => {
		it('gives a new matrix criterion one cell per column', async () => {
			const state = new RubricEditorState(matrixRubric(), ['en']);

			const id = await state.addCategory();

			const added = state.rubric.categories.find((category) => category.id === id);
			expect(added?.levels?.map((level) => level.columnId)).toEqual(
				state.rubric.columns?.map((column) => column.id)
			);
			expect(added?.maxPoints).toBe(1);
			expect(rubricEditorValidation(state.rubric).matrixShape).toBe(false);
		});

		it('gives a new scale criterion a scale instead of points', async () => {
			const state = new RubricEditorState(skeletonRubric('scale', ['en'], 20), ['en']);

			const id = await state.addCategory();

			const added = state.rubric.categories.find((category) => category.id === id);
			expect(added?.maxPoints).toBe(0);
			expect(added?.gradeScale).toEqual({ max: 100, step: 5 });
			expect(added?.levels ?? []).toEqual([]);
		});
	});
});

describe('skeletonRubric', () => {
	it.each(['matrix', 'points', 'scale'] as RubricType[])(
		'builds a %s skeleton worth the assignment maximum',
		(type) => {
			for (const maximum of [1, 2, 3, 10, 100]) {
				expect(gradeTotalMax(skeletonRubric(type, ['en'], maximum))).toBe(maximum);
			}
		}
	);

	it('keeps every criterion worth at least a point when points are scarce', () => {
		const rubric = skeletonRubric('points', ['en'], 2);

		expect(rubric.categories.map((category) => category.maxPoints)).toEqual([1, 1]);
	});

	it('localizes the default matrix columns and leaves unsupported languages blank', () => {
		const rubric = skeletonRubric('matrix', ['en', 'fi', 'sv', 'de'], 10);

		expect(rubric.columns?.map((column) => column.title.en)).toEqual([
			'Does not meet requirements',
			'Partly meets requirements',
			'Meets requirements',
			'Exceeds requirements'
		]);
		expect(rubric.columns?.map((column) => column.title.fi)).toEqual([
			'Ei täytä vaatimuksia',
			'Täyttää vaatimukset osittain',
			'Täyttää vaatimukset',
			'Ylittää vaatimukset'
		]);
		expect(rubric.columns?.map((column) => column.title.sv)).toEqual([
			'Uppfyller inte kraven',
			'Uppfyller kraven delvis',
			'Uppfyller kraven',
			'Överträffar kraven'
		]);
		expect(rubric.columns?.map((column) => column.title.de)).toEqual(['', '', '', '']);
		expect(rubric.columns?.map((column) => column.fraction)).toEqual([0, 33, 67, 100]);
	});

	it('shapes each type the way its rubric schema requires', () => {
		const matrix = skeletonRubric('matrix', ['en'], 10);
		expect(matrix.outputMaxPoints ?? null).toBeNull();
		expect(
			matrix.categories.every(
				(category) => category.levels?.length === matrix.columns?.length && !category.gradeScale
			)
		).toBe(true);

		const points = skeletonRubric('points', ['en'], 10);
		expect(points.columns ?? []).toEqual([]);
		expect(points.categories.every((category) => (category.levels ?? []).length === 0)).toBe(true);

		const scale = skeletonRubric('scale', ['en'], 10);
		expect(scale.outputMaxPoints).toBe(10);
		expect(scale.categories.map((category) => category.maxPoints)).toEqual([0, 0, 0]);
		expect(scale.categories[0]?.gradeScale).toEqual({ max: 100, step: 5 });
	});
});
