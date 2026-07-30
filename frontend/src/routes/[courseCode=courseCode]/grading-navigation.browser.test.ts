import { beforeEach, expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import type { Course } from '$lib/course/model/course';
import { m } from '$lib/paraglide/messages';
import CourseLayoutTestHarness from './CourseLayoutTestHarness.svelte';

type BeforeNavigateCallback = Parameters<typeof import('$app/navigation').beforeNavigate>[0];

const navigation = vi.hoisted(() => ({
	before: null as (() => void) | null
}));

const { appPage } = vi.hoisted(() => ({
	appPage: {
		data: {} as Record<string, unknown>,
		error: null,
		form: null,
		params: { courseCode: 'course-1' },
		route: { id: '/[courseCode=courseCode]/feedbacks' },
		state: {},
		status: 200,
		url: new URL('https://hanami.example/course-1/feedbacks')
	} as typeof import('$app/state').page
}));

vi.mock(import('$app/navigation'), () => ({
	afterNavigate: vi.fn(),
	beforeNavigate: (callback: BeforeNavigateCallback) => {
		navigation.before = () => callback({} as Parameters<BeforeNavigateCallback>[0]);
	},
	goto: vi.fn()
}));

vi.mock(import('$app/state'), () => ({
	page: appPage
}));

const course: Course = {
	id: 1,
	slug: 'course-1',
	name: 'Course 1',
	languages: ['en'],
	highlightLanguages: ['typescript'],
	role: 'TEACHER',
	available: true
};

beforeEach(() => {
	navigation.before = null;
	appPage.data = {};
	appPage.route.id = '/[courseCode=courseCode]/feedbacks';
	appPage.url = new URL(`https://hanami.example/${course.slug}/feedbacks`) as typeof appPage.url;
});

test.each([
	['grading tab', `/${course.slug}/grading/submissions?exercise=42`],
	['selected submission', `/${course.slug}/grading/42?student=99&step=2`]
])('restores the last %s in the course tab link', async (_label, href) => {
	appPage.url = new URL(href, 'https://hanami.example') as typeof appPage.url;

	const view = await render(CourseLayoutTestHarness, { course });
	navigation.before?.();
	appPage.url = new URL(`https://hanami.example/${course.slug}/feedbacks`) as typeof appPage.url;

	await expect
		.element(page.getByRole('tab', { name: m.course_tab_grading() }))
		.toHaveAttribute('href', href);

	await view.unmount();
});

test('captures a shallow submission selection before leaving grading', async () => {
	appPage.route.id = '/[courseCode=courseCode]/grading/[exerciseId=id]';
	appPage.url = new URL(
		`https://hanami.example/${course.slug}/grading/42?student=7`
	) as typeof appPage.url;
	const view = await render(CourseLayoutTestHarness, { course });

	appPage.url = new URL(
		`https://hanami.example/${course.slug}/grading/42?student=99&step=2`
	) as typeof appPage.url;
	navigation.before?.();
	appPage.url = new URL(`https://hanami.example/${course.slug}/feedbacks`) as typeof appPage.url;

	await expect
		.element(page.getByRole('tab', { name: m.course_tab_grading() }))
		.toHaveAttribute('href', `/${course.slug}/grading/42?student=99&step=2`);

	await view.unmount();
});
