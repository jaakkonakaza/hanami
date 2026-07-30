import { describe, expect, it, vi } from 'vitest';
import { fileKey, parseFileKey, type FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from './review-files';
import { ReviewFileCache } from './review-file-cache.svelte';
import { deferred, extraBest, helloBest, loadedFilesFor, utilBest } from './test-fixtures';

describe('ReviewFileCache', () => {
	it('loads only the requested filenames from a submission', async () => {
		const gate = deferred<void>();
		const loadFiles = vi.fn(async (input) => {
			await gate.promise;
			return loadedFilesFor(input);
		});
		const cache = new ReviewFileCache(7, loadFiles);
		const util = parseFileKey(utilBest);
		const extra = parseFileKey(extraBest);

		const first = cache.load(util);
		const second = cache.load(extra);
		expect(loadFiles).toHaveBeenCalledTimes(2);
		expect(loadFiles).toHaveBeenCalledWith({
			courseId: 7,
			weekId: 1,
			module: 'exercise2',
			exerciseId: 102,
			submissionId: 6001,
			filenames: ['util.py']
		});
		expect(loadFiles).toHaveBeenCalledWith({
			courseId: 7,
			weekId: 1,
			module: 'exercise2',
			exerciseId: 102,
			submissionId: 6001,
			filenames: ['extra.py']
		});
		expect(cache.entries.get(utilBest)).toBe('loading');
		expect(cache.entries.get(extraBest)).toBe('loading');

		gate.resolve();
		const [utilFile, extraFile] = await Promise.all([first, second]);
		expect(utilFile?.key).toBe(utilBest);
		expect(extraFile?.key).toBe(extraBest);
		expect(loadFiles).toHaveBeenCalledTimes(2);
	});

	it('batches requested filenames when preloading one submission', async () => {
		const loadFiles = vi.fn(async (input) => loadedFilesFor(input));
		const cache = new ReviewFileCache(7, loadFiles);

		await cache.loadMany([parseFileKey(utilBest), parseFileKey(extraBest)]);

		expect(loadFiles).toHaveBeenCalledExactlyOnceWith({
			courseId: 7,
			weekId: 1,
			module: 'exercise2',
			exerciseId: 102,
			submissionId: 6001,
			filenames: ['util.py', 'extra.py']
		});
		expect(cache.entries.get(utilBest)).toMatchObject({ filename: 'util.py' });
		expect(cache.entries.get(extraBest)).toMatchObject({ filename: 'extra.py' });
	});

	it('evicts least-recently-used files by estimated bytes', () => {
		const first = largeFile(parseFileKey(helloBest), 'aaaaa');
		const second = largeFile({ ...parseFileKey(helloBest), submissionId: 5003 }, 'bbbbb');
		const probe = new ReviewFileCache(
			7,
			vi.fn(async () => [])
		);
		probe.seed([first]);
		const singleFileBytes = probe.cachedBytes;
		const cache = new ReviewFileCache(
			7,
			vi.fn(async () => []),
			undefined,
			{
				maxBytes: singleFileBytes + 16
			}
		);

		cache.seed([first]);
		cache.seed([second]);

		expect(cache.entries.has(first.key)).toBe(false);
		expect(cache.entries.get(second.key)).toBe(second);
		expect(cache.cachedBytes).toBeLessThanOrEqual(cache.maxBytes);
	});

	it('does not evict retained files', () => {
		const retainedFile = largeFile(parseFileKey(helloBest), 'retained');
		const disposableFile = largeFile(
			{ ...parseFileKey(helloBest), submissionId: 5003 },
			'disposable'
		);
		const retained = new Set([retainedFile.key]);
		const cache = new ReviewFileCache(
			7,
			vi.fn(async () => []),
			undefined,
			{
				maxBytes: 1,
				retainedKeys: () => retained
			}
		);

		cache.seed([retainedFile, disposableFile]);

		expect(cache.entries.get(retainedFile.key)).toBe(retainedFile);
		expect(cache.entries.has(disposableFile.key)).toBe(false);
	});

	it('ignores a submission result after disposal', async () => {
		const gate = deferred<LoadedFile[]>();
		const cache = new ReviewFileCache(
			7,
			vi.fn(async () => await gate.promise)
		);
		const loading = cache.load(parseFileKey(helloBest));

		cache.dispose();
		gate.resolve(
			loadedFilesFor({
				courseId: 7,
				weekId: 1,
				module: 'exercise1',
				exerciseId: 101,
				submissionId: 5002
			})
		);

		await expect(loading).resolves.toBeNull();
		expect(cache.entries.size).toBe(0);
	});
});

function largeFile(ref: FileRef, text: string): LoadedFile {
	const base = loadedFilesFor({
		courseId: 7,
		weekId: ref.weekId,
		module: ref.module,
		exerciseId: 101,
		submissionId: 5002
	})[0];
	if (!base) throw new Error('Missing review file fixture');
	return {
		...base,
		key: fileKey(ref),
		ref,
		code: {
			...base.code,
			lines: [
				{
					line: 1,
					isTemplate: false,
					tokens: [{ text: text.repeat(512), style: 0 }]
				}
			]
		}
	};
}
