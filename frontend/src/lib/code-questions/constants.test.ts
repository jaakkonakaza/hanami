import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { CODE_QUESTION_MAX_CURSOR_CHARS, CODE_QUESTION_MAX_LIST_PAGE_SIZE } from './constants';

const backendLimitsSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/codequestions/CodeQuestionModels.kt',
		import.meta.url
	),
	'utf8'
);

function backendLimit(name: string): number {
	const match = backendLimitsSource.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend code-question limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('code-question pagination limits', () => {
	it('pins the response page and cursor limits to the backend contract', () => {
		expect(CODE_QUESTION_MAX_LIST_PAGE_SIZE).toBe(backendLimit('MAX_LIST_PAGE_SIZE'));
		expect(CODE_QUESTION_MAX_CURSOR_CHARS).toBe(backendLimit('MAX_CURSOR_CHARS'));
	});
});
