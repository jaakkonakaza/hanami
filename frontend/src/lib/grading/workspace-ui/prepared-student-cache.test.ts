import { describe, expect, it, vi } from 'vitest';
import type { InitialGradingStudent } from '$lib/grading/workspace';
import { PreparedStudentCache } from './prepared-student-cache.svelte';

function student(studentId: number, marker: number): InitialGradingStudent {
	return {
		studentId,
		submissionId: marker,
		status: 'ready',
		data: {
			assessment: null,
			submission: {
				grade: marker,
				maxPoints: 10,
				status: 'ready',
				htmlUrl: `https://aplus.example/submissions/${marker}`,
				fileCount: 0,
				autoFeedback: '',
				submitters: [studentId],
				submissionTags: []
			},
			lockedByOtherGrader: false
		},
		initialFiles: []
	};
}

function deferred<T>() {
	let resolve!: (value: T) => void;
	let reject!: (reason?: unknown) => void;
	const promise = new Promise<T>((resolvePromise, rejectPromise) => {
		resolve = resolvePromise;
		reject = rejectPromise;
	});
	return { promise, resolve, reject };
}

describe('PreparedStudentCache', () => {
	it('rejects invalid cache bounds', () => {
		expect(() => new PreparedStudentCache(0)).toThrow(RangeError);
		expect(() => new PreparedStudentCache(1.5)).toThrow(RangeError);
	});

	it('keeps the newest submission when requests for one student finish out of order', async () => {
		const cache = new PreparedStudentCache();
		const oldRequest = deferred<InitialGradingStudent>();
		const newRequest = deferred<InitialGradingStudent>();

		const oldLoad = cache.load(
			{ studentId: 42, submissionId: 501 },
			vi.fn(() => oldRequest.promise)
		);
		const newLoad = cache.load(
			{ studentId: 42, submissionId: 502 },
			vi.fn(() => newRequest.promise)
		);

		newRequest.resolve(student(42, 502));
		await expect(newLoad).resolves.toBe('ready');
		oldRequest.resolve(student(42, 501));
		await expect(oldLoad).resolves.toBe('stale');

		expect(cache.get(42)).toMatchObject({
			status: 'ready',
			submissionId: 502,
			student: { data: { submission: { grade: 502 } } }
		});
	});

	it('coalesces duplicate loads for the same submission', async () => {
		const cache = new PreparedStudentCache();
		const request = deferred<InitialGradingStudent>();
		const loader = vi.fn(() => request.promise);

		const first = cache.load({ studentId: 42, submissionId: 501 }, loader);
		const second = cache.load({ studentId: 42, submissionId: 501 }, loader);
		request.resolve(student(42, 501));

		await expect(Promise.all([first, second])).resolves.toEqual(['ready', 'ready']);
		expect(loader).toHaveBeenCalledOnce();
	});

	it('does not report a displaced request failure as the current load failure', async () => {
		const cache = new PreparedStudentCache();
		const oldRequest = deferred<InitialGradingStudent>();

		const oldLoad = cache.load({ studentId: 42, submissionId: 501 }, () => oldRequest.promise);
		await cache.load({ studentId: 42, submissionId: 502 }, async () => student(42, 502));
		oldRequest.reject(new Error('old request failed'));

		await expect(oldLoad).resolves.toBe('stale');
		expect(cache.get(42)).toMatchObject({ status: 'ready', submissionId: 502 });
	});

	it('bounds ready entries without evicting an in-flight request', async () => {
		const cache = new PreparedStudentCache(2);
		const pending = deferred<InitialGradingStudent>();

		const pendingLoad = cache.load({ studentId: 4, submissionId: 4 }, () => pending.promise);
		await cache.load({ studentId: 1, submissionId: 1 }, async () => student(1, 1));
		await cache.load({ studentId: 2, submissionId: 2 }, async () => student(2, 2));
		await cache.load({ studentId: 3, submissionId: 3 }, async () => student(3, 3));

		expect(cache.get(1)).toBeUndefined();
		expect(cache.get(2)?.status).toBe('ready');
		expect(cache.get(3)?.status).toBe('ready');
		expect(cache.get(4)?.status).toBe('loading');

		pending.resolve(student(4, 4));
		await expect(pendingLoad).resolves.toBe('ready');
	});
});
