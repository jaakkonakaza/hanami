import { describe, expect, it } from 'vitest';
import { normalizeEditorLink } from './editor-link';

describe('normalizeEditorLink', () => {
	it('normalizes web and email links', () => {
		expect(normalizeEditorLink('example.com/guide')).toBe('https://example.com/guide');
		expect(normalizeEditorLink('https://example.com/guide')).toBe('https://example.com/guide');
		expect(normalizeEditorLink('mailto:teacher@example.com')).toBe('mailto:teacher@example.com');
	});

	it.each([
		'',
		'not a url',
		'javascript:alert(1)',
		'data:text/html,test',
		'https://user@example.com'
	])('rejects %j', (value) => expect(normalizeEditorLink(value)).toBeNull());
});
