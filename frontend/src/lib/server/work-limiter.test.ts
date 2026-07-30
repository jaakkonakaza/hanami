import { describe, expect, it, vi } from 'vitest';
import { WorkCapacityError, WorkLimiter } from './work-limiter';

describe('WorkLimiter', () => {
	it('bounds active and queued work', async () => {
		const limiter = new WorkLimiter(1, 1);
		let release!: () => void;
		const first = limiter.run(() => new Promise<void>((resolve) => (release = resolve)));
		const secondWork = vi.fn(async () => 2);
		const second = limiter.run(secondWork);

		await expect(limiter.run(async () => 3)).rejects.toBeInstanceOf(WorkCapacityError);
		expect(secondWork).not.toHaveBeenCalled();
		release();
		await expect(first).resolves.toBeUndefined();
		await expect(second).resolves.toBe(2);
	});

	it('continues after a failed task', async () => {
		const limiter = new WorkLimiter(1, 1);
		await expect(limiter.run(async () => Promise.reject(new Error('failed')))).rejects.toThrow(
			'failed'
		);
		await expect(limiter.run(async () => 1)).resolves.toBe(1);
	});
});
