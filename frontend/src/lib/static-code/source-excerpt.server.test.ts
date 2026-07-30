import { describe, expect, it } from 'vitest';
import { renderSourceExcerpt } from './source-excerpt.server';

describe('renderSourceExcerpt', () => {
	it('restores absolute line numbers and the selected column range', async () => {
		const block = await renderSourceExcerpt(
			{
				firstLine: 10,
				text: ['before()', 'selected()', 'after()'].join('\n'),
				sourceLanguage: 'python',
				truncatedBefore: true,
				truncatedAfter: true
			},
			{ startLine: 11, startColumn: 2, endLine: 11, endColumn: 5 }
		);

		expect(block?.lines.map(({ line }) => line)).toEqual([10, 11, 12]);
		expect(
			block?.lines
				.flatMap(({ tokens }) => tokens)
				.filter(({ highlighted }) => highlighted)
				.map(({ text }) => text)
				.join('')
		).toBe('ele');
	});

	it('returns no code view for a stale excerpt that no longer covers its annotation', async () => {
		await expect(
			renderSourceExcerpt({ firstLine: 1, text: 'only line' }, { startLine: 2 })
		).resolves.toBeNull();
	});
});
