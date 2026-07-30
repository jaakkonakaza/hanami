import { describe, expect, it } from 'vitest';
import { rebaseAplusUrl } from './url';

describe('rebaseAplusUrl', () => {
	it('uses the browser-facing origin without losing path details', () => {
		expect(
			rebaseAplusUrl('http://localhost:8000', 'http://plus:8000/files/1/main.py?download=1#source')
		).toBe('http://localhost:8000/files/1/main.py?download=1#source');
	});

	it('keeps the supplied URL when no override is configured', () => {
		expect(rebaseAplusUrl('', 'https://plus.example/files/1')).toBe('https://plus.example/files/1');
	});

	it('rejects unparseable and unsafe links', () => {
		expect(rebaseAplusUrl('', 'not a url')).toBe('');
		expect(rebaseAplusUrl('', 'javascript:alert(1)')).toBe('');
		expect(rebaseAplusUrl('', '//evil.example/file')).toBe('');
		expect(rebaseAplusUrl('javascript:alert(1)', 'https://plus.example/file')).toBe('');
	});
});
