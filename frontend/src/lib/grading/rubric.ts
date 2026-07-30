import type { Annotation } from '$lib/annotations/annotations';
import type { PhraseTone } from '$lib/annotations/models';
import type {
	GradeScale,
	LocalizedText,
	Rubric,
	RubricCategory,
	RubricLevel
} from '$lib/grading/rubric-model';
import {
	categoryId as annotationCategoryId,
	isEmptyAnnotation,
	isEmptyHtml,
	phraseId as annotationPhraseId
} from '$lib/annotations/annotations';

type GeneralItem = {
	id: string;
	phraseId?: string | null;
	tone: PhraseTone;
	content: string;
	authorUserId?: number | null;
};

export type CategorySelection = {
	items: GeneralItem[];
	pointsOverride: number | null;
	comment: string;
	grade?: number | null;
	ratingId?: string | null;
	rating?: {
		title: LocalizedText;
		descriptor: LocalizedText;
		points: number;
		maxPoints: number;
	} | null;
	reviewed?: boolean;
};

type CategoryScore = {
	categoryId: string;
	points: number | null;
	maxPoints: number;
	normalized: number | null;
	complete: boolean;
};

export type RubricScore = {
	categories: CategoryScore[];
	unroundedTotal: number | null;
	total: number | null;
	maxPoints: number;
	complete: boolean;
	overridden: boolean;
};

export function appliedPhraseIds(
	categoryId: string,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]>
): Set<string> {
	const ids = new Set<string>();
	for (const item of selection?.items ?? []) {
		if (item.phraseId) ids.add(item.phraseId);
	}
	for (const annotations of Object.values(fileAnnotations)) {
		for (const annotation of annotations) {
			const phrase = annotationPhraseId(annotation);
			if (annotationCategoryId(annotation) === categoryId && phrase) {
				ids.add(phrase);
			}
		}
	}
	return ids;
}

export function categoryMax(category: RubricCategory): number {
	return category.gradeScale?.max ?? category.maxPoints;
}

export function categoryScoreMax(rubric: Rubric, category: RubricCategory): number {
	return rubric.type === 'matrix' && rubric.aggregation === 'average' ? 100 : categoryMax(category);
}

/**
 * Matrix cell scores are derived, never stored. Summed matrices use criterion points; averaged
 * matrices use the level percentage so small assignment maxima do not collapse adjacent levels.
 */
export function levelPoints(rubric: Rubric, category: RubricCategory, level: RubricLevel): number {
	const fraction =
		(rubric.columns ?? []).find((column) => column.id === level.columnId)?.fraction ?? 0;
	return rubric.aggregation === 'average'
		? fraction
		: Math.round((fraction / 100) * category.maxPoints);
}

export function gradeTotalMax(rubric: Rubric): number {
	if (rubric.aggregation === 'average') return rubric.outputMaxPoints ?? 0;
	return rubric.categories.reduce((sum, category) => sum + categoryMax(category), 0);
}

/**
 * Snaps a typed grade onto the values the scale can express: zero, or the grid counting down from
 * the maximum in steps. The backend refuses anything else.
 */
export function snapGradeToScale(raw: number, scale: GradeScale): number {
	const step = scale.step > 0 ? scale.step : 1;
	const clamped = Math.min(Math.max(Math.round(raw), 0), scale.max);
	const lowest = scale.max % step;
	if (clamped < lowest) return clamped * 2 < lowest ? 0 : lowest;
	return Math.min(lowest + Math.round((clamped - lowest) / step) * step, scale.max);
}

// A deduction category counts annotations even without a selection row, like the Kotlin kernel.
function deductionReviewed(
	category: RubricCategory,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]>
): boolean {
	return (
		selection?.reviewed === true ||
		(selection != null && selection.pointsOverride !== null) ||
		!isEmptyHtml(selection?.comment ?? '') ||
		(selection?.items ?? []).some((item) => item.phraseId != null || !isEmptyHtml(item.content)) ||
		Object.values(fileAnnotations).some((annotations) =>
			annotations.some(
				(annotation) =>
					annotationCategoryId(annotation) === category.id && !isEmptyAnnotation(annotation)
			)
		)
	);
}

/**
 * Completeness is defined as `categoryScore` producing points, never as a separate predicate:
 * the stepper must not mark a category done while the total is still null.
 */
export function categoryComplete(
	rubric: Rubric,
	category: RubricCategory,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]> = {}
): boolean {
	return categoryScore(rubric, category, selection, fileAnnotations).complete;
}

function categoryScore(
	rubric: Rubric,
	category: RubricCategory,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]> = {}
): CategoryScore {
	const maximum = categoryScoreMax(rubric, category);
	let points: number | null;
	if (selection?.grade !== null && selection?.grade !== undefined) {
		points = Math.min(Math.max(selection.grade, 0), maximum);
	} else if (selection?.pointsOverride !== null && selection?.pointsOverride !== undefined) {
		points = Math.min(Math.max(selection.pointsOverride, 0), maximum);
	} else if ((category.levels?.length ?? 0) > 0) {
		const level = category.levels?.find((candidate) => candidate.id === selection?.ratingId);
		points = level ? levelPoints(rubric, category, level) : null;
	} else if (category.gradeScale) {
		points = null;
	} else {
		if (!deductionReviewed(category, selection, fileAnnotations)) {
			points = null;
		} else {
			const applied = appliedPhraseIds(category.id, selection, fileAnnotations);
			const phrasePoints = category.phrases
				.filter((phrase) => applied.has(phrase.id))
				.reduce((sum, phrase) => sum + (phrase.points ?? 0), 0);
			points = Math.min(Math.max(category.maxPoints + phrasePoints, 0), category.maxPoints);
		}
	}
	return {
		categoryId: category.id,
		points,
		maxPoints: maximum,
		normalized: points === null ? null : points / maximum,
		complete: points !== null
	};
}

export function categoryPoints(
	rubric: Rubric,
	category: RubricCategory,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]> = {}
): number {
	return categoryScore(rubric, category, selection, fileAnnotations).points ?? 0;
}

export function categoryScoreLabel(
	rubric: Rubric,
	category: RubricCategory,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]> = {}
): { value: number | string; max: number } {
	const value = categoryScore(rubric, category, selection, fileAnnotations).points ?? '-';
	return { value, max: categoryScoreMax(rubric, category) };
}

export function scoreRubric(
	rubric: Rubric,
	selections: Record<string, CategorySelection>,
	fileAnnotations: Record<string, Annotation[]> = {},
	finalGrade?: number | null
): RubricScore {
	const maximum = gradeTotalMax(rubric);
	const categories = rubric.categories.map((category) =>
		categoryScore(rubric, category, selections[category.id], fileAnnotations)
	);
	if (finalGrade !== null && finalGrade !== undefined) {
		const total = Math.min(Math.max(finalGrade, 0), maximum);
		return {
			categories,
			unroundedTotal: total,
			total,
			maxPoints: maximum,
			complete: true,
			overridden: true
		};
	}
	if (categories.some((category) => !category.complete)) {
		return {
			categories,
			unroundedTotal: null,
			total: null,
			maxPoints: maximum,
			complete: false,
			overridden: false
		};
	}
	const unroundedTotal =
		rubric.aggregation === 'average'
			? maximum *
				(categories.reduce((sum, category) => sum + category.normalized!, 0) / categories.length)
			: categories.reduce((sum, category) => sum + category.points!, 0);
	return {
		categories,
		unroundedTotal,
		total: Math.min(Math.max(Math.round(unroundedTotal), 0), maximum),
		maxPoints: maximum,
		complete: true,
		overridden: false
	};
}

export function totalPoints(
	rubric: Rubric,
	selections: Record<string, CategorySelection>,
	fileAnnotations: Record<string, Annotation[]> = {},
	finalGrade?: number | null
): number {
	return scoreRubric(rubric, selections, fileAnnotations, finalGrade).total ?? 0;
}

export function localized(texts: LocalizedText, lang: string): string {
	return texts[lang] || texts.en || Object.values(texts).find((value) => value.trim() !== '') || '';
}

export function sameRubricStructure(left: Rubric, right: Rubric): boolean {
	return rubricStructure(left) === rubricStructure(right);
}

/** Mirrors the Kotlin `Rubric.structureFingerprint` field set so both stacks agree on wording-only drift. */
function rubricStructure(rubric: Rubric): string {
	return JSON.stringify({
		type: rubric.type,
		aggregation: rubric.aggregation,
		outputMaxPoints: rubric.outputMaxPoints ?? null,
		columns: [...(rubric.columns ?? [])]
			.map(({ id, fraction }) => ({ id, fraction }))
			.sort((a, b) => a.id.localeCompare(b.id)),
		categories: [...rubric.categories]
			.map((category) => ({
				id: category.id,
				maxPoints: category.maxPoints,
				gradeScale: category.gradeScale
					? { max: category.gradeScale.max, step: category.gradeScale.step }
					: null,
				levels: [...(category.levels ?? [])]
					.map(({ id, columnId }) => ({ id, columnId }))
					.sort((a, b) => a.id.localeCompare(b.id)),
				phrases: [...category.phrases]
					.map(({ id, points }) => ({ id, points }))
					.sort((a, b) => a.id.localeCompare(b.id))
			}))
			.sort((a, b) => a.id.localeCompare(b.id))
	});
}

export type RubricLanguage = string;

export function rubricLanguages(
	rubric: Rubric,
	configuredLanguages?: readonly string[]
): RubricLanguage[] {
	const authored = new Set<string>();
	const collect = (texts: LocalizedText | null | undefined) => {
		for (const [language, text] of Object.entries(texts ?? {})) {
			if (text.trim() !== '') authored.add(language);
		}
	};
	for (const category of rubric.categories) {
		collect(category.title);
		for (const level of category.levels ?? []) collect(level.descriptor);
		for (const phrase of category.phrases) {
			collect(phrase.text);
			collect(phrase.group);
		}
	}
	for (const column of rubric.columns ?? []) collect(column.title);
	const languages = configuredLanguages?.length ? configuredLanguages : [...authored];
	return [...new Set(languages)].filter((language) => authored.has(language));
}

export function preferredRubricLanguage(
	rubric: Rubric,
	preferred: readonly string[],
	fallback: string,
	configuredLanguages?: readonly string[]
): RubricLanguage {
	const available = rubricLanguages(rubric, configuredLanguages);
	const matching = preferred.find((language) => available.includes(language));
	if (matching) return matching;
	if (available.includes(fallback)) return fallback;
	return available[0] ?? 'en';
}
