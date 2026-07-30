import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { waitForCourseRefresh } from './course-refresh-job';
import type { CourseRefreshJob } from './model/course-refresh';

class TestEventSource {
	static readonly CONNECTING = 0;
	static readonly OPEN = 1;
	static readonly CLOSED = 2;
	static instances: TestEventSource[] = [];

	readonly url: string;
	readyState = TestEventSource.OPEN;
	closed = false;
	private readonly listeners = new Map<string, EventListener[]>();

	constructor(url: string | URL) {
		this.url = String(url);
		TestEventSource.instances.push(this);
	}

	addEventListener(type: string, listener: EventListener): void {
		const listeners = this.listeners.get(type) ?? [];
		listeners.push(listener);
		this.listeners.set(type, listeners);
	}

	close(): void {
		this.closed = true;
		this.readyState = TestEventSource.CLOSED;
	}

	emit(type: string): void {
		for (const listener of this.listeners.get(type) ?? []) listener(new Event(type));
	}
}

const job: CourseRefreshJob = {
	id: 'job-1',
	courseId: 439,
	kind: 'tags',
	phase: 'queued',
	updatedAtMillis: 1
};

describe('waitForCourseRefresh', () => {
	beforeEach(() => {
		TestEventSource.instances = [];
		vi.stubGlobal('EventSource', TestEventSource);
	});

	afterEach(() => {
		vi.unstubAllGlobals();
		vi.restoreAllMocks();
	});

	it('reports streamed phases and completes', async () => {
		const phases: string[] = [];
		const result = waitForCourseRefresh(job, (phase) => phases.push(phase));
		const source = TestEventSource.instances[0];

		source.emit('fetching-tags');
		source.emit('completed');

		await expect(result).resolves.toBeUndefined();
		expect(phases).toEqual(['fetching-tags', 'completed']);
		expect(source.closed).toBe(true);
	});

	it('rejects a failed terminal event', async () => {
		const result = waitForCourseRefresh(job);
		TestEventSource.instances[0].emit('failed');

		await expect(result).rejects.toThrow();
	});

	it('recovers terminal state from the status endpoint', async () => {
		const phases: string[] = [];
		const fetch = vi.fn(async () =>
			Response.json({ ...job, phase: 'completed', updatedAtMillis: 2 })
		);
		vi.stubGlobal('fetch', fetch);
		const result = waitForCourseRefresh(job, (phase) => phases.push(phase));

		TestEventSource.instances[0].emit('error');

		await expect(result).resolves.toBeUndefined();
		expect(phases).toEqual(['completed']);
		expect(fetch).toHaveBeenCalledWith(
			'/api/courses/439/settings/refresh-jobs/job-1',
			expect.objectContaining({ headers: { Accept: 'application/json' } })
		);
	});

	it('stops when a closed stream cannot recover', async () => {
		vi.stubGlobal(
			'fetch',
			vi.fn(async () => new Response(null, { status: 503 }))
		);
		const result = waitForCourseRefresh(job);
		const source = TestEventSource.instances[0];
		source.readyState = TestEventSource.CLOSED;

		source.emit('error');

		await expect(result).rejects.toThrow();
		expect(source.closed).toBe(true);
	});
});
