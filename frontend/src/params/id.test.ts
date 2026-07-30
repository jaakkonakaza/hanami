import { describe, expect, it } from 'vitest';
import { match } from './id';

describe('id route matcher', () => {
	it.each(['1', String(Number.MAX_SAFE_INTEGER)])('accepts positive safe id %s', (value) => {
		expect(match(value)).toBe(true);
	});

	it.each(['', '0', '-1', '1.5', '01', String(Number.MAX_SAFE_INTEGER + 1), 'grading'])(
		'rejects invalid id %s',
		(value) => {
			expect(match(value)).toBe(false);
		}
	);
});
