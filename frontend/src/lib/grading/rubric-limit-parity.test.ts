import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { RUBRIC_LIMITS } from './rubric-limits';

const backendRubricSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/grading/Rubric.kt', import.meta.url),
	'utf8'
);

function kotlinLimit(name: string): number {
	const match = backendRubricSource.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend rubric limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('frontend and backend rubric limit parity', () => {
	it('pins every cross-language storage budget', () => {
		expect(RUBRIC_LIMITS).toEqual({
			bytes: kotlinLimit('MAX_RUBRIC_BYTES'),
			categories: kotlinLimit('MAX_RUBRIC_CATEGORIES'),
			columns: kotlinLimit('MAX_RUBRIC_COLUMNS'),
			phrases: kotlinLimit('MAX_RUBRIC_PHRASES'),
			levels: kotlinLimit('MAX_RUBRIC_LEVELS'),
			localizedVariants: kotlinLimit('MAX_RUBRIC_LOCALIZED_VARIANTS'),
			localizedValueChars: kotlinLimit('MAX_RUBRIC_LOCALIZED_VALUE_CHARS'),
			textChars: kotlinLimit('MAX_RUBRIC_TEXT_CHARS'),
			titleChars: kotlinLimit('MAX_RUBRIC_TITLE_CHARS'),
			idChars: kotlinLimit('MAX_RUBRIC_ID_CHARS')
		});
	});
});
