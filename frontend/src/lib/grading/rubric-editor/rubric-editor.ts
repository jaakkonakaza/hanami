import type {
	GradeScale,
	LocalizedText,
	Rubric,
	RubricCategory,
	RubricColumn,
	RubricPhrase,
	RubricType
} from '$lib/grading/rubric-model';
import { rubricLimitViolations, type RubricLimitViolation } from '$lib/grading/rubric-limits';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';

export type GradeScaleErrors = { max: boolean; step: boolean };
export type RubricEditorValidation = {
	valid: boolean;
	titleMissing: boolean;
	categoryMissing: boolean;
	categoryTitles: Set<string>;
	phraseTexts: Set<string>;
	columnTitles: Set<string>;
	columnFractions: Set<string>;
	levelDescriptors: Set<string>;
	gradeScales: Set<string>;
	maxPoints: Set<string>;
	outputMaxPoints: boolean;
	phrasePoints: Set<string>;
	matrixShape: boolean;
	limitViolations: Set<RubricLimitViolation>;
};
export const DEFAULT_MATRIX_COLUMN_TITLES: readonly LocalizedText[] = [
	{ en: 'Does not meet requirements', fi: 'Ei täytä vaatimuksia', sv: 'Uppfyller inte kraven' },
	{
		en: 'Partly meets requirements',
		fi: 'Täyttää vaatimukset osittain',
		sv: 'Uppfyller kraven delvis'
	},
	{ en: 'Meets requirements', fi: 'Täyttää vaatimukset', sv: 'Uppfyller kraven' },
	{ en: 'Exceeds requirements', fi: 'Ylittää vaatimukset', sv: 'Överträffar kraven' }
];

export function localizedFields(
	value: LocalizedText | null | undefined,
	languages: readonly string[],
	preserveOtherLanguages = true
): LocalizedText {
	const keys = preserveOtherLanguages
		? [...new Set([...Object.keys(value ?? {}), ...languages])]
		: [...new Set(languages)];
	return Object.fromEntries(keys.map((language) => [language, value?.[language] ?? '']));
}

export function editableRubric(
	loaded: Rubric,
	languages: readonly string[] = [],
	preserveOtherLanguages = true
): Rubric {
	const localized = (value: LocalizedText | null | undefined) =>
		localizedFields(value, languages, preserveOtherLanguages);
	return {
		title: loaded.title,
		type: loaded.type,
		aggregation: loaded.aggregation,
		outputMaxPoints: loaded.outputMaxPoints ?? null,
		columns: (loaded.columns ?? []).map((column) => ({
			id: column.id,
			title: localized(column.title),
			fraction: column.fraction
		})),
		categories: loaded.categories.map((category) => ({
			id: category.id,
			title: localized(category.title),
			maxPoints: category.maxPoints,
			gradeScale: category.gradeScale ? { ...category.gradeScale } : null,
			levels: (category.levels ?? []).map((level) => ({
				id: level.id,
				columnId: level.columnId,
				descriptor: localized(level.descriptor)
			})),
			phrases: category.phrases.map((phrase) => ({
				id: phrase.id,
				points: phrase.points ?? null,
				text: localized(phrase.text),
				tone: phrase.tone ?? 'note',
				group: localized(phrase.group)
			}))
		}))
	};
}

function hasLocalizedText(value: LocalizedText): boolean {
	return Object.values(value).some((text) => text.trim() !== '');
}

/**
 * Mirrors the bounds the backend puts on a grade scale (`max >= 1`, `step` in `1..max`). An empty
 * field reads as zero, so it fails here instead of being coerced.
 */
export function gradeScaleErrors(scale: GradeScale | null | undefined): GradeScaleErrors {
	const max = Math.round(Number(scale?.max) || 0);
	const step = Math.round(Number(scale?.step) || 0);
	return { max: max < 1, step: step < 1 || (max >= 1 && step > max) };
}

function hasGradeScaleError(rubric: Rubric, category: RubricCategory): boolean {
	if (rubric.type !== 'scale') return false;
	const errors = gradeScaleErrors(category.gradeScale);
	return errors.max || errors.step;
}

/**
 * Mirrors the backend bound on category maxPoints: `1..MAX_GRADING_POINTS` where the category
 * carries the points itself, and exactly zero where a grade scale carries them instead. An empty
 * field reads as zero, so it fails here instead of being coerced.
 */
export function categoryMaxPointsInvalid(rubric: Rubric, category: RubricCategory): boolean {
	const maxPoints = Math.round(Number(category.maxPoints) || 0);
	if (rubric.type === 'scale') return maxPoints !== 0;
	if (rubric.type === 'matrix' && rubric.aggregation === 'average') return maxPoints !== 0;
	return maxPoints < 1 || maxPoints > MAX_GRADING_POINTS;
}

/**
 * Mirrors the backend bound on an averaged rubric's outputMaxPoints (`1..MAX_GRADING_POINTS`). An
 * empty field reads as zero, so it fails here instead of being coerced.
 */
export function outputMaxPointsInvalid(rubric: Rubric): boolean {
	if (rubric.aggregation !== 'average') return rubric.outputMaxPoints != null;
	const value = Math.round(Number(rubric.outputMaxPoints) || 0);
	return value < 1 || value > MAX_GRADING_POINTS;
}

/** Mirrors the backend bound on a matrix column's share of a criterion maximum (`0..100`). */
export function columnFractionInvalid(column: RubricColumn): boolean {
	const fraction = Math.round(Number(column.fraction) || 0);
	return fraction < 0 || fraction > 100;
}

/** Mirrors the backend bound on phrase points (`-MAX_GRADING_POINTS..MAX_GRADING_POINTS`). */
export function phrasePointsInvalid(points: number | null | undefined): boolean {
	if (points === null || points === undefined) return false;
	const value = Math.round(Number(points) || 0);
	return value < -MAX_GRADING_POINTS || value > MAX_GRADING_POINTS;
}

/** Mirrors the rubric schema: a matrix needs columns, and one level per column in every category. */
function matrixShapeInvalid(rubric: Rubric): boolean {
	if (rubric.type !== 'matrix') return false;
	const columnIds = new Set((rubric.columns ?? []).map((column) => column.id));
	if (columnIds.size === 0) return true;
	return rubric.categories.some((category) => {
		const levels = category.levels ?? [];
		return (
			levels.length !== columnIds.size ||
			new Set(levels.map((level) => level.columnId)).size !== columnIds.size ||
			!levels.every((level) => columnIds.has(level.columnId))
		);
	});
}

/** Full marks stay out of reach while no column awards a whole criterion maximum. */
export function noFullColumn(rubric: Rubric): boolean {
	if (rubric.type !== 'matrix') return false;
	return !(rubric.columns ?? []).some((column) => column.fraction >= 100);
}

function requiredTexts(rubric: Rubric): LocalizedText[] {
	return [
		...(rubric.columns ?? []).map((column) => column.title),
		...rubric.categories.flatMap((category) => [
			category.title,
			...(category.levels ?? []).map((level) => level.descriptor),
			...category.phrases.map((phrase) => phrase.text)
		])
	];
}

/** The configured languages that some required rubric text has not been written in yet. */
export function missingLanguages(rubric: Rubric, languages: readonly string[]): Set<string> {
	const texts = requiredTexts(rubric);
	return new Set(
		languages.filter((language) => texts.some((text) => (text[language] ?? '').trim() === ''))
	);
}

export function rubricEditorValidation(rubric: Rubric): RubricEditorValidation {
	const categoryTitles = new Set(
		rubric.categories.filter((category) => !hasLocalizedText(category.title)).map(({ id }) => id)
	);
	const phraseTexts = new Set(
		rubric.categories.flatMap((category) =>
			category.phrases.filter((phrase) => !hasLocalizedText(phrase.text)).map(({ id }) => id)
		)
	);
	const columnTitles = new Set(
		(rubric.columns ?? []).filter((column) => !hasLocalizedText(column.title)).map(({ id }) => id)
	);
	const columnFractions = new Set(
		(rubric.columns ?? []).filter(columnFractionInvalid).map(({ id }) => id)
	);
	const levelDescriptors = new Set(
		rubric.categories.flatMap((category) =>
			(category.levels ?? [])
				.filter((level) => !hasLocalizedText(level.descriptor))
				.map(({ id }) => id)
		)
	);
	const gradeScales = new Set(
		rubric.categories.filter((category) => hasGradeScaleError(rubric, category)).map(({ id }) => id)
	);
	const maxPoints = new Set(
		rubric.categories
			.filter((category) => categoryMaxPointsInvalid(rubric, category))
			.map(({ id }) => id)
	);
	const outputMaxPoints = outputMaxPointsInvalid(rubric);
	const phrasePoints = new Set(
		rubric.categories.flatMap((category) =>
			category.phrases.filter((phrase) => phrasePointsInvalid(phrase.points)).map(({ id }) => id)
		)
	);
	const matrixShape = matrixShapeInvalid(rubric);
	const titleMissing = rubric.title.trim() === '';
	const categoryMissing = rubric.categories.length === 0;
	const limitViolations = rubricLimitViolations(normalizedRubric(rubric));
	return {
		valid:
			!titleMissing &&
			!categoryMissing &&
			categoryTitles.size === 0 &&
			phraseTexts.size === 0 &&
			columnTitles.size === 0 &&
			columnFractions.size === 0 &&
			levelDescriptors.size === 0 &&
			gradeScales.size === 0 &&
			maxPoints.size === 0 &&
			!outputMaxPoints &&
			phrasePoints.size === 0 &&
			!matrixShape &&
			limitViolations.size === 0,
		titleMissing,
		categoryMissing,
		categoryTitles,
		phraseTexts,
		columnTitles,
		columnFractions,
		levelDescriptors,
		gradeScales,
		maxPoints,
		outputMaxPoints,
		phrasePoints,
		matrixShape,
		limitViolations
	};
}

function trimLocalized(value: LocalizedText): LocalizedText {
	return Object.fromEntries(
		Object.entries(value).map(([language, text]) => [language, text.trim()])
	);
}

function normalizedPhrase(type: RubricType, phrase: RubricPhrase): RubricPhrase {
	const group = phrase.group ? trimLocalized(phrase.group) : null;
	return {
		id: phrase.id,
		points:
			type === 'points' && phrase.points !== null && phrase.points !== undefined
				? Math.round(Number(phrase.points) || 0)
				: null,
		text: trimLocalized(phrase.text),
		tone: phrase.tone ?? 'note',
		group: group && Object.values(group).some((value) => value !== '') ? group : null
	};
}

function normalizedCategory(
	type: RubricType,
	aggregation: Rubric['aggregation'],
	category: RubricCategory
): RubricCategory {
	const normalized: RubricCategory = {
		id: category.id,
		title: trimLocalized(category.title),
		maxPoints:
			type === 'scale' || (type === 'matrix' && aggregation === 'average')
				? 0
				: Math.max(0, Math.round(Number(category.maxPoints) || 0)),
		phrases: category.phrases.map((phrase) => normalizedPhrase(type, phrase))
	};
	if (type === 'scale') {
		// Rounding an out-of-range scale keeps the error visible instead of coercing it away.
		normalized.gradeScale = {
			max: Math.max(0, Math.round(Number(category.gradeScale?.max) || 0)),
			step: Math.max(0, Math.round(Number(category.gradeScale?.step) || 0))
		};
	}
	if (type === 'matrix') {
		normalized.levels = (category.levels ?? []).map((level) => ({
			id: level.id,
			columnId: level.columnId,
			descriptor: trimLocalized(level.descriptor)
		}));
	}
	return normalized;
}

/** The wire form of a draft: whole numbers, trimmed text, and only the fields its type defines. */
export function normalizedRubric(rubric: Rubric): Rubric {
	const normalized: Rubric = {
		title: rubric.title.trim(),
		type: rubric.type,
		aggregation: rubric.aggregation,
		categories: rubric.categories.map((category) =>
			normalizedCategory(rubric.type, rubric.aggregation, category)
		)
	};
	if (rubric.aggregation === 'average') {
		// An empty or out-of-range output maximum keeps the error visible instead of coercing it away.
		normalized.outputMaxPoints = Math.max(0, Math.round(Number(rubric.outputMaxPoints) || 0));
	}
	if (rubric.type === 'matrix') {
		normalized.columns = (rubric.columns ?? []).map((column) => ({
			id: column.id,
			title: trimLocalized(column.title),
			// An out-of-range share keeps the error visible instead of coercing it away.
			fraction: Math.max(0, Math.round(Number(column.fraction) || 0))
		}));
	}
	return normalized;
}

export function rubricFingerprint(rubric: Rubric): string {
	return JSON.stringify(normalizedRubric(rubric));
}

export function matchingPhrases(category: RubricCategory, rawQuery: string): RubricPhrase[] {
	const query = rawQuery.trim().toLowerCase();
	if (!query) return category.phrases;
	return category.phrases.filter((phrase) =>
		[...Object.values(phrase.text), ...Object.values(phrase.group ?? {})]
			.join(' ')
			.toLowerCase()
			.includes(query)
	);
}

export function matchingCategories(rubric: Rubric, rawQuery: string): RubricCategory[] {
	const query = rawQuery.trim().toLowerCase();
	if (!query) return rubric.categories;
	return rubric.categories.filter(
		(category) =>
			Object.values(category.title).join(' ').toLowerCase().includes(query) ||
			(category.levels ?? []).some((level) =>
				Object.values(level.descriptor).join(' ').toLowerCase().includes(query)
			) ||
			matchingPhrases(category, query).length > 0
	);
}

export function moveItem<T>(items: T[], index: number, offset: -1 | 1): T[] {
	const nextIndex = index + offset;
	if (index < 0 || index >= items.length || nextIndex < 0 || nextIndex >= items.length)
		return items;
	const next = [...items];
	[next[index], next[nextIndex]] = [next[nextIndex], next[index]];
	return next;
}
