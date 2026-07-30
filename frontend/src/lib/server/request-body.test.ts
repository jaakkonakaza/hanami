import { describe, expect, it } from 'vitest';
import { readBoundedJson, readBoundedRequestText, RequestBodyTooLargeError } from './request-body';

describe('bounded request bodies', () => {
	it('rejects dishonest and chunked oversized bodies before buffering them', async () => {
		await expect(
			readBoundedRequestText(
				new Request('https://hanami.example', {
					method: 'POST',
					headers: { 'content-length': '100' },
					body: 'small'
				}),
				10
			)
		).rejects.toBeInstanceOf(RequestBodyTooLargeError);

		await expect(
			readBoundedRequestText(
				new Request('https://hanami.example', {
					method: 'POST',
					body: new Blob(['12345', '67890'])
				}),
				8
			)
		).rejects.toBeInstanceOf(RequestBodyTooLargeError);
	});

	it('returns parsed JSON only for bounded valid UTF-8 JSON', async () => {
		await expect(
			readBoundedJson(
				new Request('https://hanami.example', { method: 'POST', body: '{"ok":true}' }),
				32
			)
		).resolves.toEqual({ ok: true });
		await expect(
			readBoundedJson(new Request('https://hanami.example', { method: 'POST', body: '{' }), 32)
		).resolves.toBeNull();
		await expect(
			readBoundedJson(
				new Request('https://hanami.example', {
					method: 'POST',
					body: new Uint8Array([0xff])
				}),
				32
			)
		).resolves.toBeNull();
	});

	it.each(['invalid', '-1', '1.5'])('rejects an invalid declared length of %s', async (length) => {
		await expect(
			readBoundedRequestText(
				new Request('https://hanami.example', {
					method: 'POST',
					headers: { 'content-length': length },
					body: '{}'
				}),
				32
			)
		).resolves.toBeNull();
	});
});
