import { redirect } from '@sveltejs/kit';
import { getAllCourses, getPublicCourseBySlug } from '$lib/course/course.server';
import { isPublicPath } from '$lib/auth/public-paths';
import { setSigninRedirect } from '$lib/auth/signin.server';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { VIEWPORT_COOKIE, viewportHint } from '$lib/workspace/viewport.svelte';
import type { Me } from '$lib/auth/session';
import { isAppleUserAgent } from '$lib/server/platform';
import { DOCS_URL } from '$lib/server/config';
import { requestContextFromEvent } from '$lib/server/backend';
import { safeLtiLoginUrl } from '$lib/auth/lti-login-url';
import { safeRequestId } from '$lib/http/request-id';

async function gateAplusUrl(ctx: Parameters<typeof getAllCourses>[0]): Promise<string | null> {
	try {
		return (await getAllCourses(ctx)).aplusUrl;
	} catch (error) {
		if (ctx.signal.aborted) throw error;
		return null;
	}
}

export async function load(event) {
	const { cookies, url, locals, request } = event;
	const ctx = requestContextFromEvent(event);
	const ltiError = url.searchParams.get('lti_error');
	const ltiRequestId = safeRequestId(url.searchParams.get('request_id'));
	const preferences = locals.userPreferences ?? EMPTY_USER_PREFERENCES;
	const viewport = viewportHint(cookies.get(VIEWPORT_COOKIE));
	const me: Me | null = locals.me;
	const isMac = isAppleUserAgent(request.headers.get('user-agent'));
	if (me) {
		return {
			me,
			isMac,
			docsUrl: DOCS_URL,
			preferences,
			viewport,
			ltiError,
			ltiRequestId,
			signin: false,
			aplusUrl: null
		};
	}

	if (!isPublicPath(url.pathname) && !ltiError) {
		const firstSegment = url.pathname.split('/').find(Boolean);
		const publicCourse = firstSegment ? await getPublicCourseBySlug(ctx, firstSegment) : undefined;
		if (publicCourse) {
			setSigninRedirect(cookies, url.pathname + url.search, url);
			redirect(
				303,
				safeLtiLoginUrl(publicCourse.course.ltiLoginUrl, publicCourse.aplusUrl) ??
					`/?signin=1&lti_error=not_configured&course=${encodeURIComponent(publicCourse.course.slug)}`
			);
		}
	}
	return {
		me: null,
		isMac,
		docsUrl: DOCS_URL,
		preferences,
		viewport,
		ltiError,
		ltiRequestId,
		signin: url.searchParams.has('signin'),
		aplusUrl: url.pathname === '/' ? null : await gateAplusUrl(ctx)
	};
}
