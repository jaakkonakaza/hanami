import { afterEach, describe, expect, it, vi } from 'vitest';
import {
	prepareStreamedRegion,
	resolveStreamedRegionWithin,
	type StreamedRegion
} from './streamed-region';

afterEach(() => {
	vi.useRealTimers();
});

describe('resolveStreamedRegionWithin', () => {
	it('returns a region that settles before the deadline', async () => {
		vi.useFakeTimers();
		const region = Promise.resolve({ ok: true, value: 'ready' } satisfies StreamedRegion<string>);

		await expect(resolveStreamedRegionWithin(region, 300)).resolves.toEqual({
			ok: true,
			value: 'ready'
		});
		expect(vi.getTimerCount()).toBe(0);
	});

	it('returns at the deadline while leaving a slow region available to stream', async () => {
		vi.useFakeTimers();
		let resolveRegion: (region: StreamedRegion<string>) => void = () => {};
		const region = new Promise<StreamedRegion<string>>((resolve) => {
			resolveRegion = resolve;
		});
		const waiting = resolveStreamedRegionWithin(region, 300);

		await vi.advanceTimersByTimeAsync(300);
		await expect(waiting).resolves.toBeUndefined();

		resolveRegion({ ok: true, value: 'streamed' });
		await expect(region).resolves.toEqual({ ok: true, value: 'streamed' });
	});
});

describe('prepareStreamedRegion', () => {
	it('returns completed data without retaining its promise', async () => {
		const region = Promise.resolve({ ok: true, value: 'ready' } satisfies StreamedRegion<string>);

		await expect(prepareStreamedRegion(region, { kind: 'critical' })).resolves.toEqual({
			result: { ok: true, value: 'ready' },
			promise: null
		});
	});

	it('retains a promise immediately when the region should stream', async () => {
		const region = new Promise<StreamedRegion<string>>(() => {});

		await expect(prepareStreamedRegion(region, { kind: 'stream' })).resolves.toEqual({
			result: null,
			promise: region
		});
	});

	it('retains only the promise when the grace period expires', async () => {
		vi.useFakeTimers();
		const region = new Promise<StreamedRegion<string>>(() => {});
		const prepared = prepareStreamedRegion(region, { kind: 'grace' });

		await vi.advanceTimersByTimeAsync(200);
		await expect(prepared).resolves.toEqual({ result: null, promise: region });
	});

	it('uses a route-specific grace period', async () => {
		vi.useFakeTimers();
		const region = new Promise<StreamedRegion<string>>(() => {});
		const prepared = prepareStreamedRegion(region, { kind: 'grace', waitMs: 50 });

		await vi.advanceTimersByTimeAsync(50);
		await expect(prepared).resolves.toEqual({ result: null, promise: region });
	});
});
