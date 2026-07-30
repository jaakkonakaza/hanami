import * as v from 'valibot';
import { RUBRIC_LIMITS, rubricLimitViolations } from '$lib/grading/rubric-limits';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { generatedIdSchema } from '$lib/utils/generated-id';

export const localizedTextSchema = v.pipe(
	v.record(
		v.pipe(v.string(), v.regex(/^[a-z]{2,20}$/)),
		v.pipe(v.string(), v.maxLength(RUBRIC_LIMITS.localizedValueChars))
	),
	v.check(
		(value) => Object.keys(value).length <= RUBRIC_LIMITS.localizedVariants,
		'localized text has too many language variants'
	),
	v.check(
		(value) => Object.values(value).some((text) => text.trim() !== ''),
		'localized text needs at least one value'
	)
);

const columnSchema = v.strictObject({
	id: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.idChars)),
	title: localizedTextSchema,
	fraction: v.pipe(v.number(), v.integer(), v.minValue(0), v.maxValue(100))
});

const levelSchema = v.strictObject({
	id: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.idChars)),
	columnId: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.idChars)),
	descriptor: localizedTextSchema
});

const phraseSchema = v.strictObject({
	id: generatedIdSchema,
	points: v.nullable(
		v.pipe(v.number(), v.integer(), v.minValue(-MAX_GRADING_POINTS), v.maxValue(MAX_GRADING_POINTS))
	),
	text: localizedTextSchema,
	tone: v.optional(v.picklist(['good', 'note', 'improve'])),
	group: v.nullish(localizedTextSchema)
});

const categorySchema = v.strictObject({
	id: generatedIdSchema,
	title: localizedTextSchema,
	maxPoints: v.pipe(v.number(), v.integer(), v.minValue(0), v.maxValue(MAX_GRADING_POINTS)),
	gradeScale: v.nullish(
		v.pipe(
			v.strictObject({
				max: v.pipe(v.number(), v.integer(), v.minValue(1), v.maxValue(MAX_GRADING_POINTS)),
				step: v.pipe(v.number(), v.integer(), v.minValue(1), v.maxValue(MAX_GRADING_POINTS))
			}),
			v.forward(
				v.check(({ step, max }) => step <= max, 'gradeScale step must be in 1..max'),
				['step']
			)
		)
	),
	levels: v.optional(v.pipe(v.array(levelSchema), v.maxLength(RUBRIC_LIMITS.levels)), []),
	phrases: v.pipe(v.array(phraseSchema), v.maxLength(RUBRIC_LIMITS.phrases))
});

const rubricShapeSchema = v.strictObject({
	title: v.pipe(v.string(), v.trim(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.titleChars)),
	type: v.picklist(['matrix', 'points', 'scale']),
	aggregation: v.picklist(['sum', 'average']),
	categories: v.pipe(
		v.array(categorySchema),
		v.minLength(1),
		v.maxLength(RUBRIC_LIMITS.categories)
	),
	outputMaxPoints: v.optional(
		v.nullable(v.pipe(v.number(), v.integer(), v.minValue(1), v.maxValue(MAX_GRADING_POINTS))),
		null
	),
	columns: v.optional(v.pipe(v.array(columnSchema), v.maxLength(RUBRIC_LIMITS.columns)), [])
});

/**
 * `v.pipe` only has typed overloads up to 19 items after the schema; beyond that it silently
 * falls back to an untyped rest-args overload and every check's inferred rubric parameter becomes
 * `unknown`. Splitting the rubric-level checks across two nested pipes (structural uniqueness and
 * matrix rules here, the remaining per-type rules below) keeps each check, and its own message,
 * fully typed instead of merging rules to stay under the limit.
 */
const rubricStructureSchema = v.pipe(
	rubricShapeSchema,
	v.check(
		(rubric) =>
			new Set(rubric.categories.map((category) => category.id)).size === rubric.categories.length,
		'category ids must be unique'
	),
	v.check(
		(rubric) => new Set(rubric.columns.map((column) => column.id)).size === rubric.columns.length,
		'rubric column ids must be unique'
	),
	v.check((rubric) => {
		const ids = rubric.categories.flatMap((category) => category.levels.map((level) => level.id));
		return new Set(ids).size === ids.length;
	}, 'achievement level ids must be unique'),
	v.check((rubric) => {
		const ids = rubric.categories.flatMap((category) =>
			category.phrases.map((phrase) => phrase.id)
		);
		return new Set(ids).size === ids.length;
	}, 'phrase ids must be unique'),
	v.check(
		(rubric) => rubric.type !== 'matrix' || rubric.columns.length > 0,
		'matrix rubrics require columns'
	),
	v.check(
		(rubric) =>
			rubric.type !== 'matrix' ||
			rubric.categories.every((category) => category.gradeScale == null),
		'matrix categories must not define a gradeScale'
	),
	v.check(
		(rubric) =>
			rubric.type !== 'matrix' ||
			rubric.categories.every((category) =>
				rubric.aggregation === 'sum' ? category.maxPoints >= 1 : category.maxPoints === 0
			),
		'matrix category maxPoints must match the aggregation'
	),
	v.check((rubric) => {
		if (rubric.type !== 'matrix') return true;
		const columnIds = new Set(rubric.columns.map((column) => column.id));
		return rubric.categories.every(
			(category) =>
				category.levels.length === columnIds.size &&
				new Set(category.levels.map((level) => level.columnId)).size === columnIds.size &&
				category.levels.every((level) => columnIds.has(level.columnId))
		);
	}, 'matrix categories need exactly one achievement level for every column'),
	v.check(
		(rubric) => rubric.type === 'matrix' || rubric.columns.length === 0,
		'columns require a matrix rubric'
	),
	v.check(
		(rubric) =>
			rubric.type === 'matrix' ||
			rubric.categories.every((category) => category.levels.length === 0),
		'achievement levels require a matrix rubric'
	)
);

export const rubricSchema = v.pipe(
	rubricStructureSchema,
	v.check(
		(rubric) => rubric.aggregation !== 'sum' || rubric.outputMaxPoints === null,
		'summed rubrics must not define an output maximum'
	),
	v.check(
		(rubric) => rubric.aggregation !== 'average' || rubric.outputMaxPoints !== null,
		'averaged rubrics require an output maximum'
	),
	v.check(
		(rubric) =>
			rubric.type !== 'points' ||
			rubric.categories.every((category) => category.gradeScale == null),
		'points categories must not define a gradeScale'
	),
	v.check(
		(rubric) =>
			rubric.type !== 'points' || rubric.categories.every((category) => category.maxPoints >= 1),
		'points category maxPoints must be positive'
	),
	v.check(
		(rubric) =>
			rubric.type !== 'scale' || rubric.categories.every((category) => category.gradeScale != null),
		'scale categories require a gradeScale'
	),
	v.check(
		(rubric) =>
			rubric.type !== 'scale' || rubric.categories.every((category) => category.maxPoints === 0),
		'scale categories must not define maxPoints'
	),
	v.check(
		(rubric) =>
			rubric.type === 'points' ||
			rubric.categories.every((category) =>
				category.phrases.every((phrase) => phrase.points == null)
			),
		'phrase points require a points rubric'
	),
	v.check((rubric) => {
		const total =
			rubric.aggregation === 'average'
				? (rubric.outputMaxPoints ?? 0)
				: rubric.categories.reduce(
						(sum, category) => sum + (category.gradeScale?.max ?? category.maxPoints),
						0
					);
		return total <= MAX_GRADING_POINTS;
	}, `rubric maximum total must not exceed ${MAX_GRADING_POINTS}`),
	v.check((rubric) => rubricLimitViolations(rubric).size === 0, 'rubric exceeds its storage budget')
);
