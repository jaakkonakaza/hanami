import { describe, expect, it, vi } from 'vitest';
import { testServerLoadEvent } from '$lib/server/test-fixtures';
import { load } from './+page.server';

type RouteEvent = Parameters<typeof load>[0];

vi.mock('$lib/course/server/course-settings-page.server', () => ({
	loadCourseSettingsPage: vi.fn(async () => ({}))
}));

vi.mock('$lib/server/backend', () => ({
	requestContextFromEvent: vi.fn(() => ({}))
}));

describe('course settings route', () => {
	it('serializes the navbar without save controls until the live controller mounts', async () => {
		const result = await load(
			testServerLoadEvent<RouteEvent>({
				url: new URL('http://localhost/test-course/settings'),
				parent: vi.fn(async () => ({ course: { id: 1, role: 'TEACHER' } }))
			})
		);

		expect(result.workspaceNavbar).toMatchObject({
			kind: 'course-settings',
			showControls: false
		});
	});
});
