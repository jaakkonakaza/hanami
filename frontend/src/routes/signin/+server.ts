import { redirect } from '@sveltejs/kit';
import { getCourseLtiLoginUrl } from '$lib/course/course.server';
import { setSigninRedirect } from '$lib/auth/signin.server';
import { requestContextFromEvent } from '$lib/server/backend';

export async function GET(event) {
	const { url, cookies } = event;
	const courseSlug = url.searchParams.get('course');
	if (courseSlug) {
		const ltiLoginUrl = await getCourseLtiLoginUrl(requestContextFromEvent(event), courseSlug);
		if (ltiLoginUrl === undefined) redirect(303, '/?signin=1');
		setSigninRedirect(cookies, `/${courseSlug}`, url);
		redirect(
			303,
			ltiLoginUrl ?? `/?signin=1&lti_error=not_configured&course=${encodeURIComponent(courseSlug)}`
		);
	}
	redirect(303, '/?signin=1');
}
