import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import type { Course } from '$lib/course/model/course';
import CourseLayoutTestHarness from './CourseLayoutTestHarness.svelte';

vi.mock(import('$app/navigation'), () => ({
	beforeNavigate: vi.fn(),
	goto: vi.fn()
}));

function course(id: number): Course {
	return {
		id,
		slug: `course-${id}`,
		name: `Course ${id}`,
		languages: ['en'],
		highlightLanguages: ['typescript'],
		role: 'STUDENT',
		available: true
	};
}

test('remounts the active route when navigating to the same section in another course', async () => {
	const view = await render(CourseLayoutTestHarness, { course: course(1) });
	await expect.element(page.getByText('Mounted course 1')).toBeInTheDocument();

	await view.rerender({ course: course(2) });

	await expect.element(page.getByText('Mounted course 2')).toBeInTheDocument();
	await expect.element(page.getByText('Mounted course 1')).not.toBeInTheDocument();
});
