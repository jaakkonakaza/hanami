import { describe, expect, it } from 'vitest';
import { ResponseBodyTooLargeError } from '$lib/http/bounded-response';
import { parseSigninSuccess } from './signin-response';

describe('sign-in response validation', () => {
	it('accepts the owned success contract', async () => {
		await expect(
			parseSigninSuccess(Response.json({ ok: true, redirect: '/course/grading' }))
		).resolves.toEqual({ ok: true, redirect: '/course/grading' });
	});

	it('reassembles chunked success bodies and releases the stream', async () => {
		const encoder = new TextEncoder();
		const response = new Response(
			new ReadableStream({
				start(controller) {
					controller.enqueue(encoder.encode('{"ok":true,'));
					controller.enqueue(encoder.encode('"redirect":"/grading"}'));
					controller.close();
				}
			}),
			{ headers: { 'content-type': 'application/json; charset=utf-8' } }
		);

		await expect(parseSigninSuccess(response)).resolves.toEqual({ ok: true, redirect: '/grading' });
		expect(response.body?.locked).toBe(false);
	});

	it('accepts the byte limit and rejects the next byte', async () => {
		const prefix = '{"ok":true,"redirect":"';
		const suffix = '"}';
		const exact = `${prefix}${'x'.repeat(4 * 1024 - prefix.length - suffix.length)}${suffix}`;
		await expect(
			parseSigninSuccess(new Response(exact, { headers: { 'content-type': 'application/json' } }))
		).resolves.toEqual({
			ok: true,
			redirect: 'x'.repeat(4 * 1024 - prefix.length - suffix.length)
		});

		const oversized = new Response(`${exact} `, {
			headers: { 'content-type': 'application/json' }
		});
		await expect(parseSigninSuccess(oversized)).rejects.toMatchObject({
			message: 'Sign-in returned an oversized response',
			cause: expect.any(ResponseBodyTooLargeError)
		});
		expect(oversized.body?.locked).toBe(false);
	});

	it('rejects absent bodies and invalid UTF-8 with stable errors', async () => {
		await expect(
			parseSigninSuccess(new Response(null, { headers: { 'content-type': 'application/json' } }))
		).rejects.toThrow('Sign-in returned an empty response');
		const invalidUtf8 = new Uint8Array([
			...new TextEncoder().encode('{"ok":true,"redirect":"'),
			0xff,
			...new TextEncoder().encode('"}')
		]);
		await expect(
			parseSigninSuccess(
				new Response(invalidUtf8, { headers: { 'content-type': 'application/json' } })
			)
		).rejects.toMatchObject({
			message: 'Sign-in returned malformed JSON',
			cause: expect.any(TypeError)
		});
	});

	it.each([
		[
			'wrong content type',
			new Response('{"ok":true}', { headers: { 'content-type': 'text/plain' } }),
			'Sign-in returned an invalid response'
		],
		['wrong schema', Response.json({ ok: 'yes' }), 'Invalid type']
	] as const)('rejects a response with the %s', async (_name, response, message) => {
		await expect(parseSigninSuccess(response)).rejects.toThrow(message);
	});

	it('uses the safe response error when content type is missing', async () => {
		await expect(parseSigninSuccess(new Response(null))).rejects.toThrow(
			'Sign-in returned an invalid response'
		);
	});

	it('uses the stable malformed JSON error', async () => {
		await expect(
			parseSigninSuccess(new Response('{', { headers: { 'content-type': 'application/json' } }))
		).rejects.toThrow('Sign-in returned malformed JSON');
	});
});
