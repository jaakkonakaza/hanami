import { streamCourseRefreshEvents } from '$lib/course/server/course-refresh.server';
import { BackendRequestError, requestContextFromEvent } from '$lib/server/backend';
import { json, type RequestEvent } from '@sveltejs/kit';

type RefreshJobRouteEvent = Pick<
	RequestEvent,
	'cookies' | 'fetch' | 'isRemoteRequest' | 'request'
> & { params: { courseId: string; jobId: string } };

export async function GET(event: RefreshJobRouteEvent) {
	try {
		const response = await streamCourseRefreshEvents(
			requestContextFromEvent(event),
			Number(event.params.courseId),
			event.params.jobId
		);
		return new Response(response.body, {
			status: response.status,
			headers: {
				'Content-Type': response.headers.get('content-type') ?? 'application/json',
				'Cache-Control': 'no-store, no-transform'
			}
		});
	} catch (error) {
		if (!(error instanceof BackendRequestError)) throw error;
		return json(error.body, {
			status: error.status,
			headers: { 'Cache-Control': 'no-store, no-transform' }
		});
	}
}
