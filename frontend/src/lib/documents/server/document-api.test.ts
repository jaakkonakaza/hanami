import { describe, expect, it, vi } from 'vitest';

vi.mock(import('$lib/server/config'), () => ({
	BACKEND_URL: 'http://backend.test',
	FRONTEND_SERVICE_SECRET: 'frontend-service-secret-with-32-bytes'
}));

import { testFetchContext } from '$lib/server/test-fixtures';
import {
	deleteDocument,
	findMyDocument,
	listDocuments,
	updateDocument
} from './document-api.server';

function failure() {
	return Response.json(
		{ code: 'forbidden', detail: 'Course access is required', requestId: 'backend-request' },
		{ status: 403, headers: { 'x-request-id': 'backend-request' } }
	);
}

describe('document API errors', () => {
	it('preserves typed backend failures for course documents', async () => {
		const ctx = testFetchContext(async () => failure(), 'session-id');

		await expect(listDocuments(ctx, 42)).rejects.toMatchObject({
			status: 403,
			body: {
				code: 'forbidden',
				detail: 'Course access is required',
				requestId: 'backend-request'
			}
		});
	});

	it('accepts an explicitly empty document collection', async () => {
		const ctx = testFetchContext(
			async () => Response.json({ items: [], nextCursor: null }),
			'session-id'
		);

		await expect(listDocuments(ctx, 42)).resolves.toEqual({ items: [], nextCursor: null });
	});

	it('loads a student-visible detail from the student-only endpoint', async () => {
		let requestedPathname: string | undefined;
		const shared = {
			id: 'Document0001',
			updatedAtMillis: 10,
			document: {
				encoding: 'hanami-markdown' as const,
				studentId: '7',
				title: 'Feedback',
				sharedWithStudent: true,
				blocks: [],
				fileAnnotations: {}
			}
		};
		const ctx = testFetchContext(async (request) => {
			requestedPathname = new URL(request instanceof Request ? request.url : String(request))
				.pathname;
			return Response.json(shared);
		}, 'session-id');

		await expect(findMyDocument(ctx, 42, shared.id)).resolves.toEqual(shared);
		expect(requestedPathname).toBe('/internal/frontend/courses/42/my/documents/Document0001');
	});

	it('normalizes a student-safe document into the stored document model', async () => {
		const response = {
			id: 'Document0001',
			updatedAtMillis: 10,
			document: {
				encoding: 'hanami-markdown' as const,
				studentId: '7',
				title: 'Feedback',
				sharedWithStudent: true,
				blocks: [
					{ type: 'comment' as const, id: 'Comment00001', content: 'Visible comment' },
					{
						type: 'file' as const,
						id: 'FileBlock001',
						ref: {
							weekId: 1,
							module: 'm',
							filename: 'f.py',
							exerciseId: 10,
							submissionId: 20
						}
					}
				],
				fileAnnotations: {
					'1/m/f.py@10:20': [
						{
							id: 'Annotate0001',
							region: { startLine: 3, startColumn: 2, endLine: 3, endColumn: 5 },
							markdown: 'Visible annotation',
							tone: 'note' as const,
							categoryId: 'Category0001'
						}
					]
				}
			}
		};
		const ctx = testFetchContext(async () => Response.json(response), 'session-id');

		await expect(findMyDocument(ctx, 42, response.id)).resolves.toEqual({
			...response,
			document: {
				...response.document,
				fileAnnotations: {
					'1/m/f.py@10:20': [
						{
							...response.document.fileAnnotations['1/m/f.py@10:20'][0],
							staffOnly: false
						}
					]
				}
			}
		});
	});

	it('rejects staff-only metadata returned by the student document endpoint', async () => {
		const response = {
			id: 'Document0001',
			updatedAtMillis: 10,
			document: {
				encoding: 'hanami-markdown',
				studentId: '7',
				title: 'Feedback',
				sharedWithStudent: true,
				blocks: [],
				fileAnnotations: {
					'1/m/f.py@10:20': [
						{
							id: 'Annotate0001',
							region: { startLine: 3 },
							markdown: 'Visible annotation',
							tone: 'note',
							staffOnly: false
						}
					]
				}
			}
		};
		const ctx = testFetchContext(
			async () => Response.json(response, { headers: { 'x-request-id': 'leaked-staff-only' } }),
			'session-id'
		);

		await expect(findMyDocument(ctx, 42, response.id)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'leaked-staff-only' }
		});
	});

	it('requires the publication state in student document responses', async () => {
		const response = {
			id: 'Document0001',
			updatedAtMillis: 10,
			document: {
				encoding: 'hanami-markdown',
				studentId: '7',
				title: 'Feedback',
				blocks: [],
				fileAnnotations: {}
			}
		};
		const ctx = testFetchContext(
			async () =>
				Response.json(response, { headers: { 'x-request-id': 'missing-publication-state' } }),
			'session-id'
		);

		await expect(findMyDocument(ctx, 42, response.id)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'missing-publication-state' }
		});
	});

	it('requires generated ids in document responses', async () => {
		const summary = {
			id: 'Document0001',
			studentId: 7,
			student: null,
			title: 'Feedback',
			commentCount: 1,
			sharedWithStudent: false,
			updatedAtMillis: 1
		};
		const valid = testFetchContext(
			async () => Response.json({ items: [summary], nextCursor: null }),
			'session-id'
		);
		const invalid = testFetchContext(
			async () =>
				Response.json(
					{ items: [{ ...summary, id: 'document-1' }], nextCursor: null },
					{ headers: { 'x-request-id': 'invalid-document-id' } }
				),
			'session-id'
		);

		await expect(listDocuments(valid, 42)).resolves.toEqual({
			items: [summary],
			nextCursor: null
		});
		await expect(listDocuments(invalid, 42)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'invalid-document-id' }
		});
	});

	it('requires a matching nullable student display in document summaries', async () => {
		const summary = {
			id: 'Document0001',
			studentId: 7,
			student: null,
			title: 'Feedback',
			commentCount: 1,
			sharedWithStudent: false,
			updatedAtMillis: 1
		};
		const { student: _student, ...withoutStudent } = summary;
		const omitted = testFetchContext(
			async () =>
				Response.json(
					{ items: [withoutStudent], nextCursor: null },
					{ headers: { 'x-request-id': 'omitted-student' } }
				),
			'session-id'
		);
		const mismatched = testFetchContext(
			async () =>
				Response.json(
					{
						items: [
							{
								...summary,
								student: {
									id: 8,
									username: 'student8',
									fullName: 'Student 8',
									tagSlugs: [],
									participantPageUrl: null
								}
							}
						],
						nextCursor: null
					},
					{ headers: { 'x-request-id': 'mismatched-student' } }
				),
			'session-id'
		);

		await expect(listDocuments(omitted, 42)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'omitted-student' }
		});
		await expect(listDocuments(mismatched, 42)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'mismatched-student' }
		});
	});

	it('preserves correlation when a successful response is malformed', async () => {
		const ctx = testFetchContext(
			async () =>
				Response.json(
					{ items: [{ id: 7 }], nextCursor: null },
					{ headers: { 'x-request-id': 'malformed-response' } }
				),
			'session-id'
		);

		await expect(listDocuments(ctx, 42)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'malformed-response' }
		});
	});

	it('forwards bounded filters, sort order and cursor to the unified endpoint', async () => {
		let requestedUrl: URL | undefined;
		const ctx = testFetchContext(async (request) => {
			requestedUrl = new URL(request instanceof Request ? request.url : String(request));
			return Response.json({ items: [], nextCursor: null });
		}, 'session-id');

		await listDocuments(ctx, 42, {
			studentId: 7,
			hasContent: true,
			sort: 'comments',
			direction: 'asc',
			limit: 25,
			cursor: 'opaque'
		});

		expect(requestedUrl?.pathname).toBe('/internal/frontend/courses/42/documents');
		expect(Object.fromEntries(requestedUrl?.searchParams ?? [])).toEqual({
			studentId: '7',
			hasContent: 'true',
			sort: 'comments',
			direction: 'asc',
			limit: '25',
			cursor: 'opaque'
		});
	});

	it('sends the expected document revision when deleting', async () => {
		let ifMatch: string | null = null;
		const ctx = testFetchContext(async (_request, init) => {
			ifMatch = new Headers(init?.headers).get('if-match');
			return new Response(null, { status: 204 });
		}, 'session-id');

		await expect(deleteDocument(ctx, 42, '7', 'Document0001', 123)).resolves.toBeUndefined();
		expect(ifMatch).toBe('"123"');
	});

	it('preserves correlation when an update omits its revision', async () => {
		const ctx = testFetchContext(
			async () => Response.json({}, { headers: { 'x-request-id': 'missing-revision' } }),
			'session-id'
		);

		await expect(
			updateDocument(
				ctx,
				42,
				'document-id',
				{
					encoding: 'hanami-markdown',
					studentId: '7',
					title: 'Feedback',
					blocks: [],
					fileAnnotations: {}
				},
				1
			)
		).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'missing-revision' }
		});
	});
});
