import { redirect, type RequestEvent } from '@sveltejs/kit';
import { consumeSigninRedirect } from '$lib/auth/signin.server';
import { getCourse } from '$lib/course/course.server';
import { BackendRequestError } from '$lib/server/backend';
import { requestContextFromEvent } from '$lib/server/backend';

type SigninCompleteEvent = Pick<
	RequestEvent,
	'cookies' | 'fetch' | 'isRemoteRequest' | 'request' | 'url'
>;

export async function GET(event: SigninCompleteEvent) {
	const target = consumeSigninRedirect(event.cookies);
	if (target) redirect(303, target);

	const context = Number(event.url.searchParams.get('context'));
	if (Number.isSafeInteger(context) && context > 0) {
		try {
			const { course } = await getCourse(requestContextFromEvent(event), context);
			redirect(303, `/${course.slug}`);
		} catch (error) {
			const inaccessible =
				error instanceof BackendRequestError && (error.status === 404 || error.status === 403);
			if (!inaccessible) throw error;
		}
	}
	redirect(303, '/');
}
