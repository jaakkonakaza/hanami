import { describe, expect, test } from 'vitest';
import { highlightLanguageLabel, loadLowlightLanguages, lowlight } from '$lib/utils/lowlight';

describe('lowlight languages', () => {
	test('loads configured grammars and registers unsupported grammars as plain text', async () => {
		await loadLowlightLanguages(['kotlin', 'shellscript', 'svelte', 'typst']);

		expect(lowlight.registered('kotlin')).toBe(true);
		expect(lowlight.registered('shellscript')).toBe(true);
		expect(lowlight.registered('svelte')).toBe(true);
		expect(lowlight.registered('typst')).toBe(true);
		expect(JSON.stringify(lowlight.highlight('kotlin', 'fun main() = Unit'))).toContain(
			'hljs-keyword'
		);
	});

	test('formats language identifiers for the editor menu', () => {
		expect(highlightLanguageLabel('typescript')).toBe('TypeScript');
		expect(highlightLanguageLabel('objective-c')).toBe('Objective C');
	});
});
