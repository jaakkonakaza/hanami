import { describe, expect, it } from 'vitest';
import { parsePositiveRevision, parseStrongRevisionEtag } from './revision';

describe('revision parsing', () => {
	it.each([null, '', '0', '-1', '1x', '9007199254740992'])(
		'rejects invalid revision %s',
		(value) => {
			expect(parsePositiveRevision(value)).toBeNull();
		}
	);

	it.each([null, '', '1', 'W/"1"', '"0"', '"1""', '"9007199254740992"'])(
		'rejects invalid ETag %s',
		(value) => {
			expect(parseStrongRevisionEtag(value)).toBeNull();
		}
	);

	it('accepts canonical revisions', () => {
		expect(parsePositiveRevision('42')).toBe(42);
		expect(parseStrongRevisionEtag('"42"')).toBe(42);
	});
});
