import {
	BackendRequestError,
	InvalidSessionError,
	requestContextFromEvent
} from '$lib/server/backend';
import { getCourseBySlug } from '$lib/course/course.server';
import { streamSubmissionArchive } from './submissions-api.server';
import { isRedirect, redirect } from '@sveltejs/kit';
import type { RequestEvent } from '@sveltejs/kit';

type ArchiveRequestContext = Pick<
	RequestEvent,
	'fetch' | 'cookies' | 'request' | 'url' | 'isRemoteRequest'
> & {
	params: { courseCode: string; exerciseId: string; submissionId: string };
};

export async function getSubmissionArchive(event: ArchiveRequestContext): Promise<Response> {
	const { params, url } = event;
	const ctx = requestContextFromEvent(event);
	const { course } = await getCourseBySlug(ctx, params.courseCode);
	const redirectToWorkspace = (requestId?: string) => {
		const destination = new URL(`/${params.courseCode}/grading/${params.exerciseId}`, url);
		const student = url.searchParams.get('student');
		if (student && /^\d+$/.test(student)) destination.searchParams.set('student', student);
		destination.searchParams.set('archiveError', '1');
		if (requestId) destination.searchParams.set('requestId', requestId);
		redirect(303, `${destination.pathname}${destination.search}`);
	};
	let archive: Awaited<ReturnType<typeof streamSubmissionArchive>>;
	try {
		archive = await streamSubmissionArchive(
			ctx,
			course.id,
			Number(params.exerciseId),
			Number(params.submissionId)
		);
	} catch (error) {
		if (event.request.signal.aborted || error instanceof InvalidSessionError || isRedirect(error)) {
			throw error;
		}
		return redirectToWorkspace(
			error instanceof BackendRequestError ? error.body.requestId : undefined
		);
	}
	const headers = new Headers({
		'content-type': archive.contentType,
		'content-disposition': archive.contentDisposition
	});
	if (archive.contentLength !== null) headers.set('content-length', String(archive.contentLength));
	headers.set('cache-control', 'private, no-store');
	return new Response(archive.body, { headers });
}
