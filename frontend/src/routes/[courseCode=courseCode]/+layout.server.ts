import { error } from '@sveltejs/kit';
import { InvalidSessionError, requestContextFromEvent } from '$lib/server/backend';
import { getCourseBySlug } from '$lib/course/course.server';
import { meetsRole, minimumRoleFor } from '$lib/auth/course-role';

export async function load(event) {
	try {
		const { course, aplusUrl } = await getCourseBySlug(
			requestContextFromEvent(event),
			event.params.courseCode
		);
		// Every child awaits this load, so one check here covers the whole course subtree. The
		// backend refuses independently; this only decides whether the viewer gets a 403 page or
		// a broken one.
		const minimum = minimumRoleFor(event.route.id);
		// Unreachable in a passing build: architecture.test.ts requires every course route to declare
		// a role. No message, because a developer string must never reach a user.
		if (!minimum) error(500);
		if (!meetsRole(course.role, minimum)) error(403, 'forbidden');
		return {
			course,
			aplusUrl,
			navbarBack: { href: `/${course.slug}`, label: course.name }
		};
	} catch (e) {
		if (e instanceof InvalidSessionError) {
			return { course: null, aplusUrl: null, navbarBack: undefined };
		}
		throw e;
	}
}
