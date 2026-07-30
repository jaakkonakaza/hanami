import { describe, expect, it, vi } from 'vitest';
import { handleError } from './hooks';

describe('client rendering errors', () => {
	it('correlates the safe browser error with the detailed console entry', async () => {
		const logged = vi.spyOn(console, 'error').mockImplementation(() => undefined);
		const cause = new Error('private rendering detail');
		const result = await handleError({
			error: cause,
			message: cause.message,
			status: 500,
			event: {
				params: {},
				route: { id: null },
				url: new URL('https://hanami.example/course')
			}
		});

		expect(result).toEqual({
			message: 'The page could not be rendered',
			requestId: expect.stringMatching(/^[0-9a-f-]{36}$/)
		});
		if (!result || !('requestId' in result)) throw new Error('request ID missing');
		expect(logged).toHaveBeenCalledWith(
			'Client rendering failed',
			expect.objectContaining({ requestId: result.requestId, error: cause })
		);
		logged.mockRestore();
	});
});
