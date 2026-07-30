import { describe, expect, it } from 'vitest';
import { gunzipSync } from 'node:zlib';
import { compressResponse } from './compression';

describe('compressResponse', () => {
	it('gzips compressible responses and preserves cache variance', async () => {
		const source = '<main>' + 'repeated content '.repeat(500) + '</main>';
		const response = compressResponse(
			new Request('https://hanami.test/page', { headers: { 'accept-encoding': 'br, gzip' } }),
			new Response(source, {
				headers: { 'content-type': 'text/html; charset=utf-8', vary: 'Cookie' }
			})
		);

		expect(response.headers.get('content-encoding')).toBe('gzip');
		expect(response.headers.get('content-length')).toBeNull();
		expect(response.headers.get('vary')).toBe('Cookie, Accept-Encoding');
		const compressed = Buffer.from(await response.arrayBuffer());
		expect(gunzipSync(compressed).toString()).toBe(source);
		expect(compressed.length).toBeLessThan(source.length / 10);
	});

	it('varies uncompressed responses and leaves encoded responses untouched', () => {
		const plain = new Response('x'.repeat(2000), { headers: { 'content-type': 'text/plain' } });
		const uncompressed = compressResponse(new Request('https://hanami.test'), plain);
		expect(uncompressed.headers.get('content-encoding')).toBeNull();
		expect(uncompressed.headers.get('vary')).toBe('Accept-Encoding');

		const encoded = new Response('x'.repeat(2000), {
			headers: { 'content-type': 'text/plain', 'content-encoding': 'br' }
		});
		expect(
			compressResponse(
				new Request('https://hanami.test', { headers: { 'accept-encoding': 'gzip' } }),
				encoded
			)
		).toBe(encoded);
	});

	it('leaves streamed SvelteKit page responses uncompressed', () => {
		const response = new Response('x'.repeat(2000), {
			headers: {
				'content-type': 'text/html',
				'x-sveltekit-page': 'true'
			}
		});

		expect(
			compressResponse(
				new Request('https://hanami.test', { headers: { 'accept-encoding': 'gzip' } }),
				response
			)
		).toBe(response);
	});

	it('honors explicit gzip rejection over a wildcard', () => {
		const source = new Response('x'.repeat(2000), { headers: { 'content-type': 'text/plain' } });
		const response = compressResponse(
			new Request('https://hanami.test', {
				headers: { 'accept-encoding': 'gzip; q=0.00, *;q=1' }
			}),
			source
		);

		expect(response.headers.get('content-encoding')).toBeNull();
		expect(response.headers.get('vary')).toBe('Accept-Encoding');
	});
});
