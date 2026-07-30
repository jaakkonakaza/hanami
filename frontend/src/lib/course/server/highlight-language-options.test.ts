import { readFileSync } from 'node:fs';
import { describe, expect, test } from 'vitest';
import { highlightLanguageOptions } from './highlight-language-options.server';

describe('highlight language catalog', () => {
	test('matches the backend validation catalog', () => {
		const backendIds = readFileSync(
			new URL('../../../../../backend/src/main/resources/shiki-languages.txt', import.meta.url),
			'utf8'
		)
			.trim()
			.split('\n')
			.map((line) => line.split('\t', 1)[0]);
		const frontendIds = highlightLanguageOptions.map((option) => option.value).sort();

		expect(frontendIds).toEqual(backendIds);
	});
});
