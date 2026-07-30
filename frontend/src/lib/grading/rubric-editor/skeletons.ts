import type {
	Rubric,
	RubricAggregation,
	RubricCategory,
	RubricColumn,
	RubricLevel,
	RubricPhrase,
	RubricType
} from '$lib/grading/rubric-model';
import { gradeTotalMax } from '$lib/grading/rubric';
import { generatedId } from '$lib/utils/generated-id';
import { DEFAULT_MATRIX_COLUMN_TITLES, localizedFields } from './rubric-editor';

const SKELETON_CATEGORY_COUNT = 3;
const SKELETON_GRADE_SCALE = { max: 100, step: 5 };
const DEFAULT_MATRIX_FRACTIONS = [0, 33, 67, 100];

function defaultAggregation(type: RubricType): RubricAggregation {
	return type === 'scale' ? 'average' : 'sum';
}

/** Splits a whole exercise maximum into `count` maxima that sum back to exactly that maximum. */
export function distributedMaxima(total: number, count: number): number[] {
	if (count < 1) return [];
	const whole = Math.max(0, Math.round(total));
	const base = Math.floor(whole / count);
	const remainder = whole - base * count;
	return Array.from({ length: count }, (_, index) => base + (index < remainder ? 1 : 0));
}

function skeletonLevel(column: RubricColumn, languages: readonly string[]): RubricLevel {
	return {
		id: generatedId(),
		columnId: column.id,
		descriptor: localizedFields(null, languages, false)
	};
}

function skeletonColumns(languages: readonly string[]): RubricColumn[] {
	return DEFAULT_MATRIX_COLUMN_TITLES.map((title, index) => ({
		id: generatedId(),
		title: localizedFields(title, languages, false),
		fraction: DEFAULT_MATRIX_FRACTIONS[index]
	}));
}

/** Scale categories carry their maximum on the grade scale, so their `maxPoints` stays at zero. */
export function skeletonCategory(
	type: RubricType,
	aggregation: RubricAggregation,
	columns: readonly RubricColumn[],
	languages: readonly string[],
	maxPoints: number
): RubricCategory {
	return {
		id: generatedId(),
		title: localizedFields(null, languages, false),
		maxPoints: type === 'scale' || (type === 'matrix' && aggregation === 'average') ? 0 : maxPoints,
		gradeScale: type === 'scale' ? { ...SKELETON_GRADE_SCALE } : null,
		levels: type === 'matrix' ? columns.map((column) => skeletonLevel(column, languages)) : [],
		phrases: []
	};
}

export function skeletonRubric(
	type: RubricType,
	languages: readonly string[],
	exerciseMaxPoints: number
): Rubric {
	const aggregation = defaultAggregation(type);
	if (type === 'scale') {
		return {
			title: '',
			type,
			aggregation,
			outputMaxPoints: Math.max(1, Math.round(exerciseMaxPoints)),
			categories: Array.from({ length: SKELETON_CATEGORY_COUNT }, () =>
				skeletonCategory(type, aggregation, [], languages, 0)
			)
		};
	}
	const columns = type === 'matrix' ? skeletonColumns(languages) : [];
	// More criteria than points would leave a criterion worth nothing, which the schema rejects.
	const count = Math.min(SKELETON_CATEGORY_COUNT, Math.max(1, Math.floor(exerciseMaxPoints)));
	const rubric: Rubric = {
		title: '',
		type,
		aggregation,
		categories: distributedMaxima(exerciseMaxPoints, count).map((maxPoints) =>
			skeletonCategory(type, aggregation, columns, languages, maxPoints)
		)
	};
	if (type === 'matrix') rubric.columns = columns;
	return rubric;
}

function carriedPhrase(phrase: RubricPhrase, type: RubricType): RubricPhrase {
	return {
		id: phrase.id,
		points: type === 'points' ? (phrase.points ?? null) : null,
		text: { ...phrase.text },
		tone: phrase.tone ?? 'note',
		group: phrase.group ? { ...phrase.group } : null
	};
}

/**
 * Rebuilds everything a rubric type owns and carries over what stays meaningful under any type: the
 * rubric title, and every category's id, title, and phrases. The grading total survives too, so
 * categories keep their maxima between the two point-based types and share out the scale output
 * maximum when they arrive from or leave scale grading.
 */
export function convertedRubric(
	rubric: Rubric,
	type: RubricType,
	languages: readonly string[]
): Rubric {
	const columns = type === 'matrix' ? skeletonColumns(languages) : [];
	const total = gradeTotalMax(rubric);
	const aggregation = rubric.aggregation;
	const distributed = distributedMaxima(total, rubric.categories.length);
	const maxima = rubric.categories.map((category, index) =>
		category.maxPoints > 0 ? category.maxPoints : distributed[index]
	);
	const converted: Rubric = {
		title: rubric.title,
		type,
		aggregation,
		categories: rubric.categories.map((category, index) => ({
			...skeletonCategory(type, aggregation, columns, languages, maxima[index]),
			id: category.id,
			title: { ...category.title },
			phrases: category.phrases.map((phrase) => carriedPhrase(phrase, type))
		}))
	};
	if (type === 'matrix') converted.columns = columns;
	if (type === 'scale' && aggregation === 'sum') {
		converted.categories.forEach((category, index) => {
			const max = Math.max(1, distributed[index]);
			category.gradeScale = { max, step: Math.min(max, 5) };
		});
	}
	if (aggregation === 'average') converted.outputMaxPoints = Math.max(1, Math.round(total));
	return converted;
}
