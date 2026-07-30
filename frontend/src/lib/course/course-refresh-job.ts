import { parseCourseRefreshJob, type CourseRefreshJob } from './model/course-refresh';
import { m } from '$lib/paraglide/messages';

const PHASES = [
	'queued',
	'fetching-course',
	'fetching-tags',
	'fetching-catalog',
	'completed',
	'failed'
] as const;

export function courseRefreshPhaseLabel(phase: string): string {
	switch (phase) {
		case 'queued':
			return m.settings_refresh_queued();
		case 'fetching-course':
			return m.settings_refresh_fetching_course();
		case 'fetching-tags':
			return m.settings_refresh_fetching_tags();
		case 'fetching-catalog':
			return m.settings_refresh_fetching_catalog();
		case 'completed':
			return m.settings_refresh_completed();
		case 'failed':
			return m.settings_refresh_failed();
		default:
			return m.loading_page();
	}
}

export function waitForCourseRefresh(
	job: CourseRefreshJob,
	onPhase: (phase: string) => void = () => {},
	signal?: AbortSignal
): Promise<void> {
	return new Promise((resolve, reject) => {
		const jobUrl = `/api/courses/${job.courseId}/settings/refresh-jobs/${encodeURIComponent(job.id)}`;
		const source = new EventSource(`${jobUrl}/events`);
		let finished = false;
		let recovering = false;
		const timeout = setTimeout(
			() => finish(new Error(m.settings_refresh_interrupted())),
			10 * 60_000
		);
		const finish = (failure?: Error) => {
			if (finished) return;
			finished = true;
			clearTimeout(timeout);
			source.close();
			signal?.removeEventListener('abort', abort);
			if (failure) reject(failure);
			else resolve();
		};
		const abort = () => finish(new DOMException('Aborted', 'AbortError'));
		if (signal?.aborted) return abort();
		signal?.addEventListener('abort', abort, { once: true });
		for (const phase of PHASES) {
			source.addEventListener(phase, () => {
				onPhase(phase);
				if (phase === 'completed') finish();
				if (phase === 'failed') finish(new Error(m.settings_refresh_failed()));
			});
		}
		source.addEventListener('error', () => {
			if (recovering || finished) return;
			recovering = true;
			void fetch(jobUrl, { headers: { Accept: 'application/json' }, signal })
				.then(async (response) => {
					if (response.status === 404) {
						finish(new Error(m.settings_refresh_interrupted()));
						return;
					}
					if (!response.ok) return;
					const current = await parseCourseRefreshJob(response);
					onPhase(current.phase);
					if (current.phase === 'completed') finish();
					if (current.phase === 'failed') finish(new Error(m.settings_refresh_failed()));
				})
				.catch((error: unknown) => {
					if (error instanceof Error && error.name === 'AbortError') finish(error);
				})
				.finally(() => {
					recovering = false;
					if (source.readyState === EventSource.CLOSED) {
						finish(new Error(m.settings_refresh_interrupted()));
					}
				});
		});
	});
}
