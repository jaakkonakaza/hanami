import { describe, expect, it, vi } from 'vitest';
import { cachedHighlight } from './highlight-cache.server';

describe('shared highlight cache', () => {
	it('coalesces concurrent loads within a namespace', async () => {
		const load = vi.fn(async () => ({ value: 'highlighted' }));
		const key = `coalesce-${crypto.randomUUID()}`;

		const first = cachedHighlight('test', key, 10, load, () => 20);
		const second = cachedHighlight('test', key, 10, load, () => 20);

		expect(await first).toEqual({ value: 'highlighted' });
		expect(await second).toEqual({ value: 'highlighted' });
		expect(load).toHaveBeenCalledOnce();
	});

	it('isolates keys between feature namespaces and retries rejected loads', async () => {
		const key = `isolation-${crypto.randomUUID()}`;
		const firstLoad = vi.fn(async () => 'submission');
		const secondLoad = vi.fn(async () => 'question');

		expect(await cachedHighlight('submission', key, 1, firstLoad, () => 1)).toBe('submission');
		expect(await cachedHighlight('code-question', key, 1, secondLoad, () => 1)).toBe('question');

		const rejectedKey = `rejected-${crypto.randomUUID()}`;
		await expect(
			cachedHighlight(
				'test',
				rejectedKey,
				1,
				async () => Promise.reject(new Error('failed')),
				() => 1
			)
		).rejects.toThrow('failed');
		expect(
			await cachedHighlight(
				'test',
				rejectedKey,
				1,
				async () => 'retried',
				() => 1
			)
		).toBe('retried');
	});

	it('does not cache sources whose highlighted weight would dominate the budget', async () => {
		const key = `oversized-${crypto.randomUUID()}`;
		const load = vi.fn(async () => 'huge');

		expect(await cachedHighlight('test', key, 64 * 1024 * 1024, load, () => 1)).toBe('huge');
		expect(await cachedHighlight('test', key, 64 * 1024 * 1024, load, () => 1)).toBe('huge');

		expect(load).toHaveBeenCalledTimes(2);
	});

	it('drops an entry whose settled weight exceeds the per-entry cap', async () => {
		const key = `overweight-${crypto.randomUUID()}`;
		const load = vi.fn(async () => 'grew');
		const weightOf = () => 64 * 1024 * 1024;

		expect(await cachedHighlight('test', key, 1, load, weightOf)).toBe('grew');
		expect(await cachedHighlight('test', key, 1, load, weightOf)).toBe('grew');

		expect(load).toHaveBeenCalledTimes(2);
	});
});
