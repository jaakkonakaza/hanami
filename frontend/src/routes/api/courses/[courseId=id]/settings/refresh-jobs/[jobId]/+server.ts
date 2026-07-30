import { getCourseRefreshJob } from '$lib/course/server/course-refresh.server';
import { BackendRequestError, requestContextFromEvent } from '$lib/server/backend';
import { json, type RequestEvent } from '@sveltejs/kit';

type RefreshJobRouteEvent = Pick<
	RequestEvent,
	'cookies' | 'fetch' | 'isRemoteRequest' | 'request'
> & { params: { courseId: string; jobId: string } };

export async function GET(event: RefreshJobRouteEvent) {
	try {
		const job = await getCourseRefreshJob(
			requestContextFromEvent(event),
			Number(event.params.courseId),
			event.params.jobId
		);
		return json(job, { headers: { 'Cache-Control': 'no-store' } });
	} catch (error) {
		if (!(error instanceof BackendRequestError)) throw error;
		return json(error.body, {
			status: error.status,
			headers: { 'Cache-Control': 'no-store' }
		});
	}
}
