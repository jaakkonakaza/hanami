export type NavbarBack =
	| {
			href: string;
			label: string;
			/** Arrow destination on compact layouts; defaults to the course list. */
			mobileHref?: string;
			/** Dense workspaces render their page context instead of the course name. */
			hideMobileCourseTitle?: boolean;
	  }
	| { history: true; label: string };

/** Shared navigation policy for a dense workspace nested under a course. */
export function courseWorkspaceNavbarBack(course: { slug: string; name: string }): NavbarBack {
	const courseHref = `/${course.slug}`;
	return {
		href: courseHref,
		label: course.name,
		mobileHref: courseHref,
		hideMobileCourseTitle: true
	};
}

/**
 * Dense routes link their desktop course crumb to the surrounding section. The section landing
 * pages themselves continue to link to the course so the crumb never points at the current URL.
 */
export function resolveNavbarBackHref(
	back: NavbarBack | null | undefined,
	course: { slug: string } | null | undefined,
	pathname: string
): string | undefined {
	if (!back || 'history' in back) return undefined;
	if (!course || back.href !== `/${course.slug}`) return back.href;
	const segments = pathname.split('/').filter(Boolean);
	const section = segments[1];
	return segments.length > 2 && (section === 'grading' || section === 'settings')
		? `/${course.slug}/${section}`
		: back.href;
}
