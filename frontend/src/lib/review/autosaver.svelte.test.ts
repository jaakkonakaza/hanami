import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Autosaver } from './autosaver.svelte';

beforeEach(() => {
	vi.useFakeTimers();
});

afterEach(() => {
	vi.clearAllTimers();
	vi.useRealTimers();
});

describe('Autosaver timer', () => {
	it('debounces a burst of schedules into one run', () => {
		const autosaver = new Autosaver(1500);
		const run = vi.fn();
		autosaver.schedule(run);
		vi.advanceTimersByTime(500);
		autosaver.schedule(run);
		vi.advanceTimersByTime(500);
		autosaver.schedule(run);
		expect(run).not.toHaveBeenCalled();
		vi.advanceTimersByTime(1500);
		expect(run).toHaveBeenCalledTimes(1);
	});

	it('reports a pending timer until it fires or is cancelled', () => {
		const autosaver = new Autosaver(1500);
		expect(autosaver.timerPending()).toBe(false);
		autosaver.schedule(() => {});
		expect(autosaver.timerPending()).toBe(true);
		vi.advanceTimersByTime(1500);
		expect(autosaver.timerPending()).toBe(false);
	});

	it('cancel stops a pending run and clears timerPending', () => {
		const autosaver = new Autosaver(1500);
		const run = vi.fn();
		autosaver.schedule(run);
		autosaver.cancel();
		expect(autosaver.timerPending()).toBe(false);
		vi.advanceTimersByTime(1500);
		expect(run).not.toHaveBeenCalled();
	});
});
