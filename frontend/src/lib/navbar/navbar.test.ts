import { describe, expect, it } from 'vitest';
import { courseWorkspaceNavbarBack, resolveNavbarBackHref } from './navbar';

describe('courseWorkspaceNavbarBack', () => {
	it('uses the course page as the compact back destination and hides the duplicate title', () => {
		expect(courseWorkspaceNavbarBack({ slug: 'current', name: 'Test Course' })).toEqual({
			href: '/current',
			label: 'Test Course',
			mobileHref: '/current',
			hideMobileCourseTitle: true
		});
	});
});

describe('resolveNavbarBackHref', () => {
	const course = { slug: 'current' };
	const back = courseWorkspaceNavbarBack({ ...course, name: 'Test Course' });

	it.each([
		['/current/grading', '/current'],
		['/current/settings', '/current'],
		['/current/grading/101', '/current/grading'],
		['/current/grading/rubrics/101', '/current/grading'],
		['/current/settings/advanced', '/current/settings']
	])('resolves %s to %s without creating a self-link', (pathname, expected) => {
		expect(resolveNavbarBackHref(back, course, pathname)).toBe(expected);
		expect(resolveNavbarBackHref(back, course, pathname)).not.toBe(pathname);
	});

	it('preserves explicit destinations and history-backed navigation', () => {
		expect(
			resolveNavbarBackHref(
				{ href: '/elsewhere', label: 'Elsewhere' },
				course,
				'/current/grading/101'
			)
		).toBe('/elsewhere');
		expect(
			resolveNavbarBackHref({ history: true, label: 'Back' }, course, '/current/grading/101')
		).toBeUndefined();
	});
});
