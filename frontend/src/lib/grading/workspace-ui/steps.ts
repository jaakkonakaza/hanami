import type { Annotation } from '$lib/annotations/annotations';
import type { Rubric, RubricCategory, RubricPhrase } from '$lib/grading/rubric-model';
import { categoryComplete, localized, type CategorySelection } from '$lib/grading/rubric';

export { gradeTotalMax } from '$lib/grading/rubric';

export type GradingStep =
	| { kind: 'category'; index: number; category: RubricCategory }
	| { kind: 'finalize'; index: number };

export function buildSteps(rubric: Rubric): GradingStep[] {
	const steps: GradingStep[] = rubric.categories.map((category, index) => ({
		kind: 'category' as const,
		index,
		category
	}));
	steps.push({ kind: 'finalize', index: steps.length });
	return steps;
}

export function categoryDone(
	rubric: Rubric,
	category: RubricCategory,
	selection: CategorySelection | undefined,
	fileAnnotations: Record<string, Annotation[]> = {}
): boolean {
	return categoryComplete(rubric, category, selection, fileAnnotations);
}

export type PhraseGroup = { label: string | null; phrases: RubricPhrase[] };

/**
 * A category's phrases in display order: ungrouped first, then groups in
 * first-appearance order.
 */
export function phraseGroups(category: RubricCategory, lang: string): PhraseGroup[] {
	const ungrouped: PhraseGroup = { label: null, phrases: [] };
	const grouped: PhraseGroup[] = [];
	for (const phrase of category.phrases) {
		const label = phrase.group ? localized(phrase.group, lang) : '';
		if (!label) {
			ungrouped.phrases.push(phrase);
			continue;
		}
		let group = grouped.find((candidate) => candidate.label === label);
		if (!group) {
			group = { label, phrases: [] };
			grouped.push(group);
		}
		group.phrases.push(phrase);
	}
	return ungrouped.phrases.length > 0 ? [ungrouped, ...grouped] : grouped;
}

/** Clamp a ?step= query value to a valid step index (default 0). */
export function clampStep(raw: string | null, stepCount: number): number {
	const parsed = Number(raw);
	if (!Number.isInteger(parsed)) return 0;
	return Math.max(0, Math.min(stepCount - 1, parsed));
}
