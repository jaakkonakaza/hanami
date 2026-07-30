import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { debounced } from './debounce';

describe('debounced', () => {
	beforeEach(() => {
		vi.useFakeTimers();
	});

	afterEach(() => {
		vi.useRealTimers();
	});

	it('runs the trailing call with its own arguments', () => {
		const fn = vi.fn();
		const run = debounced(fn, 100);
		run('first');
		vi.advanceTimersByTime(50);
		run('second');
		vi.advanceTimersByTime(99);
		expect(fn).not.toHaveBeenCalled();
		vi.advanceTimersByTime(1);
		expect(fn).toHaveBeenCalledExactlyOnceWith('second');
	});

	it('cancel() drops the pending call', () => {
		const fn = vi.fn();
		const run = debounced(fn, 100);
		run();
		run.cancel();
		vi.advanceTimersByTime(100);
		expect(fn).not.toHaveBeenCalled();
	});

	it('resolves a wait function per call', () => {
		const fn = vi.fn();
		const run = debounced(fn, (instant: boolean) => (instant ? 0 : 100));
		run(true);
		vi.advanceTimersByTime(0);
		expect(fn).toHaveBeenCalledExactlyOnceWith(true);
		run(false);
		vi.advanceTimersByTime(99);
		expect(fn).toHaveBeenCalledTimes(1);
		vi.advanceTimersByTime(1);
		expect(fn).toHaveBeenCalledTimes(2);
	});
});
