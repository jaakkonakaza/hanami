import { describe, expect, it } from 'vitest';
import {
	highlightToLines,
	langForFilename,
	normalizeHighlightLanguage
} from '$lib/server/highlighter';

describe('normalizeHighlightLanguage', () => {
	it('maps common fenced-code aliases to loaded grammars', () => {
		expect(normalizeHighlightLanguage('javascript')).toBe('javascript');
		expect(normalizeHighlightLanguage('typescript')).toBe('typescript');
		expect(normalizeHighlightLanguage('sh')).toBe('shellscript');
		expect(normalizeHighlightLanguage('shell')).toBe('shellscript');
		expect(normalizeHighlightLanguage('py')).toBe('python');
	});
});

describe('langForFilename', () => {
	it('maps known extensions', async () => {
		const configured = ['scala', 'python', 'javascript', 'typescript', 'shellscript'];
		await expect(langForFilename('HelloScala.scala', configured)).resolves.toBe('scala');
		await expect(langForFilename('worksheet.sc', configured)).resolves.toBe('scala');
		await expect(langForFilename('functions.py', configured)).resolves.toBe('python');
		await expect(langForFilename('functions.js', configured)).resolves.toBe('javascript');
		await expect(langForFilename('main.ts', configured)).resolves.toBe('typescript');
		await expect(langForFilename('run.sh', configured)).resolves.toBe('shellscript');
	});

	it('is case insensitive on the extension', async () => {
		await expect(langForFilename('Main.SCALA', ['scala'])).resolves.toBe('scala');
	});

	it('recognizes configured aliases and extensionless filenames', async () => {
		await expect(langForFilename('src/Main.kt', ['kotlin'])).resolves.toBe('kotlin');
		await expect(langForFilename('Dockerfile', ['docker'])).resolves.toBe('docker');
		await expect(langForFilename('Makefile', ['make'])).resolves.toBe('make');
	});

	it('uses grammar filename metadata and common native extensions', async () => {
		await expect(langForFilename('main.cc', ['cpp'])).resolves.toBe('cpp');
		await expect(langForFilename('vector.hpp', ['cpp'])).resolves.toBe('cpp');
		await expect(langForFilename('main.mm', ['objective-cpp'])).resolves.toBe('objective-cpp');
		await expect(langForFilename('home/.ssh/config', ['ssh-config'])).resolves.toBe('ssh-config');
	});

	it('falls back to plaintext for unknown or disabled languages', async () => {
		await expect(langForFilename('report.pdf', ['python'])).resolves.toBe('text');
		await expect(langForFilename('main.py', ['scala'])).resolves.toBe('text');
		await expect(langForFilename('main.py', [])).resolves.toBe('text');
	});
});

describe('highlightToLines', () => {
	it('includes every configurable code palette', async () => {
		const highlighted = await highlightToLines({ code: 'package main', lang: 'go' });
		const [line] = highlighted.lines;

		expect(line.tokens.length).toBeGreaterThan(0);
		for (const token of line.tokens) {
			const style = highlighted.palette[token.style];
			expect(style.colorLight).toMatch(/^#/);
			expect(style.colorDark).toMatch(/^#/);
			expect(style.colorGithubLight).toMatch(/^#/);
			expect(style.colorGithubDark).toMatch(/^#/);
			expect(style.colorCatppuccinLatte).toMatch(/^#/);
			expect(style.colorCatppuccinMocha).toMatch(/^#/);
		}
	});

	it('stores repeated token colors once in a compact palette', async () => {
		const source = Array.from(
			{ length: 100 },
			(_, index) => `const value${index} = ${index};`
		).join('\n');
		const highlighted = await highlightToLines({ code: source, lang: 'typescript' });
		const tokenCount = highlighted.lines.reduce((total, line) => total + line.tokens.length, 0);
		const expanded = highlighted.lines.map((line) => ({
			...line,
			tokens: line.tokens.map((token) => ({
				text: token.text,
				...highlighted.palette[token.style]
			}))
		}));

		expect(tokenCount).toBeGreaterThan(highlighted.palette.length * 10);
		expect(highlighted.palette.length).toBeLessThan(20);
		expect(JSON.stringify(highlighted).length).toBeLessThan(JSON.stringify(expanded).length / 2);
	});
});
