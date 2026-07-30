import { describe, expect, it } from 'vitest';
import {
	readBoundedResponseBytes,
	readBoundedResponseText,
	ResponseBodyTooLargeError
} from './bounded-response';

describe('bounded response reader', () => {
	it('reassembles chunks at the limit and releases the stream', async () => {
		const encoder = new TextEncoder();
		const response = new Response(
			new ReadableStream({
				start(controller) {
					controller.enqueue(encoder.encode('ab'));
					controller.enqueue(encoder.encode('cd'));
					controller.close();
				}
			})
		);

		await expect(readBoundedResponseText(response, 4)).resolves.toBe('abcd');
		expect(response.body?.locked).toBe(false);
	});

	it('rejects a declared oversized response without reading it', async () => {
		const response = new Response('small', { headers: { 'content-length': '100' } });

		await expect(readBoundedResponseBytes(response, 10)).rejects.toBeInstanceOf(
			ResponseBodyTooLargeError
		);
		expect(response.body?.locked).toBe(false);
	});

	it('accepts a declared response exactly at the byte limit', async () => {
		const response = new Response('four', { headers: { 'content-length': '4' } });
		await expect(readBoundedResponseText(response, 4)).resolves.toBe('four');
	});

	it('rejects a declared oversized response without a body', async () => {
		const response = new Response(null, { headers: { 'content-length': '100' } });
		await expect(readBoundedResponseBytes(response, 10)).rejects.toBeInstanceOf(
			ResponseBodyTooLargeError
		);
	});

	it('rejects an oversized chunked response and releases the stream', async () => {
		const response = new Response(
			new ReadableStream({
				start(controller) {
					controller.enqueue(new Uint8Array([1, 2]));
					controller.enqueue(new Uint8Array([3, 4]));
					controller.close();
				}
			})
		);

		await expect(readBoundedResponseBytes(response, 3)).rejects.toBeInstanceOf(
			ResponseBodyTooLargeError
		);
		expect(response.body?.locked).toBe(false);
	});

	it('supports empty bodies and strict UTF-8 decoding', async () => {
		await expect(readBoundedResponseBytes(new Response(null), 1)).resolves.toEqual(
			new Uint8Array()
		);
		await expect(
			readBoundedResponseText(new Response(new Uint8Array([0xff])), 1, true)
		).rejects.toThrow();
		await expect(readBoundedResponseText(new Response(new Uint8Array([0xff])), 1)).resolves.toBe(
			'\uFFFD'
		);
	});
});
