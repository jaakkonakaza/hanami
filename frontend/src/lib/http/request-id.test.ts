import { describe, expect, it, vi } from 'vitest';
import { requestIdOrCreate, safeRequestId } from './request-id';

describe('request IDs', () => {
	it('accepts the shared correlation format', () => {
		expect(safeRequestId('browser:request-1.2')).toBe('browser:request-1.2');
	});

	it.each(['', 'space separated', 'line\nbreak', 'x'.repeat(129)])(
		'rejects an unsafe request ID %j',
		(value) => {
			expect(safeRequestId(value)).toBeUndefined();
		}
	);

	it('replaces an unsafe request ID', () => {
		const randomUUID = vi
			.spyOn(crypto, 'randomUUID')
			.mockReturnValue('00000000-0000-4000-8000-000000000000');

		expect(requestIdOrCreate('unsafe value')).toBe('00000000-0000-4000-8000-000000000000');

		randomUUID.mockRestore();
	});
});
