import * as v from 'valibot';
import { courseRefreshJobSchema, type CourseRefreshJob } from '$lib/course/model/course-refresh';
import type { FetchContext } from '$lib/server/backend';
import {
	backendEventStream,
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { getCoursesCourseIdSettingsRefreshJobsJobId } from '$lib/server/generated/backend-api';

const COURSE_REFRESH_STREAM_TIMEOUT_MS = 10 * 60_000;

export async function getCourseRefreshJob(
	ctx: FetchContext,
	courseId: number,
	jobId: string
): Promise<CourseRefreshJob> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdSettingsRefreshJobsJobId({
			client: createBackendClient(ctx),
			path: { courseId, jobId }
		})
	);
	if (response.status !== 200 || !data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseRefreshJobSchema, data));
}

export function streamCourseRefreshEvents(
	ctx: FetchContext,
	courseId: number,
	jobId: string
): Promise<Response> {
	return backendEventStream(
		ctx,
		`/courses/${courseId}/settings/refresh-jobs/${encodeURIComponent(jobId)}/events`,
		COURSE_REFRESH_STREAM_TIMEOUT_MS
	);
}
