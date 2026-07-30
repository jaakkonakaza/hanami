import { describe, expect, it } from 'vitest';
import { anchorElementId, parseDeepLinkAnchor } from './deep-link';

describe('deep links', () => {
	it.each([
		['#a-comment-id', { kind: 'annotation', id: 'comment-id' }],
		['#c-block-id', { kind: 'comment', id: 'block-id' }],
		['#f-3%2FQuestPack%2Fquest.py%40126%3A23', { kind: 'file', id: '3/QuestPack/quest.py@126:23' }]
	] as const)('parses %s', (hash, anchor) => {
		expect(parseDeepLinkAnchor(hash)).toEqual(anchor);
	});

	it('uses the file key as the file card element id', () => {
		expect(anchorElementId({ kind: 'file', id: '3/QuestPack/quest.py@126:23' })).toBe(
			'3/QuestPack/quest.py@126:23'
		);
	});

	it('rejects untyped hashes', () => {
		expect(parseDeepLinkAnchor('#3/QuestPack/quest.py@126:23')).toBeNull();
	});
});
