import { readFileSync } from 'node:fs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { Document } from '$lib/documents/schema';
import type { Course } from '$lib/course/model/course';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';

const highlightState = vi.hoisted(() => ({
	active: 0,
	maxActive: 0,
	release: Promise.resolve()
}));

vi.mock(import('$lib/submissions/submission-content.server'), async (importOriginal) => ({
	...(await importOriginal()),
	loadInlineFileContent: vi.fn(async (_file, highlightLanguages) => {
		expect(highlightLanguages).toEqual(['python']);
		highlightState.active += 1;
		highlightState.maxActive = Math.max(highlightState.maxActive, highlightState.active);
		await highlightState.release;
		highlightState.active -= 1;
		return {
			code: { paletteId: 'test', palette: [], lines: [] },
			unchangedLines: [],
			kind: 'code' as const
		};
	})
}));

import {
	documentSubmissionRefs,
	loadSubmissionFiles,
	preloadDocumentFiles,
	preloadSubmission
} from './review-files.server';

const course: Course = {
	id: 1,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'TEACHER',
	available: true
};

afterEach(() => vi.useRealTimers());

describe('documentSubmissionRefs', () => {
	it('returns every referenced file for the selected submissions in document order', () => {
		const firstRef = {
			weekId: 1,
			module: 'one',
			filename: 'first.py',
			exerciseId: 10,
			submissionId: 100
		};
		const document: Document = {
			studentId: '5',
			title: 'Feedback',
			fileAnnotations: {},
			blocks: [
				{
					type: 'file',
					id: 'a',
					ref: firstRef
				},
				{
					type: 'file',
					id: 'b',
					ref: {
						weekId: 1,
						module: 'one',
						filename: 'sibling.py',
						exerciseId: 10,
						submissionId: 100
					}
				},
				{ type: 'comment', id: 'c', content: '<p>Comment</p>' }
			]
		};

		expect(documentSubmissionRefs(document)).toEqual([
			firstRef,
			document.blocks[1].type === 'file' ? document.blocks[1].ref : null
		]);
	});

	it('bounds the number of submissions selected for preload', () => {
		const document: Document = {
			studentId: '5',
			title: 'Feedback',
			fileAnnotations: {},
			blocks: Array.from({ length: 6 }, (_, index) => ({
				type: 'file' as const,
				id: String(index),
				ref: {
					weekId: 1,
					module: 'one',
					filename: `${index}.py`,
					exerciseId: index,
					submissionId: index
				}
			}))
		};

		expect(documentSubmissionRefs(document, 2).map((ref) => ref.submissionId)).toEqual([0, 1]);
	});

	it('keeps the bounded document preload alive until its submissions finish', async () => {
		vi.useFakeTimers();
		const fetch = vi.fn(async () => {
			await new Promise((resolve) => setTimeout(resolve, 500));
			return Response.json({
				id: 1,
				exerciseId: 1,
				maxPoints: 10,
				status: 'ready',
				grade: 0,
				submittedAt: null,
				submitterIds: [5],
				htmlUrl: 'https://aplus.test/submissions/1',
				feedbackHtml: '',
				tags: [],
				files: []
			});
		});
		const document: Document = {
			studentId: '5',
			title: 'Feedback',
			fileAnnotations: {},
			blocks: Array.from({ length: 4 }, (_, index) => ({
				type: 'file' as const,
				id: String(index),
				ref: {
					weekId: 1,
					module: 'one',
					filename: `${index}.py`,
					exerciseId: index,
					submissionId: index
				}
			}))
		};
		const preloaded = preloadDocumentFiles(
			{
				fetch: testFetch(fetch),
				cookies: testCookies('token'),
				...testRequestContext()
			},
			course,
			'',
			document
		);

		let settled = false;
		void preloaded.then(() => (settled = true));
		await vi.advanceTimersByTimeAsync(300);
		expect(settled).toBe(false);

		await vi.advanceTimersByTimeAsync(700);

		await expect(preloaded).resolves.toEqual([]);
		expect(fetch).toHaveBeenCalledTimes(4);
	});

	it('cancels a submission preload with its request', async () => {
		const request = new AbortController();
		const fetch = vi.fn(
			(_input: string | URL | Request, init?: RequestInit): Promise<Response> =>
				new Promise((_, reject) => {
					const signal = init?.signal;
					if (signal?.aborted) {
						reject(signal.reason);
						return;
					}
					signal?.addEventListener('abort', () => reject(signal.reason), { once: true });
				})
		);
		const preloaded = preloadSubmission(
			{
				fetch: testFetch(fetch),
				cookies: testCookies('token'),
				requestId: 'test-request',
				signal: request.signal
			},
			course,
			'',
			{ weekId: 1, module: 'one', filename: 'one.py', exerciseId: 1, submissionId: 1 }
		);

		request.abort(new Error('request cancelled'));

		await expect(preloaded).rejects.toThrow('request cancelled');
		expect(fetch).toHaveBeenCalledOnce();
	});
});

describe('loadSubmissionFiles', () => {
	it('consumes the shared backend submission contract', async () => {
		const bundle = JSON.parse(
			readFileSync(
				new URL('../../../../../test-fixtures/contracts/submission-content.json', import.meta.url),
				'utf8'
			)
		);
		const loaded = await loadSubmissionFiles(
			{
				fetch: testFetch(async () => Response.json(bundle)),
				cookies: testCookies('token'),
				...testRequestContext()
			},
			course,
			'https://plus.example',
			{ weekId: 10, module: 'HelloModule', exerciseId: 100, submissionId: 501 }
		);

		expect(loaded).toHaveLength(1);
		expect(loaded[0]).toMatchObject({
			filename: 'hello.py',
			grade: 8,
			maxPoints: 10,
			submissionTags: ['pair']
		});
	});

	it('highlights only the requested submission file', async () => {
		const files = ['first.py', 'second.py'].map((filename) => ({
			filename,
			preview: 'INLINE' as const,
			contentBase64: 'cHJpbnQoMSk=',
			downloadUrl: `https://aplus.test/files/${filename}`,
			downloadKind: 'FILE' as const,
			previewReason: null,
			unchangedLines: [],
			matchesTemplate: false
		}));
		const loaded = await loadSubmissionFiles(
			{
				fetch: testFetch(async () =>
					Response.json({
						id: 1,
						exerciseId: 2,
						maxPoints: 10,
						status: 'ready',
						grade: 0,
						submittedAt: null,
						submitterIds: [5],
						htmlUrl: 'https://aplus.test/submissions/1',
						feedbackHtml: '<p>Passed</p>',
						tags: [],
						files
					})
				),
				cookies: testCookies('token'),
				...testRequestContext()
			},
			course,
			'https://aplus.test',
			{ weekId: 1, module: 'module', exerciseId: 2, submissionId: 1 },
			undefined,
			['second.py']
		);

		expect(loaded.map((file) => file.filename)).toEqual(['second.py']);
		expect(loaded[0].aplusFeedback).toContain('<p>Passed</p>');
		expect(loaded[0].aplusFeedback).not.toContain('<script>');
	});

	it('loads every file in a submission with one backend request', async () => {
		const files = ['first.py', 'second.py'].map((filename) => ({
			filename,
			preview: 'INLINE' as const,
			contentBase64: 'cHJpbnQoMSk=',
			downloadUrl: `https://aplus.test/files/${filename}`,
			downloadKind: 'FILE' as const,
			previewReason: null,
			unchangedLines: [],
			matchesTemplate: false
		}));
		const fetch = vi.fn(async () =>
			Response.json({
				id: 1,
				exerciseId: 2,
				maxPoints: 10,
				status: 'ready',
				grade: 0,
				submittedAt: null,
				submitterIds: [5],
				htmlUrl: 'https://aplus.test/submissions/1',
				feedbackHtml: '',
				tags: [],
				files
			})
		);

		const loaded = await loadSubmissionFiles(
			{
				fetch: testFetch(fetch),
				cookies: testCookies('token'),
				...testRequestContext()
			},
			course,
			'https://aplus.test',
			{ weekId: 1, module: 'module', exerciseId: 2, submissionId: 1 }
		);

		expect(loaded.map((file) => file.filename)).toEqual(['first.py', 'second.py']);
		expect(fetch).toHaveBeenCalledOnce();
	});

	it('loads expanded archive entries when the requested name is the outer archive', async () => {
		const files = ['src/main.py', 'docs/design.md'].map((filename) => ({
			filename,
			preview: 'INLINE' as const,
			contentBase64: 'cHJpbnQoMSk=',
			downloadUrl: 'https://aplus.test/files/submission.zip',
			downloadKind: 'ARCHIVE' as const,
			previewReason: null,
			unchangedLines: [],
			matchesTemplate: false
		}));
		const loaded = await loadSubmissionFiles(
			{
				fetch: testFetch(async () =>
					Response.json({
						id: 1,
						exerciseId: 2,
						maxPoints: 10,
						status: 'ready',
						grade: 0,
						submittedAt: null,
						submitterIds: [5],
						htmlUrl: 'https://aplus.test/submissions/1',
						feedbackHtml: '',
						tags: [],
						files
					})
				),
				cookies: testCookies('token'),
				...testRequestContext()
			},
			course,
			'https://aplus.test',
			{ weekId: 1, module: 'module', exerciseId: 2, submissionId: 1 },
			undefined,
			['submission.zip']
		);

		expect(loaded.map((file) => file.filename)).toEqual(['src/main.py', 'docs/design.md']);
	});

	it('bounds concurrent file highlighting', async () => {
		let releaseHighlights = () => {};
		highlightState.active = 0;
		highlightState.maxActive = 0;
		highlightState.release = new Promise<void>((resolve) => {
			releaseHighlights = resolve;
		});
		const files = Array.from({ length: 12 }, (_, index) => ({
			filename: `${index}.ts`,
			preview: 'INLINE' as const,
			contentBase64: 'Y29uc29sZS5sb2coMSk=',
			downloadUrl: `https://aplus.test/files/${index}`,
			downloadKind: 'FILE' as const,
			previewReason: null,
			unchangedLines: [],
			matchesTemplate: false
		}));
		const response = Response.json({
			id: 1,
			exerciseId: 2,
			maxPoints: 10,
			status: 'ready',
			grade: 0,
			submittedAt: null,
			submitterIds: [5],
			htmlUrl: 'https://aplus.test/submissions/1',
			feedbackHtml: '',
			tags: [],
			files
		});
		const loaded = loadSubmissionFiles(
			{
				fetch: testFetch(async () => response),
				cookies: testCookies('token'),
				...testRequestContext()
			},
			course,
			'https://aplus.test',
			{ weekId: 1, module: 'module', exerciseId: 2, submissionId: 1 }
		);

		await vi.waitFor(() => expect(highlightState.active).toBe(4));
		expect(highlightState.maxActive).toBe(4);
		releaseHighlights();

		await expect(loaded).resolves.toHaveLength(12);
		expect(highlightState.maxActive).toBe(4);
	});
});
