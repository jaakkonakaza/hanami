import { describe, expect, it } from 'vitest';
import { positivePathId } from './path-parameters';

describe('positivePathId', () => {
	it('accepts positive safe integers', () => {
		expect(positivePathId('1')).toBe(1);
		expect(positivePathId(String(Number.MAX_SAFE_INTEGER))).toBe(Number.MAX_SAFE_INTEGER);
	});

	it.each(['', '0', '-1', '+1', '01', '1.5', '1e3', ' 1', '1 ', '9007199254740992'])(
		'rejects %j',
		(value) => {
			expect(() => positivePathId(value)).toThrow(TypeError);
		}
	);
});
