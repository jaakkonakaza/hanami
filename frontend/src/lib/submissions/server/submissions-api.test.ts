import { describe, expect, it, vi } from 'vitest';
import {
	streamSubmissionArchive,
	validateSubmissionArchiveResponse
} from './submissions-api.server';
import { testFetchContext } from '$lib/server/test-fixtures';

function archiveResponse(headers: Record<string, string>): Response {
	return new Response('zip', { headers });
}

describe('submission archive transport', () => {
	it('uses the generated operation without buffering the archive', async () => {
		let requestedUrl = '';
		let requestedHeaders = new Headers();
		const upstreamBody = new ReadableStream<Uint8Array>();
		const archive = await streamSubmissionArchive(
			testFetchContext(async (input, init) => {
				requestedUrl = String(input);
				requestedHeaders = new Headers(init?.headers);
				return new Response(upstreamBody, {
					headers: {
						'Content-Type': 'application/zip',
						'Content-Disposition': 'attachment; filename="submission.zip"'
					}
				});
			}, 'session-id'),
			7,
			101,
			5002
		);

		expect(requestedUrl).toBe(
			'http://localhost:8088/internal/frontend/courses/7/grading/101/submissions/5002/archive'
		);
		expect(requestedHeaders.get('accept')).toBe('application/zip');
		expect(requestedHeaders.get('authorization')).toBe('Bearer session-id');
		expect(archive.body).toBe(upstreamBody);
		await archive.body.cancel();
	});

	it('accepts a bounded streaming ZIP response without buffering it', async () => {
		const response = archiveResponse({
			'content-type': 'application/zip',
			'content-disposition': 'attachment; filename="submission.zip"',
			'content-length': '3'
		});

		const archive = await validateSubmissionArchiveResponse(response.body!, response);
		expect(archive).toMatchObject({
			contentType: 'application/zip',
			contentDisposition: 'attachment; filename="submission.zip"',
			contentLength: 3
		});
		expect(await new Response(archive.body).text()).toBe('zip');
	});

	it.each([
		[
			'wrong media type',
			{ 'content-type': 'text/html', 'content-disposition': 'attachment; filename=x' }
		],
		[
			'inline disposition',
			{ 'content-type': 'application/zip', 'content-disposition': 'inline; filename=x' }
		],
		[
			'missing filename',
			{ 'content-type': 'application/zip', 'content-disposition': 'attachment' }
		],
		[
			'invalid length',
			{
				'content-type': 'application/zip',
				'content-disposition': 'attachment; filename=x',
				'content-length': '-1'
			}
		]
	] as const)('rejects %s before exposing the stream', async (_name, headers) => {
		const cancel = vi.fn(async () => undefined);
		const response = archiveResponse(headers);
		Object.defineProperty(response, 'body', { value: { cancel } });

		await expect(validateSubmissionArchiveResponse(response.body!, response)).rejects.toThrow(
			'invalid_backend_response'
		);
		expect(cancel).toHaveBeenCalledOnce();
	});

	it('does not expose a malformed backend request ID', async () => {
		const response = archiveResponse({
			'content-type': 'text/html',
			'content-disposition': 'attachment; filename=x',
			'x-request-id': 'line break'
		});

		await expect(validateSubmissionArchiveResponse(response.body!, response)).rejects.toMatchObject(
			{
				status: 502,
				body: { code: 'invalid_backend_response', requestId: undefined }
			}
		);
	});
});
