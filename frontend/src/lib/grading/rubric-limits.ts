import type { LocalizedText, Rubric } from '$lib/grading/rubric-model';

/** The bounded rubric wire contract, pinned to Kotlin by rubric-limit-parity.test.ts. */
export const RUBRIC_LIMITS = {
	bytes: 500_000,
	categories: 100,
	columns: 20,
	phrases: 1_000,
	levels: 2_000,
	localizedVariants: 20,
	localizedValueChars: 8_000,
	textChars: 250_000,
	titleChars: 500,
	idChars: 128
} as const;

export type RubricLimitViolation =
	| 'bytes'
	| 'categories'
	| 'columns'
	| 'phrases'
	| 'levels'
	| 'localized-variants'
	| 'localized-value-chars'
	| 'text-chars'
	| 'title-chars'
	| 'id-chars';

function localizedValues(rubric: Rubric): LocalizedText[] {
	return [
		...(rubric.columns ?? []).map((column) => column.title),
		...rubric.categories.flatMap((category) => [
			category.title,
			...(category.levels ?? []).map((level) => level.descriptor),
			...category.phrases.flatMap((phrase) => [
				phrase.text,
				...(phrase.group ? [phrase.group] : [])
			])
		])
	];
}

/**
 * Mirrors kotlinx-serialization's default encoding: a property equal to its declared default is
 * omitted (`maxPoints` at 0, `points`/`gradeScale`/`group` at null, `tone` at "note", `phrases`/
 * `levels`/`columns`/`outputMaxPoints` at their empty/null default). Key order does not affect the
 * byte count, so this need not mirror Kotlin's declaration order. Exported so tests can assert on
 * which keys survive, not only on the resulting byte count.
 */
export function encodedRubric(rubric: Rubric): unknown {
	const encoded: Record<string, unknown> = {
		title: rubric.title,
		type: rubric.type,
		aggregation: rubric.aggregation,
		categories: rubric.categories.map((category) => {
			const value: Record<string, unknown> = {
				id: category.id,
				title: category.title
			};
			if (category.maxPoints !== 0) value.maxPoints = category.maxPoints;
			if (category.phrases.length > 0) {
				value.phrases = category.phrases.map((phrase) => {
					const encodedPhrase: Record<string, unknown> = {
						id: phrase.id,
						text: phrase.text
					};
					if (phrase.points != null) encodedPhrase.points = phrase.points;
					if (phrase.tone != null && phrase.tone !== 'note') encodedPhrase.tone = phrase.tone;
					if (phrase.group != null) encodedPhrase.group = phrase.group;
					return encodedPhrase;
				});
			}
			if (category.gradeScale != null) value.gradeScale = category.gradeScale;
			if ((category.levels?.length ?? 0) > 0) value.levels = category.levels;
			return value;
		})
	};
	if (rubric.outputMaxPoints != null) encoded.outputMaxPoints = rubric.outputMaxPoints;
	if ((rubric.columns?.length ?? 0) > 0) encoded.columns = rubric.columns;
	return encoded;
}

export function rubricEncodedBytes(rubric: Rubric): number {
	return new TextEncoder().encode(JSON.stringify(encodedRubric(rubric))).byteLength;
}

export function rubricLimitViolations(rubric: Rubric): Set<RubricLimitViolation> {
	const violations = new Set<RubricLimitViolation>();
	const localized = localizedValues(rubric);
	const phrases = rubric.categories.reduce((total, category) => total + category.phrases.length, 0);
	const levels = rubric.categories.reduce(
		(total, category) => total + (category.levels?.length ?? 0),
		0
	);
	const textChars =
		rubric.title.length +
		localized.reduce(
			(total, value) =>
				total + Object.values(value).reduce((subtotal, text) => subtotal + text.length, 0),
			0
		);
	const ids = [
		...(rubric.columns ?? []).map((column) => column.id),
		...rubric.categories.flatMap((category) => [
			category.id,
			...(category.levels ?? []).map((level) => level.id),
			...category.phrases.map((phrase) => phrase.id)
		])
	];

	if (rubric.title.length > RUBRIC_LIMITS.titleChars) violations.add('title-chars');
	if (rubric.categories.length > RUBRIC_LIMITS.categories) violations.add('categories');
	if ((rubric.columns?.length ?? 0) > RUBRIC_LIMITS.columns) violations.add('columns');
	if (phrases > RUBRIC_LIMITS.phrases) violations.add('phrases');
	if (levels > RUBRIC_LIMITS.levels) violations.add('levels');
	if (localized.some((value) => Object.keys(value).length > RUBRIC_LIMITS.localizedVariants)) {
		violations.add('localized-variants');
	}
	if (
		localized.some((value) =>
			Object.values(value).some((text) => text.length > RUBRIC_LIMITS.localizedValueChars)
		)
	) {
		violations.add('localized-value-chars');
	}
	if (textChars > RUBRIC_LIMITS.textChars) violations.add('text-chars');
	if (ids.some((id) => id.length > RUBRIC_LIMITS.idChars)) violations.add('id-chars');
	if (rubricEncodedBytes(rubric) > RUBRIC_LIMITS.bytes) violations.add('bytes');
	return violations;
}
